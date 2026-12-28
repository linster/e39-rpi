package ca.stefanm.ibus.gui.pim.calendar.repo.backend

import ca.stefanm.e39pim.v1.AkonadiState
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.e39pim.v1.event
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarAttachmentBackend
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarEventRef
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.api.EventAttachmentInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.api.EventScope
import ca.stefanm.ibus.gui.pim.calendar.repo.api.EventTimes
import ca.stefanm.ibus.gui.pim.calendar.repo.api.OutgoingEventAttachment
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaCalendarEventData
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Calendar events from the PIM bridge (e39-rpi-pim, Akonadi behind it),
 * reached through [CalendarGrpcClient]: the HMI keeps no calendar data of
 * its own.
 *
 * [events] re-queries whenever the bridge says something in its range
 * changed ([PimChangeStream], shared by the whole app), and retries
 * every [RETRY_INTERVAL] while the bridge is unreachable, keeping the last
 * list meanwhile. [connectionState] says how the last call went.
 */
@ApplicationScope
class RemoteCalendarRepository @Inject constructor(
    private val client: CalendarGrpcClient,
    private val backendChannel: PimBackendChannel,
    private val settingsRepository: PimBackendSettingsRepository,
    private val changeStream: PimChangeStream,
    private val logger: Logger,
) : CalendarAttachmentBackend {
    companion object {
        const val TAG = "RemoteCalendarRepository"
        val RETRY_INTERVAL: Duration = 10.seconds
    }

    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _cachedCalendars = MutableStateFlow<List<CalendarInfo>>(emptyList())
    override val cachedCalendars: StateFlow<List<CalendarInfo>> = _cachedCalendars.asStateFlow()
    private val cacheRefreshInFlight = AtomicBoolean(false)
    private val cachePrimed = AtomicBoolean(false)

    init {
        cacheScope.launch {
            changeStream.changes.collect { notice ->
                if (notice.hasReady() || notice.hasCalendarsChanged()) {
                    refreshCalendarsBestEffort()
                }
            }
        }
        cacheScope.launch {
            backendChannel.pimBecameRunning.collect {
                refreshCalendarsBestEffort()
            }
        }
    }

    private fun refreshCalendarsBestEffort() {
        if (!cacheRefreshInFlight.compareAndSet(false, true)) return
        cacheScope.launch {
            try {
                calendars()
            } finally {
                cacheRefreshInFlight.set(false)
            }
        }
    }

    override fun hasWritableAttachmentCalendar(): Boolean {
        if (!cachePrimed.get() && backendChannel.currentPimBackendState != BackendRunState.UNAVAILABLE) {
            refreshCalendarsBestEffort()
        }
        return _cachedCalendars.value.any { it.canAcceptAttachments }
    }

    override fun calendarSupportsAttachments(calendarId: String): Boolean {
        if (!cachePrimed.get() && backendChannel.currentPimBackendState != BackendRunState.UNAVAILABLE) {
            refreshCalendarsBestEffort()
        }
        return _cachedCalendars.value.firstOrNull { it.id == calendarId }?.canAcceptAttachments == true
    }

    sealed interface ConnectionState {
        data object Connecting : ConnectionState
        data class Connected(val target: String) : ConnectionState
        data class Unavailable(val target: String, val reason: String) : ConnectionState
    }

    /** What the bridge says about itself and its calendars, for the setup screen. */
    data class BridgeSummary(
        val akonadiState: String,
        val brokenReason: String,
        val bridgeVersion: String,
        val akonadiVersion: String,
        val calendars: List<String>,
    ) {
        val akonadiRunning: Boolean get() = akonadiState == AkonadiState.AKONADI_STATE_RUNNING.name
    }

    /** Connection and Akonadi status for the calendar screens' banner (#19, #193). */
    data class CalendarStatus(
        val connectionState: ConnectionState,
        val summary: BridgeSummary? = null,
        val pimBackendState: BackendRunState = BackendRunState.UNAVAILABLE,
    )

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    /** Called by sibling repos (e.g. to-dos) when a bridge call sees it unavailable. */
    internal fun reportUnavailable(reason: String) {
        if (backendChannel.currentPimBackendState == BackendRunState.STARTING) {
            _connectionState.value = ConnectionState.Connecting
            return
        }
        val target = settingsRepository.settings.value.target
        _connectionState.value = ConnectionState.Unavailable(target, reason)
    }

    /**
     * Watches whether the bridge and Akonadi are available (and whether any
     * calendars exist). Re-checks when settings, calendars, or on-demand PIM
     * backend state change, when another call sees the bridge go away, and
     * retries rapidly while PIM is warming up (every [RETRY_INTERVAL] after).
     */
    fun status(): Flow<CalendarStatus> = channelFlow {
        val reloads = Channel<Unit>(Channel.CONFLATED)
        launch { changeStream.changes.collect { if (it.hasReady() || it.hasCalendarsChanged()) reloads.send(Unit) } }
        launch { settingsRepository.settings.drop(1).collect { reloads.send(Unit) } }
        launch {
            backendChannel.pimBackendState.drop(1).collect { next ->
                if (next == BackendRunState.RUNNING) {
                    backendChannel.resetConnectBackoff()
                }
                reloads.send(Unit)
            }
        }
        launch {
            var wasUnavailable = connectionState.value is ConnectionState.Unavailable
            connectionState.drop(1).collect { state ->
                val nowUnavailable = state is ConnectionState.Unavailable
                if (nowUnavailable && !wasUnavailable) reloads.send(Unit)
                wasUnavailable = nowUnavailable
            }
        }
        if (backendChannel.currentPimBackendState == BackendRunState.STARTING) {
            send(CalendarStatus(ConnectionState.Connecting, null, BackendRunState.STARTING))
        }
        reloads.send(Unit)

        var retry: Job? = null
        var consecutiveFailures = 0
        for (reload in reloads) {
            retry?.cancel()
            val pimState = backendChannel.currentPimBackendState
            if (pimState == BackendRunState.STARTING) {
                _connectionState.value = ConnectionState.Connecting
                send(CalendarStatus(ConnectionState.Connecting, null, pimState))
                retry = launch {
                    backendChannel.awaitRetry(RETRY_INTERVAL, fastWarmup = true)
                    reloads.send(Unit)
                }
                continue
            }
            val result = checkConnection()
            val state = connectionState.value
            val summary = result.getOrNull()
            val afterPimState = backendChannel.currentPimBackendState
            send(CalendarStatus(state, summary, afterPimState))
            if (summary == null || !summary.akonadiRunning) {
                consecutiveFailures++
                val fast = consecutiveFailures <= PimBackendChannel.WARMUP_FAST_ATTEMPTS
                retry = launch {
                    backendChannel.awaitRetry(RETRY_INTERVAL, fastWarmup = fast)
                    reloads.send(Unit)
                }
            } else {
                consecutiveFailures = 0
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Occurrences overlapping [[start], [end]), in the bridge's order (by
     * start). Emits whenever they may have changed; errors don't end the
     * flow (the last list stays, see [connectionState]). Automatically wakes
     * and reloads as soon as the on-demand PIM backend becomes [BackendRunState.RUNNING].
     */
    fun events(start: Instant, end: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): Flow<List<AgendaCalendarEventData>> =
        channelFlow {
            val reloads = Channel<Unit>(Channel.CONFLATED)
            launch { changeStream.changes.collect { if (it.affects(start, end)) reloads.send(Unit) } }
            launch { settingsRepository.settings.drop(1).collect { reloads.send(Unit) } }
            launch {
                backendChannel.pimBecameRunning.collect {
                    backendChannel.resetConnectBackoff()
                    reloads.send(Unit)
                }
            }
            reloads.send(Unit)

            var retry: Job? = null
            var consecutiveFailures = 0
            for (reload in reloads) {
                retry?.cancel()
                if (backendChannel.currentPimBackendState == BackendRunState.STARTING) {
                    _connectionState.value = ConnectionState.Connecting
                    retry = launch {
                        backendChannel.awaitRetry(RETRY_INTERVAL, fastWarmup = true)
                        reloads.send(Unit)
                    }
                    continue
                }
                val target = settingsRepository.settings.value.target
                try {
                    send(client.listEvents(start, end, zone).map { it.toAgendaEvent(zone) })
                    consecutiveFailures = 0
                    _connectionState.value = ConnectionState.Connected(target)
                } catch (e: PimBackendException) {
                    consecutiveFailures++
                    if (backendChannel.currentPimBackendState == BackendRunState.STARTING) {
                        _connectionState.value = ConnectionState.Connecting
                    } else {
                        logger.w(TAG, "Events $start..$end from $target: ${e.message}")
                        _connectionState.value = ConnectionState.Unavailable(target, e.message ?: e.toString())
                    }
                    val fast = consecutiveFailures <= PimBackendChannel.WARMUP_FAST_ATTEMPTS
                    retry = launch {
                        backendChannel.awaitRetry(RETRY_INTERVAL, fastWarmup = fast)
                        reloads.send(Unit)
                    }
                }
            }
        }.flowOn(Dispatchers.IO)

    /** All calendars (with events and/or to-dos), by account then name. */
    override suspend fun calendars(): Result<List<CalendarInfo>> = result {
        client.listCalendars().map { it.toCalendarInfo() }.also { list ->
            _cachedCalendars.value = list
            cachePrimed.set(true)
        }
    }

    /**
     * Where new events go when the caller doesn't choose: the first writable
     * calendar with events. Failure (FailedPrecondition) if there's none.
     */
    suspend fun defaultEventCalendar(): Result<CalendarInfo> = calendars().mapCatching { list ->
        list.firstOrNull { it.hasEvents && !it.readOnly }
            ?: throw PimBackendException.FailedPrecondition("No writable calendar (add an account first)", null)
    }

    override suspend fun defaultAttachmentCalendar(): Result<CalendarInfo> = calendars().mapCatching { list ->
        list.firstOrNull { it.canAcceptAttachments }
            ?: throw PimBackendException.FailedPrecondition(
                "No writable calendar supports attachments (add a CalDAV or local iCal calendar)",
                null,
            )
    }

    override suspend fun upcomingAttachmentEvents(horizonDays: Int): Result<List<AgendaCalendarEventData>> = result {
        val capableIds = calendars().getOrThrow()
            .filter { it.canAcceptAttachments }
            .map { it.id }
        if (capableIds.isEmpty()) return@result emptyList()
        val now = Clock.System.now()
        val zone = TimeZone.currentSystemDefault()
        client.listEvents(
            start = now,
            end = now + horizonDays.coerceAtLeast(1).days,
            zone = zone,
            calendarIds = capableIds,
        ).map { it.toAgendaEvent(zone) }
            .sortedBy { it.start }
    }

    override suspend fun getEventAttachments(ref: CalendarEventRef): Result<List<EventAttachmentInfo>> = result {
        val ev = client.getEvent(ref.eventId, ref.recurrenceId, TimeZone.currentSystemDefault())
        ev.attachmentsList.map { it.toAttachmentInfo() }
    }

    override suspend fun downloadEventAttachmentToFile(
        ref: CalendarEventRef,
        attachment: EventAttachmentInfo,
        cacheRoot: File,
    ): Result<File> = result {
        require(attachment.isInline) { "External URI attachments cannot be downloaded via GetEventAttachment" }
        val eventKey = ConfigurationStorage.sha256Hex("${ref.eventId}|${ref.recurrenceId?.epochSeconds ?: "series"}")
        val eventDir = File(cacheRoot, eventKey)
        FileUtils.forceMkdir(eventDir)
        val canonicalDir = eventDir.canonicalFile
        val safeName = ConfigurationStorage.toLegalFileName(
            raw = attachment.filename,
            fallback = "attachment-${attachment.index}",
        )
        val cachedFile = File(eventDir, "${attachment.index}_$safeName")
        if (cachedFile.canonicalFile.parentFile != canonicalDir) {
            throw IOException("Refusing to read outside calendar attachment cache: ${cachedFile.path}")
        }
        if (cachedFile.isFile && attachment.sizeBytes > 0L && cachedFile.length() == attachment.sizeBytes) {
            return@result cachedFile
        }

        val downloaded = client.getEventAttachment(
            eventId = ref.eventId,
            recurrenceId = ref.recurrenceId,
            index = attachment.index,
            zone = TimeZone.currentSystemDefault(),
        ).toDownloadedEventAttachment()

        val finalName = ConfigurationStorage.toLegalFileName(
            raw = downloaded.filename.ifBlank { attachment.filename },
            fallback = "attachment-${attachment.index}",
        )
        val outFile = File(eventDir, "${attachment.index}_$finalName")
        if (outFile.canonicalFile.parentFile != canonicalDir) {
            throw IOException("Refusing to write outside calendar attachment cache: ${outFile.path}")
        }
        val tmpFile = File(eventDir, ".tmp_${attachment.index}_${System.nanoTime()}")
        try {
            tmpFile.writeBytes(downloaded.bytes)
            FileUtils.deleteQuietly(outFile)
            if (!tmpFile.renameTo(outFile)) {
                FileUtils.copyFile(tmpFile, outFile)
                FileUtils.deleteQuietly(tmpFile)
            }
            outFile
        } catch (e: Throwable) {
            FileUtils.deleteQuietly(tmpFile)
            throw e
        }
    }

    override suspend fun addAttachmentToEvent(
        ref: CalendarEventRef,
        scope: EventScope,
        file: File,
        displayName: String,
        mimeTypeHint: String?,
    ): Result<AgendaCalendarEventData> {
        val pending = CalendarAttachmentBackend.readLocalAttachment(file, displayName, mimeTypeHint)
            .getOrElse { return Result.failure(it) }
        val outgoing = CalendarAttachmentBackend.toOutgoingAttachment(pending)
            .getOrElse { return Result.failure(it) }
        return updateEvent(ref, scope = scope, addAttachments = listOf(outgoing))
    }

    /** Creates an event in [calendarId] (null: [defaultAttachmentCalendar] when attaching, else [defaultEventCalendar]). */
    suspend fun createEvent(
        summary: String,
        times: EventTimes,
        location: String = "",
        description: String = "",
        calendarId: String? = null,
        attachments: List<OutgoingEventAttachment> = emptyList(),
    ): Result<AgendaCalendarEventData> = result {
        val calendar = calendarId ?: if (attachments.isNotEmpty()) {
            defaultAttachmentCalendar().getOrThrow().id
        } else {
            defaultEventCalendar().getOrThrow().id
        }
        val created = client.createEvent(
            calendarId = calendar,
            event = event {
                this.summary = summary
                this.location = location
                this.description = description
                setTimes(times)
            },
            attachments = attachments.map { it.toProtoAttachmentData() },
        )
        logger.i(TAG, "Created event ${created.eventId} '${created.summary}' (${attachments.size} attachment(s))")
        created.toAgendaEvent(TimeZone.currentSystemDefault())
    }

    /**
     * Changes the given fields (null: unchanged) of the event [ref] shows.
     * [scope] matters for repeating events: THIS_OCCURRENCE changes only
     * [ref]'s occurrence; WHOLE_SERIES the series (then [times] can't be
     * given: an occurrence's times don't say where the series should be).
     * Failure with [PimBackendException.Conflict] if it changed meanwhile.
     */
    suspend fun updateEvent(
        ref: CalendarEventRef,
        scope: EventScope = EventScope.THIS_OCCURRENCE,
        summary: String? = null,
        location: String? = null,
        description: String? = null,
        times: EventTimes? = null,
        addAttachments: List<OutgoingEventAttachment> = emptyList(),
        removeAttachmentIndices: List<Int> = emptyList(),
    ): Result<AgendaCalendarEventData> = result {
        val wholeSeries = scope == EventScope.WHOLE_SERIES && ref.recurring
        require(!(wholeSeries && times != null)) { "Times can only be changed for one occurrence of a repeating event" }
        val attachmentsChanged = addAttachments.isNotEmpty() || removeAttachmentIndices.isNotEmpty()
        val paths = buildList {
            if (summary != null) add("summary")
            if (location != null) add("location")
            if (description != null) add("description")
            if (times != null) addAll(EVENT_TIME_PATHS)
            if (attachmentsChanged) add("attachments")
        }
        require(paths.isNotEmpty()) { "Nothing to change" }
        val zone = TimeZone.currentSystemDefault()
        val updated = client.updateEvent(
            event = event {
                eventId = ref.eventId
                if (!wholeSeries && ref.recurrenceId != null) recurrenceId = ref.recurrenceId.toTimestamp()
                revision = if (wholeSeries) seriesRevision(ref) else ref.revision
                if (summary != null) this.summary = summary
                if (location != null) this.location = location
                if (description != null) this.description = description
                if (times != null) setTimes(times)
            },
            paths = paths,
            zone = zone,
            addAttachments = addAttachments.map { it.toProtoAttachmentData() },
            removeAttachmentIndices = removeAttachmentIndices,
        )
        logger.i(TAG, "Updated event ${ref.eventId} ($scope): $paths")
        updated.toAgendaEvent(zone)
    }

    /** Deletes [ref]'s occurrence (THIS_OCCURRENCE) or the whole event/series. */
    suspend fun deleteEvent(ref: CalendarEventRef, scope: EventScope = EventScope.THIS_OCCURRENCE): Result<Unit> = result {
        val wholeSeries = scope == EventScope.WHOLE_SERIES || !ref.recurring
        client.deleteEvent(
            eventId = ref.eventId,
            recurrenceId = if (wholeSeries) null else ref.recurrenceId,
            revision = if (wholeSeries && ref.recurring) seriesRevision(ref) else ref.revision,
        )
        logger.i(TAG, "Deleted event ${ref.eventId} ($scope)")
    }

    /**
     * The series' own revision: an occurrence carries its exception's when
     * it has one.
     */
    private suspend fun seriesRevision(ref: CalendarEventRef): Long =
        client.getEvent(ref.eventId, recurrenceId = null, zone = TimeZone.currentSystemDefault()).revision

    /** Runs a bridge call, recording the connection state; errors as [PimBackendException] failures. */
    private suspend fun <T> result(block: suspend () -> T): Result<T> {
        val target = settingsRepository.settings.value.target
        return try {
            val value = block()
            _connectionState.value = ConnectionState.Connected(target)
            Result.success(value)
        } catch (e: PimBackendException) {
            if (e is PimBackendException.Unavailable) {
                _connectionState.value = ConnectionState.Unavailable(target, e.message ?: e.toString())
            }
            logger.w(TAG, "PIM bridge call failed: ${e.message}")
            Result.failure(e)
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        }
    }

    /** Asks the bridge for its status and calendars (setup screen, "Test Connection"). */
    suspend fun checkConnection(): Result<BridgeSummary> {
        val target = settingsRepository.settings.value.target
        backendChannel.resetConnectBackoff()
        return try {
            val status = client.getStatus()
            val calendars = if (status.akonadiState == AkonadiState.AKONADI_STATE_RUNNING) {
                val infos = client.listCalendars().map { it.toCalendarInfo() }
                _cachedCalendars.value = infos
                cachePrimed.set(true)
                infos.map { "${it.name} (${it.accountName})" }
            } else {
                emptyList()
            }
            _connectionState.value = ConnectionState.Connected(target)
            Result.success(
                BridgeSummary(
                    akonadiState = status.akonadiState.name,
                    brokenReason = status.brokenReason,
                    bridgeVersion = status.bridgeVersion,
                    akonadiVersion = status.akonadiVersion,
                    calendars = calendars,
                )
            )
        } catch (e: PimBackendException) {
            _connectionState.value = ConnectionState.Unavailable(target, e.message ?: e.toString())
            Result.failure(e)
        }
    }
}
