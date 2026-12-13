package ca.stefanm.ibus.lib.system.backends

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Controls the OS-level `e39pim` and `e39maps`/`e39maps-grpc` services on demand
 * on memory-constrained handhelds like CardputerZero (linster/e39-rpi-yocto#59).
 */
interface OnDemandBackendsRepository {
    val isFake: Boolean
    val status: StateFlow<OnDemandBackendsStatus>

    fun canControl(): Boolean
    suspend fun refresh(): OnDemandBackendsStatus
    suspend fun switchToPim(): Result<OnDemandBackendsStatus>
    suspend fun stopPim(): Result<OnDemandBackendsStatus>
    suspend fun switchToMaps(): Result<OnDemandBackendsStatus>
    suspend fun stopMaps(): Result<OnDemandBackendsStatus>
    suspend fun stopAll(): Result<OnDemandBackendsStatus>
}

/**
 * File-IPC implementation talking to `/usr/libexec/e39rpi-backends` via
 * `/run/e39rpi-backends/{request,state,result}` (`e39rpi-backends.path`).
 */
class SystemOnDemandBackendsRepository internal constructor(
    private val logger: Logger,
    private val runDir: File,
    private val pollTimeoutMs: Long,
    private val maxTransitionTimeoutMs: Long = MAX_ACTIVE_TRANSITION_TIMEOUT_MS,
) : OnDemandBackendsRepository {

    constructor(logger: Logger) : this(
        logger = logger,
        runDir = DEFAULT_RUN_DIR,
        pollTimeoutMs = DEFAULT_TIMEOUT_MS,
        maxTransitionTimeoutMs = MAX_ACTIVE_TRANSITION_TIMEOUT_MS,
    )

    companion object {
        const val TAG = "SystemBackendsRepo"
        val DEFAULT_RUN_DIR = File("/run/e39rpi-backends")
        // e39pim start/stop can take 25-60s+ under zram/SD contention on 1 GHz CM0.
        const val DEFAULT_TIMEOUT_MS = 120_000L
        // First-ever e39pim start runs podman load (~7 min on CM0); keep waiting while
        // e39rpi-backends has consumed the request and reports starting/stopping.
        const val MAX_ACTIVE_TRANSITION_TIMEOUT_MS = 600_000L
        private const val POLL_INTERVAL_MS = 150L
    }

    override val isFake: Boolean = false

    private val requestFile get() = File(runDir, "request")
    private val stateFile get() = File(runDir, "state")
    private val resultFile get() = File(runDir, "result")
    private val commandMutex = Mutex()

    private val _status = MutableStateFlow(readStateFile())
    override val status: StateFlow<OnDemandBackendsStatus> = _status.asStateFlow()

    override fun canControl(): Boolean = runDir.isDirectory && runDir.canWrite()

    override suspend fun refresh(): OnDemandBackendsStatus = withContext(Dispatchers.IO) {
        val next = readStateFile()
        _status.value = next
        next
    }

    override suspend fun switchToPim(): Result<OnDemandBackendsStatus> = sendCommand("switch-to-pim")
    override suspend fun stopPim(): Result<OnDemandBackendsStatus> = sendCommand("pim stop")
    override suspend fun switchToMaps(): Result<OnDemandBackendsStatus> = sendCommand("switch-to-maps")
    override suspend fun stopMaps(): Result<OnDemandBackendsStatus> = sendCommand("maps stop")
    override suspend fun stopAll(): Result<OnDemandBackendsStatus> = sendCommand("stop-all")

    private suspend fun sendCommand(command: String): Result<OnDemandBackendsStatus> = commandMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!canControl()) {
                val err = IllegalStateException("On-demand backend helper isn't installed on this system")
                _status.value = _status.value.copy(busy = false, lastError = err.message)
                return@withContext Result.failure(err)
            }

            _status.value = optimisticTransition(_status.value, command).copy(busy = true, lastError = null)
            val prevModMs = if (resultFile.isFile) resultFile.lastModified() else -1L
            val prevResult = runCatching { resultFile.readText().trim() }.getOrNull()

            val outcome = runCatching {
                val temp = File(runDir, "request.new")
                temp.writeText("$command\n")
                check(temp.renameTo(requestFile)) { "Could not write ${requestFile.path}" }

                val startedAt = System.currentTimeMillis()
                val baseDeadline = startedAt + pollTimeoutMs
                val hardDeadline = startedAt + maxOf(pollTimeoutMs, maxTransitionTimeoutMs)
                var resultLine: String? = null
                while (true) {
                    // Refresh live intermediate state (starting/stopping) while waiting.
                    val live = readStateFile()
                    _status.value = live.copy(busy = true, lastError = null)

                    val consumed = !requestFile.exists()
                    val curModMs = if (resultFile.isFile) resultFile.lastModified() else -1L
                    val curResult = if (resultFile.isFile) runCatching { resultFile.readText().trim() }.getOrNull() else null
                    if (consumed && curResult != null && (curModMs != prevModMs || curResult != prevResult)) {
                        resultLine = curResult
                        break
                    }
                    val now = System.currentTimeMillis()
                    val activelyTransitioning = consumed && (
                        live.pim == BackendRunState.STARTING ||
                            live.pim == BackendRunState.STOPPING ||
                            live.maps == BackendRunState.STARTING ||
                            live.maps == BackendRunState.STOPPING
                        )
                    val effectiveDeadline = if (activelyTransitioning) hardDeadline else baseDeadline
                    if (now >= effectiveDeadline) {
                        break
                    }
                    delay(POLL_INTERVAL_MS)
                }
                val line = resultLine ?: error("Timed out waiting for e39rpi-backends ($command)")
                if (line.startsWith("error")) {
                    error(line.removePrefix("error").trim().ifEmpty { line })
                }
                val finalState = readStateFile().copy(busy = false, lastError = null)
                _status.value = finalState
                finalState
            }
            outcome.onFailure { err ->
                logger.w(TAG, "Command '$command' failed: ${err.message}")
                _status.value = readStateFile().copy(busy = false, lastError = err.message ?: "Command failed")
            }
            outcome
        }
    }

    private fun optimisticTransition(cur: OnDemandBackendsStatus, cmd: String): OnDemandBackendsStatus = when (cmd) {
        "switch-to-pim" -> cur.copy(
            maps = if (cur.maps == BackendRunState.RUNNING) BackendRunState.STOPPING else cur.maps,
            pim = if (cur.pim != BackendRunState.UNAVAILABLE) BackendRunState.STARTING else cur.pim,
        )
        "pim stop" -> cur.copy(
            pim = if (cur.pim == BackendRunState.RUNNING) BackendRunState.STOPPING else cur.pim,
        )
        "switch-to-maps" -> cur.copy(
            pim = if (cur.pim == BackendRunState.RUNNING) BackendRunState.STOPPING else cur.pim,
            maps = if (cur.maps != BackendRunState.UNAVAILABLE) BackendRunState.STARTING else cur.maps,
        )
        "maps stop" -> cur.copy(
            maps = if (cur.maps == BackendRunState.RUNNING) BackendRunState.STOPPING else cur.maps,
        )
        "stop-all" -> cur.copy(
            pim = if (cur.pim == BackendRunState.RUNNING) BackendRunState.STOPPING else cur.pim,
            maps = if (cur.maps == BackendRunState.RUNNING) BackendRunState.STOPPING else cur.maps,
        )
        else -> cur
    }

    internal fun readStateFile(): OnDemandBackendsStatus {
        if (!stateFile.isFile) return OnDemandBackendsStatus()
        val kv = runCatching {
            stateFile.readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
                .associate {
                    val idx = it.indexOf('=')
                    it.substring(0, idx).trim() to it.substring(idx + 1).trim()
                }
        }.getOrDefault(emptyMap())
        return OnDemandBackendsStatus(
            pim = BackendRunState.fromWire(kv["pim"]),
            maps = BackendRunState.fromWire(kv["maps"]),
        )
    }
}

