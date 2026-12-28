package ca.stefanm.ibus.gui.pim.calendar.repo.backend

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import ca.stefanm.ibus.lib.system.backends.OnDemandBackendsRepository
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.StatusRuntimeException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The gRPC connection to the PIM bridge (e39-rpi-pim), for the clients in
 * this package.
 *
 * One channel (HTTP/2 connection) for all services, rebuilt when
 * [PimBackendSettingsRepository.settings] changes. No TLS: the bridge
 * listens on localhost, on the Pi or on the laptop during development.
 */
@ApplicationScope
class PimBackendChannel internal constructor(
    private val settingsProvider: () -> PimBackendSettings,
    private val onDemandBackendsRepository: OnDemandBackendsRepository,
    private val logger: Logger,
) {
    @Inject
    constructor(
        settingsRepository: PimBackendSettingsRepository,
        onDemandBackendsRepository: OnDemandBackendsRepository,
        logger: Logger,
    ) : this(
        settingsProvider = { settingsRepository.settings.value },
        onDemandBackendsRepository = onDemandBackendsRepository,
        logger = logger,
    )
    companion object {
        const val TAG = "PimBackendChannel"

        /**
         * Deadline for each call. Queries on the CardputerZero CM0 (SQLite on
         * the SD card, zram swap, initial multi-calendar Google sync) can take
         * well over 15 s under load, so allow 45 s.
         */
        const val CALL_TIMEOUT_SECONDS = 45L

        /**
         * Fast retry cadence while the on-demand PIM backend is warming up
         * (e.g. e39pim-bridge starting Akonadi before binding 127.0.0.1:50052).
         */
        val WARMUP_RETRY_INTERVAL: Duration = 2.seconds

        /** Number of fast warm-up retries (~40 s) before backing off to normalInterval. */
        const val WARMUP_FAST_ATTEMPTS = 20

        /**
         * Unary gRPC inbound message cap (32 MiB), matching `e39-rpi-pim`'s
         * `GrpcServer::MaxMessageSizeBytes` so mail & calendar attachments up
         * to 25 MiB transfer cleanly (#242).
         */
        const val MAX_MESSAGE_SIZE_BYTES = 32 * 1024 * 1024
    }

    /** Current OS-level PIM backend state (RUNNING / STARTING / PAUSED / UNAVAILABLE). */
    val currentPimBackendState: BackendRunState
        get() = onDemandBackendsRepository.status.value.pim

    /** Stream of distinct OS-level PIM backend states. */
    val pimBackendState: Flow<BackendRunState> =
        onDemandBackendsRepository.status.map { it.pim }.distinctUntilChanged()

    /**
     * Emits whenever the on-demand PIM backend transitions into [BackendRunState.RUNNING]
     * from another state (e.g. STARTING -> RUNNING), so waiting PIM repositories wake up
     * immediately without waiting out a full retry interval.
     */
    val pimBecameRunning: Flow<Unit> = flow {
        var previous = currentPimBackendState
        pimBackendState.collect { next ->
            if (previous != BackendRunState.RUNNING && next == BackendRunState.RUNNING) {
                emit(Unit)
            }
            previous = next
        }
    }

    /**
     * Suspends before retrying a failed PIM call: wakes immediately if the on-demand
     * PIM backend transitions to [BackendRunState.RUNNING], uses [WARMUP_RETRY_INTERVAL]
     * while PIM is starting or during initial warm-up, and resets gRPC's exponential
     * connect backoff before returning.
     */
    suspend fun awaitRetry(normalInterval: Duration, fastWarmup: Boolean = false) {
        val wait = if (currentPimBackendState == BackendRunState.STARTING || fastWarmup) {
            WARMUP_RETRY_INTERVAL
        } else {
            normalInterval
        }
        withTimeoutOrNull(wait) {
            pimBecameRunning.first()
        }
        resetConnectBackoff()
    }

    private var current: Pair<PimBackendSettings, ManagedChannel>? = null

    @Synchronized
    fun channel(): ManagedChannel {
        val settings = settingsProvider()
        current?.let { (forSettings, channel) ->
            if (forSettings == settings) return channel
            channel.shutdown()
        }
        logger.d(TAG, "Connecting to the PIM bridge at ${settings.target}")
        val channel = ManagedChannelBuilder.forAddress(settings.host, settings.port)
            .usePlaintext()
            .maxInboundMessageSize(MAX_MESSAGE_SIZE_BYTES)
            // Change streams (WatchChanges) stay open; ping so a bridge that
            // went away is noticed.
            .keepAliveTime(1, TimeUnit.MINUTES)
            .build()
        current = settings to channel
        return channel
    }

    /**
     * After a failed connection gRPC waits (exponential backoff, up to 2
     * minutes) before trying again, failing calls fast meanwhile. Call this
     * before retrying so a bridge that came up is reached right away.
     */
    @Synchronized
    fun resetConnectBackoff() {
        current?.second?.resetConnectBackoff()
    }
}

