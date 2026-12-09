package ca.stefanm.ibus.lib.system

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/** System power actions requested by the HMI or Pico (#143). */
enum class PowerAction(
    val wireCommand: String,
    val label: String,
) {
    POWEROFF("poweroff", "Power Off"),
    REBOOT("reboot", "Reboot"),
    RESTART_HMI("restart_hmi", "Restart HMI"),
}

/** Snapshot of whether the host OS supports poweroff/reboot and systemd HMI restarts. */
data class PowerCapabilities(
    val canPowerControl: Boolean,
    val canRestartHmi: Boolean,
)

/** Diagnostic history entry recorded when a power action is requested. */
data class PowerActionRecord(
    val action: PowerAction,
    val timestampMs: Long,
    val success: Boolean,
    val detail: String = "",
)

/**
 * Abstraction for shutting down, rebooting, or restarting the HMI (#143).
 *
 * Production uses [PiLifecycle] (writing `/run/e39rpi-power/request` for root `e39rpi-power.path`
 * and invoking `systemctl --user restart e39rpi-hmi.service`); desktop dev and `uitest` use
 * [FakeSystemPowerController] so tests never shut down the developer's machine.
 */
interface SystemPowerController {
    val isFake: Boolean
    val capabilities: StateFlow<PowerCapabilities>
    val lastAction: StateFlow<PowerAction?>
    val actionHistory: StateFlow<List<PowerActionRecord>>

    fun canPowerControl(): Boolean = capabilities.value.canPowerControl
    fun canRestartHmi(): Boolean = capabilities.value.canRestartHmi
    fun refreshCapabilities() {}

    suspend fun poweroff(): Result<Unit>
    suspend fun reboot(): Result<Unit>
    suspend fun restartHmi(): Result<Unit>
}

/**
 * Controllable dry-run implementation for desktop dev, `PowerDebugWindow`, and `uitest` (#143).
 */
@ApplicationScope
class FakeSystemPowerController @Inject constructor(
    private val logger: Logger,
) : SystemPowerController {

    companion object {
        const val TAG = "FakeSystemPowerController"
    }

    override val isFake: Boolean = true

    private val _capabilities = MutableStateFlow(
        PowerCapabilities(canPowerControl = true, canRestartHmi = true)
    )
    override val capabilities: StateFlow<PowerCapabilities> = _capabilities.asStateFlow()

    private val _lastAction = MutableStateFlow<PowerAction?>(null)
    override val lastAction: StateFlow<PowerAction?> = _lastAction.asStateFlow()

    private val _actionHistory = MutableStateFlow<List<PowerActionRecord>>(emptyList())
    override val actionHistory: StateFlow<List<PowerActionRecord>> = _actionHistory.asStateFlow()

    fun setCapabilities(canPowerControl: Boolean, canRestartHmi: Boolean) {
        _capabilities.value = PowerCapabilities(
            canPowerControl = canPowerControl,
            canRestartHmi = canRestartHmi,
        )
    }

    fun clearHistory() {
        _lastAction.value = null
        _actionHistory.value = emptyList()
    }

    fun reset() {
        setCapabilities(canPowerControl = true, canRestartHmi = true)
        clearHistory()
    }

    override suspend fun poweroff(): Result<Unit> = record(
        action = PowerAction.POWEROFF,
        allowed = canPowerControl(),
        unavailableReason = "Simulated power control unavailable",
    )

    override suspend fun reboot(): Result<Unit> = record(
        action = PowerAction.REBOOT,
        allowed = canPowerControl(),
        unavailableReason = "Simulated power control unavailable",
    )

    override suspend fun restartHmi(): Result<Unit> = record(
        action = PowerAction.RESTART_HMI,
        allowed = canRestartHmi(),
        unavailableReason = "Simulated HMI restart unavailable",
    )

    private fun record(
        action: PowerAction,
        allowed: Boolean,
        unavailableReason: String,
    ): Result<Unit> {
        val now = System.currentTimeMillis()
        return if (!allowed) {
            logger.w(TAG, "Simulated ${action.wireCommand} rejected: $unavailableReason")
            _actionHistory.value = _actionHistory.value + PowerActionRecord(
                action = action,
                timestampMs = now,
                success = false,
                detail = unavailableReason,
            )
            Result.failure(IllegalStateException(unavailableReason))
        } else {
            logger.w(TAG, "Simulated ${action.wireCommand} (dry-run)")
            _lastAction.value = action
            _actionHistory.value = _actionHistory.value + PowerActionRecord(
                action = action,
                timestampMs = now,
                success = true,
                detail = "Simulated (dry-run)",
            )
            Result.success(Unit)
        }
    }
}
