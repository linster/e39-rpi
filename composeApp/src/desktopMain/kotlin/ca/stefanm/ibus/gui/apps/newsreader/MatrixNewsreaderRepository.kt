package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.chat.service.DripfeedCardRpcEventContent
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixAccountSummary
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.flatten
import de.connect2x.trixnity.client.flattenValues
import de.connect2x.trixnity.client.media
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.client.room.message.react
import de.connect2x.trixnity.client.room.toFlowList
import de.connect2x.trixnity.client.store.Room
import de.connect2x.trixnity.client.store.TimelineEvent
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.RedactedRoomEventContent
import de.connect2x.trixnity.core.model.events.UnknownEventContent
import de.connect2x.trixnity.core.model.events.block.EventContentBlocks
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.util.UUID
import javax.inject.Inject

/**
 * Matrix-backed data & action layer for the standalone Newsreader HMI app (#202).
 *
 * Uses `e39-rpi`'s existing multi-server [MatrixService] (Trixnity + H2 + `OkioMediaStore` +
 * offline outbox) — no dedicated HTTP `DripfeedClient` or custom offline queue needed.
 */
interface MatrixNewsreaderRepository {

    fun observeConnectionState(): Flow<NewsreaderConnectionState>

    fun observeAvailableRooms(): Flow<List<NewsreaderRoomSummary>>

    /**
     * Observes unread Dripfeed articles across the configured (or auto-detected) Matrix news rooms.
     * Reads directly from Trixnity's local H2 timeline store so previously synced cards render offline.
     */
    fun observeUnreadArticles(maxEventsPerRoom: Int = DEFAULT_MAX_EVENTS_PER_ROOM): Flow<List<DripfeedMatrixArticle>>

    /**
     * Observes `dev.esquilax.card.rpc_result` replies correlated to [targetEventId]
     * from Trixnity's local room timeline DB.
     */
    fun observeRpcResults(
        accountId: MatrixAccountId,
        roomId: RoomId,
        targetEventId: EventId,
        maxEvents: Int = DEFAULT_MAX_EVENTS_PER_ROOM,
    ): Flow<List<DripfeedRpcResult>>

    /** Sends an `m.reaction` (e.g. `"✅"` dismiss, `"🔖"` bookmark) through Trixnity's offline outbox. */
    suspend fun sendReaction(
        accountId: MatrixAccountId,
        roomId: RoomId,
        eventId: EventId,
        key: String,
    ): Result<String>

    /** Redacts an article event directly via Matrix. */
    suspend fun redactEvent(
        accountId: MatrixAccountId,
        roomId: RoomId,
        eventId: EventId,
        reason: String = "Dismissed from e39-rpi Newsreader",
    ): Result<EventId>

    /**
     * Dispatches a `dev.esquilax.card.rpc` event (`reader`, `comments`, `pdf`, `poll`) via Trixnity's
     * outbox and returns the correlated `requestId`.
     */
    suspend fun sendCardRpc(
        accountId: MatrixAccountId,
        roomId: RoomId,
        op: String,
        targetEventId: EventId? = null,
        args: Map<String, JsonElement> = emptyMap(),
    ): Result<String>

    /**
     * Resolves an `mxc://` attachment through Trixnity's `OkioMediaStore` and writes it atomically
     * to [targetFile] (e.g. for `PdfViewerScreen.openWithFilename(...)`).
     */
    suspend fun downloadMxcToFile(
        accountId: MatrixAccountId,
        mxcUri: String,
        targetFile: File,
    ): Result<File>

    /** Attempts to restart/reconnect the active Matrix account (used by Retry actions). */
    suspend fun retryConnection(): Boolean