/** In-memory fake for dev laptops and deterministic unit tests. */
@ApplicationScope
class FakeOnDemandBackendsRepository @Inject constructor() : OnDemandBackendsRepository {
    override val isFake: Boolean = true

    private val _status = MutableStateFlow(OnDemandBackendsStatus())
    override val status: StateFlow<OnDemandBackendsStatus> = _status.asStateFlow()

    val recordedCommands = mutableListOf<String>()

    override fun canControl(): Boolean = true

    override suspend fun refresh(): OnDemandBackendsStatus = _status.value

    override suspend fun switchToPim(): Result<OnDemandBackendsStatus> {
        recordedCommands.add("switch-to-pim")
        _status.value = _status.value.copy(pim = BackendRunState.RUNNING, maps = BackendRunState.PAUSED, lastError = null)
        return Result.success(_status.value)
    }

    override suspend fun stopPim(): Result<OnDemandBackendsStatus> {
        recordedCommands.add("pim stop")
        _status.value = _status.value.copy(pim = BackendRunState.PAUSED, lastError = null)
        return Result.success(_status.value)
    }

    override suspend fun switchToMaps(): Result<OnDemandBackendsStatus> {
        recordedCommands.add("switch-to-maps")
        _status.value = _status.value.copy(pim = BackendRunState.PAUSED, maps = BackendRunState.RUNNING, lastError = null)
        return Result.success(_status.value)
    }

