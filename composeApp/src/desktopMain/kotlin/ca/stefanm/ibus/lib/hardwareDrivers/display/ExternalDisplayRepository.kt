package ca.stefanm.ibus.lib.hardwareDrivers.display

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Exposes external HDMI TV output status & switching (CardputerZero LCD ↔ HDMI TV, #150).
 */
interface ExternalDisplayRepository {
    val state: StateFlow<ExternalDisplayState>
    val isFake: Boolean

    suspend fun refresh()
    suspend fun setPolicy(policy: DisplayOutputPolicy): Result<ExternalDisplayState>
    suspend fun setHdmiMode(mode: DisplayMode): Result<ExternalDisplayState>
}

/**
 * Reads `/run/e39rpi/display-state` and sends policy/mode requests via the
 * unprivileged systemd `.path` helper `/run/e39rpi-display/request`
 * (`linster/e39-rpi-yocto#37`).
 */
class SystemExternalDisplayRepository internal constructor(
    private val stateFile: File,
    private val requestFile: File,
    private val resultFile: File,
    private val logger: Logger,
    private val helperTimeoutMs: Long = 5_000L,
) : ExternalDisplayRepository {

    constructor(logger: Logger) : this(
        stateFile = File(System.getenv("E39_DISPLAY_STATE_FILE") ?: "/run/e39rpi/display-state"),
        requestFile = File(System.getenv("E39_DISPLAY_REQUEST_FILE") ?: "/run/e39rpi-display/request"),
        resultFile = File(System.getenv("E39_DISPLAY_RESULT_FILE") ?: "/var/lib/e39rpi-display/result"),
        logger = logger,
    )

    companion object {
        const val TAG = "ExternalDisplay"
    }

    override val isFake: Boolean = false

    private val _state = MutableStateFlow(readStateNow())
    override val state: StateFlow<ExternalDisplayState> = _state.asStateFlow()

    private fun canSwitchNow(): Boolean = requestFile.parentFile?.isDirectory == true

    private fun readStateNow(): ExternalDisplayState {
        val canSwitch = canSwitchNow()
        return if (stateFile.isFile && stateFile.canRead()) {
            runCatching { ExternalDisplayStateParser.parse(stateFile.readText(), canSwitch) }
                .onFailure { logger.w(TAG, "Failed reading ${stateFile.path}: ${it.message}") }
                .getOrElse { ExternalDisplayState(canSwitch = canSwitch) }
        } else {
            ExternalDisplayState(canSwitch = canSwitch)
        }
    }

    override suspend fun refresh() {
        _state.value = withContext(Dispatchers.IO) { readStateNow() }
    }

    override suspend fun setPolicy(policy: DisplayOutputPolicy): Result<ExternalDisplayState> =
        sendRequest("policy ${policy.token}")

    override suspend fun setHdmiMode(mode: DisplayMode): Result<ExternalDisplayState> =
        sendRequest("mode ${mode.token}")

    private suspend fun sendRequest(command: String): Result<ExternalDisplayState> = withContext(Dispatchers.IO) {
        if (!canSwitchNow()) {
            return@withContext Result.failure(IllegalStateException("Display switching helper not available on this system"))
        }
        val beforeMtime = if (resultFile.exists()) resultFile.lastModified() else -1L
        runCatching {
            requestFile.writeText("$command\n")
            val deadline = System.currentTimeMillis() + helperTimeoutMs
            var reply: String? = null
            while (System.currentTimeMillis() < deadline) {
                if (resultFile.exists() && resultFile.lastModified() != beforeMtime) {
                    reply = resultFile.readText().trim()
                    break
                }
                delay(50)
            }
            val next = readStateNow()
            _state.value = next
            if (reply != null && reply.startsWith("error")) {
                error(reply.removePrefix("error").trim().ifEmpty { "display helper error" })
            }
            next
        }
    }
}

/**
 * Controllable in-memory implementation for desktop dev, `DisplayDebugWindow`, and `uitest` (#150).
 */
@ApplicationScope
class FakeExternalDisplayRepository @Inject constructor() : ExternalDisplayRepository {

    override val isFake: Boolean = true

    private val _state = MutableStateFlow(DEFAULT_STATE)
    override val state: StateFlow<ExternalDisplayState> = _state.asStateFlow()

    override suspend fun refresh() {
        // State is already authoritative in memory.
    }

    override suspend fun setPolicy(policy: DisplayOutputPolicy): Result<ExternalDisplayState> {
        val cur = _state.value
        val nextActive = when (policy) {
            DisplayOutputPolicy.AUTO -> if (cur.hdmiConnected) DisplayOutputTarget.HDMI else DisplayOutputTarget.LCD
            DisplayOutputPolicy.FORCE_HDMI -> if (cur.hdmiConnected) DisplayOutputTarget.HDMI else DisplayOutputTarget.LCD
            DisplayOutputPolicy.FORCE_LCD -> DisplayOutputTarget.LCD
        }
        val (w, h) = if (nextActive == DisplayOutputTarget.HDMI) {
            val preferred = cur.availableHdmiModes.firstOrNull() ?: DisplayMode.HDMI_1080P
            if (cur.activeOutput == DisplayOutputTarget.HDMI) cur.activeWidthPx to cur.activeHeightPx
            else preferred.width to preferred.height
        } else {
            DisplayMode.LCD_CARDPUTER.width to DisplayMode.LCD_CARDPUTER.height
        }
        val next = cur.copy(
            policy = policy,
            activeOutput = nextActive,
            activeWidthPx = w,
            activeHeightPx = h,
        )
        _state.value = next
        return Result.success(next)
    }

    override suspend fun setHdmiMode(mode: DisplayMode): Result<ExternalDisplayState> {
        val cur = _state.value
        val modes = (listOf(mode) + cur.availableHdmiModes).distinct()
        val next = if (cur.activeOutput == DisplayOutputTarget.HDMI) {
            cur.copy(activeWidthPx = mode.width, activeHeightPx = mode.height, availableHdmiModes = modes)
        } else {
            cur.copy(availableHdmiModes = modes)
        }
        _state.value = next
        return Result.success(next)
    }

    /** Simulate plugging/unplugging an HDMI TV or setting arbitrary external display state. */
    fun simulate(
        hdmiConnected: Boolean,
        activeOutput: DisplayOutputTarget? = null,
        widthPx: Int? = null,
        heightPx: Int? = null,
        policy: DisplayOutputPolicy = _state.value.policy,
        canSwitch: Boolean = true,
    ): ExternalDisplayState {
        val resolvedOutput = activeOutput ?: when (policy) {
            DisplayOutputPolicy.FORCE_LCD -> DisplayOutputTarget.LCD
            DisplayOutputPolicy.AUTO, DisplayOutputPolicy.FORCE_HDMI ->
                if (hdmiConnected) DisplayOutputTarget.HDMI else DisplayOutputTarget.LCD
        }
        val w = widthPx ?: if (resolvedOutput == DisplayOutputTarget.HDMI) 1920 else 320
        val h = heightPx ?: if (resolvedOutput == DisplayOutputTarget.HDMI) 1080 else 170
        val next = _state.value.copy(
            activeOutput = resolvedOutput,
            hdmiConnected = hdmiConnected,
            activeWidthPx = w,
            activeHeightPx = h,
            policy = policy,
            canSwitch = canSwitch,
            simulated = true,
        )
        _state.value = next
        return next
    }

    fun reset() {
        _state.value = DEFAULT_STATE
    }

    companion object {
        val DEFAULT_STATE = ExternalDisplayState(
            activeOutput = DisplayOutputTarget.LCD,
            hdmiConnected = false,
            activeWidthPx = 320,
            activeHeightPx = 170,
            availableHdmiModes = ExternalDisplayState.DEFAULT_HDMI_MODES,
            policy = DisplayOutputPolicy.AUTO,
            canSwitch = true,
            simulated = true,
        )
    }
}