    companion object {
        const val DEFAULT_MAX_EVENTS_PER_ROOM = 100
    }
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@ApplicationScope
class TrixnityNewsreaderRepository internal constructor(
    private val matrixService: MatrixService,
    private val settingsFlow: Flow<NewsreaderSettings>,
    private val logger: Logger,
) : MatrixNewsreaderRepository {

    @Inject
    constructor(
        matrixService: MatrixService,
        settingsRepository: NewsreaderSettingsRepository,
        logger: Logger,
    ) : this(
        matrixService = matrixService,
        settingsFlow = settingsRepository.settings,
        logger = logger,
    )

    companion object {
        private const val TAG = "MatrixNewsreaderRepo"
        private const val TIMELINE_DEBOUNCE_MS = 120L
    }

    private fun resolveTargetAccount(
        accounts: List<MatrixAccountSummary>,
        settings: NewsreaderSettings,
    ): MatrixAccountSummary? {
        val preferredId = settings.configuredAccountId
        if (preferredId != null) {
            return accounts.firstOrNull { it.id == preferredId }
        }
        return accounts.firstOrNull { it.isLoggedIn } ?: accounts.firstOrNull()
    }

    override fun observeConnectionState(): Flow<NewsreaderConnectionState> =
        combine(matrixService.accounts, settingsFlow) { accounts, settings ->
            if (accounts.isEmpty()) return@combine NewsreaderConnectionState.NoAccount
            val target = resolveTargetAccount(accounts, settings)
                ?: return@combine NewsreaderConnectionState.LoggedOut(
                    accountId = settings.configuredAccountId,
                    identityLabel = settings.configuredAccountId?.value,
                )
            if (!target.isLoggedIn) {
                return@combine NewsreaderConnectionState.LoggedOut(
                    accountId = target.id,
                    identityLabel = target.identityLabel,
                )
            }
            val sync = target.syncState
            if (sync == SyncState.RUNNING || sync == SyncState.INITIAL_SYNC || sync == SyncState.STARTED) {
                NewsreaderConnectionState.Connected(
                    accountId = target.id,
                    identityLabel = target.identityLabel,
                    syncState = sync,
                )
            } else {
                NewsreaderConnectionState.OfflineWithCache(
                    accountId = target.id,
                    identityLabel = target.identityLabel,
                    syncState = sync,
                )
            }
        }

    override fun observeAvailableRooms(): Flow<List<NewsreaderRoomSummary>> =
        combine(matrixService.accounts, settingsFlow) { accounts, settings ->
            resolveTargetAccount(accounts, settings) to settings
        }.flatMapLatest { (account, settings) ->
            val client = account?.takeIf { it.isLoggedIn }?.let { matrixService.getMatrixClient(it.id) }
                ?: return@flatMapLatest flowOf(emptyList())
            val pinned = settings.roomIds.toSet()
            client.room.getAll().flattenValues().map { rooms ->
                rooms.map { room ->
                    NewsreaderRoomSummary(
                        accountId = account.id,
                        roomId = room.roomId,
                        displayName = displayNameFor(room),
                        canonicalAlias = room.name?.explicitName,
                        isPinned = room.roomId.full in pinned,
                    )
                }.sortedWith(compareByDescending<NewsreaderRoomSummary> { it.isPinned }.thenBy { it.displayName.lowercase() })
            }
        }

    override fun observeUnreadArticles(maxEventsPerRoom: Int): Flow<List<DripfeedMatrixArticle>> =
        combine(matrixService.accounts, settingsFlow) { accounts, settings ->
            resolveTargetAccount(accounts, settings) to settings
        }.flatMapLatest { (account, settings) ->
            val client = account?.takeIf { it.isLoggedIn }?.let { matrixService.getMatrixClient(it.id) }
                ?: return@flatMapLatest flowOf(emptyList())
            val pinnedRoomIds = settings.roomIds.toSet()

            client.room.getAll().flattenValues().flatMapLatest { rooms ->
                val targetRooms = if (pinnedRoomIds.isEmpty()) {
                    rooms
                } else {
                    rooms.filter { it.roomId.full in pinnedRoomIds }
                }
                if (targetRooms.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    val perRoomFlows = targetRooms.map { room ->
                        observeRoomDripfeedArticles(
                            accountId = account.id,
                            client = client,
                            room = room,
                            maxEvents = maxEventsPerRoom,
                        )
                    }
                    combine(perRoomFlows) { lists ->
                        lists.asList()
                            .flatten()
                            .sortedByDescending { it.publishedAtMs ?: it.originTimestampMs }
                    }
                }
            }
        }

    private fun observeRoomDripfeedArticles(
        accountId: MatrixAccountId,
        client: MatrixClient,
        room: Room,
        maxEvents: Int,
    ): Flow<List<DripfeedMatrixArticle>> {
        val roomName = displayNameFor(room)
        return client.room.getLastTimelineEvents(room.roomId)
            .toFlowList(MutableStateFlow(maxEvents))
            .debounce(TIMELINE_DEBOUNCE_MS)
            .flatten()
            .map { timelineEvents ->
                extractUnreadArticles(
                    timelineEvents = timelineEvents,
                    accountId = accountId,
                    roomId = room.roomId,
                    roomName = roomName,
                )
            }
            .conflate()
    }

    override fun observeRpcResults(
        accountId: MatrixAccountId,
        roomId: RoomId,
        targetEventId: EventId,
        maxEvents: Int,
    ): Flow<List<DripfeedRpcResult>> {
        val client = matrixService.getMatrixClient(accountId) ?: return flowOf(emptyList())
        return client.room.getLastTimelineEvents(roomId)
            .toFlowList(MutableStateFlow(maxEvents))
            .debounce(TIMELINE_DEBOUNCE_MS)
            .flatten()
            .map { timelineEvents ->
                extractRpcResults(timelineEvents, targetEventId)
            }
            .conflate()
    }

    override suspend fun sendReaction(
        accountId: MatrixAccountId,
        roomId: RoomId,
        eventId: EventId,
        key: String,
    ): Result<String> = runCatching {
        val client = matrixService.getMatrixClient(accountId)
            ?: error("Matrix account '$accountId' is not active")
        client.room.sendMessage(roomId) {
            react(eventId, key)
        }
    }.onFailure { err ->
        logger.w(TAG, "sendReaction($key on ${eventId.full}) failed: ${err.message}")
    }

    override suspend fun redactEvent(
        accountId: MatrixAccountId,
        roomId: RoomId,
        eventId: EventId,
        reason: String,
    ): Result<EventId> {
        val client = matrixService.getMatrixClient(accountId)
            ?: return Result.failure(IllegalStateException("Matrix account '$accountId' is not active"))
        return client.api.room.redactEvent(
            roomId = roomId,
            eventId = eventId,
            reason = reason,
        ).onFailure { err ->
            logger.w(TAG, "redactEvent(${eventId.full}) failed: ${err.message}")
        }
    }

    override suspend fun sendCardRpc(
        accountId: MatrixAccountId,
        roomId: RoomId,
        op: String,
        targetEventId: EventId?,
        args: Map<String, JsonElement>,
    ): Result<String> = runCatching {
        val client = matrixService.getMatrixClient(accountId)
            ?: error("Matrix account '$accountId' is not active")
        val requestId = "req-${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val rawContent = DripfeedMatrixEventParser.buildRpcContent(
            requestId = requestId,
            op = op,
            targetEventId = targetEventId,
            args = args,
        )
        client.room.sendMessage(roomId) {
            content(DripfeedCardRpcEventContent(raw = rawContent))
        }
        requestId
    }.onFailure { err ->
        logger.w(TAG, "sendCardRpc(op=$op) failed: ${err.message}")
    }

