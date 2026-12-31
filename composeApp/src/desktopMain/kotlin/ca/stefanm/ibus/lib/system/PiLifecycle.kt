package ca.stefanm.ibus.lib.system

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Restarting the HMI, rebooting, and powering off the computer — e.g. when the Pico asks
 * (`PicoToPi PiSoftPowerRestartX / PiSoftPowerRestartPi / PiSoftPowerShutdown`) or from
 * CardputerZero's Power Menu (#143).
 *
 * On the e39-rpi image (`e39-rpi-yocto`) the HMI is the systemd user service [HMI_UNIT]
 * of the unprivileged user `hmi`, and the image has no polkit or sudo:
 * - Restarting the HMI: a user may manage its own user units, so
 *   `systemctl --user restart` (no-block: the restart stops this process).
 * - Rebooting & powering off need root: the HMI writes `"reboot\n"` or `"poweroff\n"`
 *   to [POWER_REQUEST], a folder only `hmi` may write to; a root path unit
 *   (`e39rpi-power.path`, `meta-e39rpi-gui`) sees it and executes the action.
 *
 * Elsewhere (a laptop, the old Raspbian image) these fail cleanly with a reason
 * rather than doing anything.
 */
@ApplicationScope
class PiLifecycle internal constructor(
    private val logger: Logger,
    private val powerRequestFile: File,
    private val envLookup: (String) -> String?,
) : SystemPowerController {

    @Inject
    constructor(logger: Logger) : this(
        logger = logger,
        powerRequestFile = POWER_REQUEST,
        envLookup = { System.getenv(it) },
    )

    companion object {
        const val TAG = "PiLifecycle"
        const val HMI_UNIT = "e39rpi-hmi.service"
        val POWER_REQUEST = File("/run/e39rpi-power/request")
    }

    override val isFake: Boolean = false

    private val _capabilities = MutableStateFlow(readCapabilities())
    override val capabilities: StateFlow<PowerCapabilities> = _capabilities.asStateFlow()

    private val _lastAction = MutableStateFlow<PowerAction?>(null)
    override val lastAction: StateFlow<PowerAction?> = _lastAction.asStateFlow()

    private val _actionHistory = MutableStateFlow<List<PowerActionRecord>>(emptyList())
    override val actionHistory: StateFlow<List<PowerActionRecord>> = _actionHistory.asStateFlow()

    /** Started by systemd as a service? (systemd sets INVOCATION_ID for its services.) */
    private fun runBySystemd(): Boolean = envLookup("INVOCATION_ID") != null

    private fun readCapabilities(): PowerCapabilities {
        val hasHelperDir = powerRequestFile.parentFile?.isDirectory == true
        return PowerCapabilities(
            canPowerControl = hasHelperDir,
            canRestartHmi = runBySystemd() || hasHelperDir,
        )
    }

    override fun canPowerControl(): Boolean = readCapabilities().canPowerControl

    override fun canRestartHmi(): Boolean = readCapabilities().canRestartHmi

    override fun refreshCapabilities() {
        _capabilities.value = readCapabilities()
    }

    /**
     * Ask systemd to restart the HMI (on Yocto/Pi), or write `restart_hmi` to [powerRequestFile]
     * when running under an external supervisor such as the Surface RT Podman container (#276).
     */
    override suspend fun restartHmi(): Result<Unit> {
        if (!runBySystemd() && powerRequestFile.parentFile?.isDirectory == true) {
            return writePowerRequest(PowerAction.RESTART_HMI)
        }
        return withContext(Dispatchers.IO) {
            val result = runCatching {
                check(runBySystemd()) { "the HMI wasn't started by systemd ($HMI_UNIT), so it can't restart itself" }
                logger.w(TAG, "Restarting the HMI ($HMI_UNIT)")
                val process = ProcessBuilder("systemctl", "--user", "--no-block", "restart", HMI_UNIT)
                    .redirectErrorStream(true)
                    .start()
                check(process.waitFor(10, TimeUnit.SECONDS)) { "systemctl didn't answer" }
                check(process.exitValue() == 0) {
                    "systemctl --user restart $HMI_UNIT: ${process.inputStream.bufferedReader().readText().trim()}"
                }
            }.onFailure { logger.e(TAG, "Can't restart the HMI: ${it.message}", it) }
            recordResult(PowerAction.RESTART_HMI, result)
            result
        }
    }

    /** Ask the image's `e39rpi-power` helper (root) to reboot. */
    override suspend fun reboot(): Result<Unit> = writePowerRequest(PowerAction.REBOOT)

    /** Ask the image's `e39rpi-power` helper (root) to power off. */
    override suspend fun poweroff(): Result<Unit> = writePowerRequest(PowerAction.POWEROFF)

    private suspend fun writePowerRequest(action: PowerAction): Result<Unit> = withContext(Dispatchers.IO) {
        val result = runCatching {
            val parent = powerRequestFile.parentFile
            check(parent != null && parent.isDirectory) {
                "no ${powerRequestFile.parent} (the image's e39rpi-power helper isn't installed)"
            }
            logger.w(TAG, "Asking for ${action.wireCommand} ($powerRequestFile)")
            powerRequestFile.writeText("${action.wireCommand}\n")
        }.onFailure { logger.e(TAG, "Can't ${action.wireCommand}: ${it.message}", it) }
        recordResult(action, result)
        result
    }

    private fun recordResult(action: PowerAction, result: Result<Unit>) {
        if (result.isSuccess) {
            _lastAction.value = action
        }
        _actionHistory.value = _actionHistory.value + PowerActionRecord(
            action = action,
            timestampMs = System.currentTimeMillis(),
            success = result.isSuccess,
            detail = result.exceptionOrNull()?.message ?: "OK",
        )
    }
}
