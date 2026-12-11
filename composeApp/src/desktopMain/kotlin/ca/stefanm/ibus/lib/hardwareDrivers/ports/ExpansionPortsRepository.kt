package ca.stefanm.ibus.lib.hardwareDrivers.ports

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Abstraction for CardputerZero Grove & 14-pin EXT header 5 V power and function-mux switches (#148).
 */
interface ExpansionPortsRepository {
    val isFake: Boolean
    val state: StateFlow<ExpansionPortsState>

    suspend fun refresh(): ExpansionPortsState
    suspend fun setEnabled(portSwitch: ExpansionPortSwitch, enabled: Boolean): Result<Unit>
}

/**
 * Production Linux LED sysfs implementation reading/writing `<ledsRoot>/<sysfsName>/brightness`
 * (`0`/`1`), with `ledsRoot` defaulting to `E39_LEDS_ROOT` env var or `/sys/class/leds`.
 */
class SysfsExpansionPortsRepository internal constructor(
    private val ledsRoot: File,
    private val logger: Logger,
) : ExpansionPortsRepository {

    constructor(logger: Logger) : this(
        ledsRoot = defaultRoot(),
        logger = logger,
    )

    companion object {
        const val TAG = "SysfsExpansionPorts"
        const val ROOT_ENV = "E39_LEDS_ROOT"

        fun defaultRoot(): File {
            val fromEnv = System.getenv(ROOT_ENV)?.trim()?.takeIf { it.isNotEmpty() }
            return File(fromEnv ?: "/sys/class/leds")
        }
    }

    override val isFake: Boolean = false

    private val _state = MutableStateFlow(readState())
    override val state: StateFlow<ExpansionPortsState> = _state.asStateFlow()

    override suspend fun refresh(): ExpansionPortsState = withContext(Dispatchers.IO) {
        val next = readState()
        _state.value = next
        next
    }

    override suspend fun setEnabled(portSwitch: ExpansionPortSwitch, enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val file = brightnessFile(portSwitch)
            check(file.isFile) { "${portSwitch.label} isn't present on this system (${file.path})" }
            check(file.canWrite()) { "${file.path} is not writable" }
            file.writeText(if (enabled) "1\n" else "0\n")
            Unit
        }.onFailure {
            logger.w(TAG, "setEnabled(${portSwitch.sysfsName}, $enabled) failed: ${it.message}")
        }.also {
            _state.value = readState()
        }
    }

    private fun brightnessFile(portSwitch: ExpansionPortSwitch): File = File(File(ledsRoot, portSwitch.sysfsName), "brightness")

    private fun readState(): ExpansionPortsState {
        val available = mutableSetOf<ExpansionPortSwitch>()
        val values = mutableMapOf<ExpansionPortSwitch, Boolean>()
        for (portSwitch in ExpansionPortSwitch.entries) {
            val file = brightnessFile(portSwitch)
            if (file.isFile && file.canRead()) {
                available += portSwitch
                val raw = runCatching { file.readText().trim().toIntOrNull() }.getOrNull() ?: 0
                values[portSwitch] = raw > 0
            }
        }
        return ExpansionPortsState(switches = values, available = available)
    }
}

/**
 * Controllable in-memory expansion port switches for desktop dev, `ExpansionPortsDebugWindow`,
 * and `uitest` (#148).
 */
@ApplicationScope
class FakeExpansionPortsRepository @Inject constructor(
    private val logger: Logger,
) : ExpansionPortsRepository {

    companion object {
        const val TAG = "FakeExpansionPortsRepo"
        val DEFAULT_STATE = ExpansionPortsState(
            switches = ExpansionPortSwitch.entries.associateWith { false },
            available = ExpansionPortSwitch.entries.toSet(),
        )
    }

    override val isFake: Boolean = true

    private var simulatePermissionError = false
    private val _state = MutableStateFlow(DEFAULT_STATE)
    override val state: StateFlow<ExpansionPortsState> = _state.asStateFlow()

    fun setPermissionError(enabled: Boolean) {
        simulatePermissionError = enabled
    }

    fun isSimulatingPermissionError(): Boolean = simulatePermissionError

    fun simulate(state: ExpansionPortsState) {
        _state.value = state
    }

    fun reset() {
        simulatePermissionError = false
        _state.value = DEFAULT_STATE
    }

    override suspend fun refresh(): ExpansionPortsState = _state.value

    override suspend fun setEnabled(portSwitch: ExpansionPortSwitch, enabled: Boolean): Result<Unit> {
        val currentState = _state.value
        if (!currentState.isAvailable(portSwitch)) {
            return Result.failure(IllegalStateException("${portSwitch.label} unavailable on this system"))
        }
        if (simulatePermissionError) {
            return Result.failure(SecurityException("Simulated permission error writing ${portSwitch.sysfsName}"))
        }
        logger.d(TAG, "Simulated ${portSwitch.sysfsName} -> ${if (enabled) 1 else 0}")
        _state.value = currentState.copy(switches = currentState.switches + (portSwitch to enabled))
        return Result.success(Unit)
    }
}