    override suspend fun downloadMxcToFile(
        accountId: MatrixAccountId,
        mxcUri: String,
        targetFile: File,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(mxcUri.startsWith("mxc://")) { "Not an mxc:// URI: $mxcUri" }
            val client = matrixService.getMatrixClient(accountId)
                ?: error("Matrix account '$accountId' is not active")
            val platformMedia = client.media.getMedia(
                uri = mxcUri,
                onProgress = null,
                maxSize = 64L * 1024 * 1024,
            ).getOrThrow()
            val out = java.io.ByteArrayOutputStream()
            platformMedia.collect { chunk -> out.write(chunk) }
            val bytes = out.toByteArray()
            check(bytes.isNotEmpty()) { "Empty media bytes for $mxcUri" }
            targetFile.parentFile?.mkdirs()
            val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(targetFile)) {
                targetFile.writeBytes(bytes)
                tmp.delete()
            }
            targetFile
        }.onFailure { err ->
            logger.w(TAG, "downloadMxcToFile($mxcUri) failed: ${err.message}")
        }
    }

    override suspend fun retryConnection(): Boolean {
        val state = matrixService.ensureStarted()
        return state == MatrixClient.LoginState.LOGGED_IN
    }

    internal fun extractUnreadArticles(
        timelineEvents: List<TimelineEvent>,
        accountId: MatrixAccountId,
        roomId: RoomId,
        roomName: String,
    ): List<DripfeedMatrixArticle> {
        val articles = mutableListOf<DripfeedMatrixArticle>()
        for (timelineEvent in timelineEvents) {
            val content = timelineEvent.content?.getOrNull() ?: continue
            if (content is RedactedRoomEventContent) continue
            if (content !is RoomMessageEventContent.Unknown) continue
            val parsed = DripfeedMatrixEventParser.parseArticleMessage(
                raw = content.raw,
                accountId = accountId,
                roomId = roomId,
                roomName = roomName,
                eventId = timelineEvent.event.id,
                originTimestampMs = timelineEvent.event.originTimestamp,
            ) ?: continue
            articles += parsed
        }
        return articles
    }

    internal fun extractRpcResults(
        timelineEvents: List<TimelineEvent>,
        targetEventId: EventId,
    ): List<DripfeedRpcResult> {
        val results = mutableListOf<DripfeedRpcResult>()
        for (timelineEvent in timelineEvents) {
            val content = timelineEvent.content?.getOrNull() ?: continue
            if (content !is UnknownEventContent) continue
            if (content.eventType != DripfeedMatrixActions.RPC_RESULT_EVENT_TYPE) continue
            val parsed = DripfeedMatrixEventParser.parseRpcResult(
                raw = content.raw,
                eventId = timelineEvent.event.id,
                originTimestampMs = timelineEvent.event.originTimestamp,
            ) ?: continue
            if (parsed.targetEventId == targetEventId) {
                results += parsed
            }
        }
        return results.sortedByDescending { it.originTimestampMs }
    }

    private fun displayNameFor(room: Room): String =
        room.name?.explicitName?.takeIf { it.isNotBlank() }
            ?: room.roomId.full
}
