package ca.stefanm.ibus.car.bordmonitor.input

import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.Closeable
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Named

/**
 * Priority tiers for consumers of [InputEvent.NextTrack] / [InputEvent.PrevTrack].
 * Higher [rank] wins; ties within the same tier go to the most recently registered consumer (LIFO).
 */
enum class TrackButtonPriority(val rank: Int) {
    /** Fallback background media sources (e.g. Bluetooth A2DP sink). */
    BACKGROUND_FALLBACK(10),
    /** Local background media player (e.g. MPD while playing or active). */
    BACKGROUND_MEDIA(20),
    /** Foreground screen/app actively claiming track buttons (e.g. PDF viewer, Mail reader). */
    FOREGROUND_APP(100),
}

enum class TrackButton {
    NEXT,
    PREV,
}

/**
 * Consumer registered with [TrackButtonArbiter].
 *
 * [isActive] is evaluated at dispatch time so a screen or background service can remain
 * registered while dynamically enabling/disabling its claim (for example, only while
 * scroll mode is active or while MPD is playing).
 */
interface TrackButtonHandler {
    val name: String
    val priority: TrackButtonPriority
    fun isActive(): Boolean = true
    suspend fun onTrackButton(button: TrackButton)
}

/** Handle returned by [TrackButtonArbiter.register]; call [unregister] or [close] to release. */
fun interface TrackButtonRegistration : AutoCloseable {
    fun unregister()
    override fun close() = unregister()
}

/**
 * Central arbiter for steering-wheel and radio [InputEvent.NextTrack] / [InputEvent.PrevTrack]
 * buttons across foreground HMI screens and background media services.
 *
 * Dispatches each track-button press to at most one active handler: the highest-[TrackButtonPriority]
 * active registration, breaking ties in LIFO (most-recently-registered) order.
 */
@ApplicationScope
class TrackButtonArbiter internal constructor(
    private val inputEvents: SharedFlow<InputEvent>,
    private val logger: Logger,
    private val scope: CoroutineScope,
) : Closeable {

    @Inject constructor(
        @Named(ApplicationModule.INPUT_EVENTS) inputEvents: SharedFlow<InputEvent>,
        logger: Logger,
    ) : this(
        inputEvents = inputEvents,
        logger = logger,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    companion object {
        const val TAG = "TrackButtonArbiter"
    }

    private data class Entry(
        val sequence: Long,
        val handler: TrackButtonHandler,
    )

    private val lock = Any()
    private val nextSequence = AtomicLong(1)
    private val entries = mutableListOf<Entry>()

    private val _registeredNames = MutableStateFlow<List<String>>(emptyList())
    /** Snapshot of currently registered handler names (highest priority first), for diagnostics. */
    val registeredNames: StateFlow<List<String>> = _registeredNames.asStateFlow()

    init {
        scope.launch {
            inputEvents.collect { event ->
                val button = when (event) {
                    InputEvent.NextTrack -> TrackButton.NEXT
                    InputEvent.PrevTrack -> TrackButton.PREV
                    else -> return@collect
                }
                dispatch(button)
            }
        }
    }

    fun register(handler: TrackButtonHandler): TrackButtonRegistration {
        val entry = Entry(nextSequence.getAndIncrement(), handler)
        synchronized(lock) {
            entries.add(entry)
            publishSnapshotLocked()
        }
        logger.d(TAG, "Registered '${handler.name}' (${handler.priority})")
        return TrackButtonRegistration {
            val removed = synchronized(lock) {
                entries.remove(entry).also { if (it) publishSnapshotLocked() }
            }
            if (removed) {
                logger.d(TAG, "Unregistered '${handler.name}' (${handler.priority})")
            }
        }
    }

    fun register(
        name: String,
        priority: TrackButtonPriority = TrackButtonPriority.FOREGROUND_APP,
        isActive: () -> Boolean = { true },
        onButton: suspend (TrackButton) -> Unit,
    ): TrackButtonRegistration = register(
        object : TrackButtonHandler {
            override val name: String = name
            override val priority: TrackButtonPriority = priority
            override fun isActive(): Boolean = isActive()
            override suspend fun onTrackButton(button: TrackButton) = onButton(button)
        }
    )

    /** Returns the handler that would currently receive a track button press, or `null` if none are active. */
    fun currentWinner(): TrackButtonHandler? {
        val snapshot = synchronized(lock) { entries.toList() }
        return snapshot
            .asSequence()
            .filter { runCatching { it.handler.isActive() }.getOrDefault(false) }
            .sortedWith(compareByDescending<Entry> { it.handler.priority.rank }.thenByDescending { it.sequence })
            .firstOrNull()
            ?.handler
    }

    /** Dispatches [button] to the current winning active handler; returns its name or `null` if unhandled. */
    suspend fun dispatch(button: TrackButton): String? {
        val winner = currentWinner()
        if (winner == null) {
            logger.d(TAG, "No active handler for $button")
            return null
        }
        logger.d(TAG, "Dispatching $button -> '${winner.name}' (${winner.priority})")
        try {
            winner.onTrackButton(button)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.w(TAG, "Handler '${winner.name}' threw on $button: ${e.message}")
        }
        return winner.name
    }

    private fun publishSnapshotLocked() {
        _registeredNames.value = entries
            .sortedWith(compareByDescending<Entry> { it.handler.priority.rank }.thenByDescending { it.sequence })
            .map { "${it.handler.name} (${it.handler.priority})" }
    }

    override fun close() {
        scope.cancel()
        synchronized(lock) {
            entries.clear()
            _registeredNames.value = emptyList()
        }
    }
}