    override suspend fun stopMaps(): Result<OnDemandBackendsStatus> {
        recordedCommands.add("maps stop")
        _status.value = _status.value.copy(maps = BackendRunState.PAUSED, lastError = null)
        return Result.success(_status.value)
    }

    override suspend fun stopAll(): Result<OnDemandBackendsStatus> {
        recordedCommands.add("stop-all")
        _status.value = _status.value.copy(pim = BackendRunState.PAUSED, maps = BackendRunState.PAUSED, lastError = null)
        return Result.success(_status.value)
    }

    fun setStatusForTest(next: OnDemandBackendsStatus) {
        _status.value = next
    }
}

/** Persists on-demand backend toggles & status-chip visibility to `config.conf`. */
@ApplicationScope
class OnDemandBackendsSettingsRepository internal constructor(
    readInitial: () -> OnDemandBackendsSettings,
    private val persist: (OnDemandBackendsSettings) -> Unit,
    private val logger: Logger,
) {
    @Inject
    constructor(
        configurationStorage: ConfigurationStorage,
        logger: Logger,
    ) : this(
        readInitial = {
            val cfg = configurationStorage.config
            OnDemandBackendsSettings(
                enabled = cfg[E39Config.OnDemandBackendsConfig.enabled],
                showPimStatusChip = cfg[E39Config.OnDemandBackendsConfig.showPimStatusChip],
                showMapsStatusChip = cfg[E39Config.OnDemandBackendsConfig.showMapsStatusChip],
            )
        },
        persist = { next ->
            configurationStorage.config[E39Config.OnDemandBackendsConfig.enabled] = next.enabled
            configurationStorage.config[E39Config.OnDemandBackendsConfig.showPimStatusChip] = next.showPimStatusChip
            configurationStorage.config[E39Config.OnDemandBackendsConfig.showMapsStatusChip] = next.showMapsStatusChip
        },
        logger = logger,
    )

    private val _settings = MutableStateFlow(readInitial())
    val settings: StateFlow<OnDemandBackendsSettings> = _settings.asStateFlow()

    fun setEnabled(enabled: Boolean) = update { it.copy(enabled = enabled) }
    fun setShowPimStatusChip(show: Boolean) = update { it.copy(showPimStatusChip = show) }
    fun setShowMapsStatusChip(show: Boolean) = update { it.copy(showMapsStatusChip = show) }

    private fun update(transform: (OnDemandBackendsSettings) -> OnDemandBackendsSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        runCatching { persist(next) }.onFailure { err ->
            logger.w("OnDemandBackendsSettings", "Could not persist settings: ${err.message}")
        }
    }
}