/**
 * A failed call to the PIM bridge, by what the caller can do about it (see
 * e39pim.v1 common.proto for the codes).
 */
sealed class PimBackendException(message: String, cause: Throwable?) : Exception(message, cause) {
    /** The bridge isn't reachable (not running, wrong host/port), is too slow, or Akonadi isn't running yet. */
    class Unavailable(message: String, cause: Throwable?) : PimBackendException(message, cause)
    class NotFound(message: String, cause: Throwable?) : PimBackendException(message, cause)
    /** The bridge rejected the request; [message] says why. */
    class InvalidArgument(message: String, cause: Throwable?) : PimBackendException(message, cause)
    /** A server refused the user name or password (adding an account). */
    class Unauthenticated(message: String, cause: Throwable?) : PimBackendException(message, cause)
    /** E.g. the calendar is read-only. */
    class FailedPrecondition(message: String, cause: Throwable?) : PimBackendException(message, cause)
    /** The event changed meanwhile (e.g. a sync came in): reload and try again. */
    class Conflict(message: String, cause: Throwable?) : PimBackendException(message, cause)
    /** The bridge doesn't do this yet. */
    class Unimplemented(message: String, cause: Throwable?) : PimBackendException(message, cause)
    class Failed(message: String, cause: Throwable?) : PimBackendException(message, cause)

    companion object {
        fun from(e: Throwable): PimBackendException {
            val status = when (e) {
                is StatusException -> e.status
                is StatusRuntimeException -> e.status
                else -> return e as? PimBackendException ?: Failed(e.message ?: e.toString(), e)
            }
            val message = status.description ?: status.code.name
            return when (status.code) {
                // For connection failures gRPC says "io exception"; the root
                // cause says what happened (e.g. "Connection refused").
                Status.Code.UNAVAILABLE -> Unavailable(rootCauseMessage(e) ?: message, e)
                Status.Code.DEADLINE_EXCEEDED -> Unavailable("No answer in time", e)
                Status.Code.NOT_FOUND -> NotFound(message, e)
                Status.Code.INVALID_ARGUMENT -> InvalidArgument(message, e)
                Status.Code.UNAUTHENTICATED -> Unauthenticated(message, e)
                Status.Code.FAILED_PRECONDITION -> FailedPrecondition(message, e)
                Status.Code.ABORTED -> Conflict(message, e)
                Status.Code.UNIMPLEMENTED -> Unimplemented(message, e)
                else -> Failed("${status.code}: $message", e)
            }
        }

        private fun rootCauseMessage(e: Throwable): String? {
            var cause: Throwable = e
            while (cause.cause != null && cause.cause !== cause) cause = cause.cause!!
            return cause.message?.substringAfterLast(": ")?.takeIf { cause !== e }
        }
    }
}

/** Run a gRPC call, turning gRPC errors into [PimBackendException]. */
internal suspend fun <T> pimCall(block: suspend () -> T): T =
    try {
        block()
    } catch (e: StatusException) {
        throw PimBackendException.from(e)
    } catch (e: StatusRuntimeException) {
        throw PimBackendException.from(e)
    }
