package ca.stefanm.ibus.lib.hardwareDrivers.display

/** Currently active display output on a dual-output handheld (CardputerZero LCD vs HDMI TV). */
enum class DisplayOutputTarget(val token: String, val label: String) {
    LCD("lcd", "Built-in LCD"),
    HDMI("hdmi", "HDMI TV");

    companion object {
        fun fromToken(raw: String?): DisplayOutputTarget =
            entries.firstOrNull { it.token.equals(raw?.trim(), ignoreCase = true) } ?: LCD
    }
}

/** User preference for selecting between built-in LCD and external HDMI TV. */
enum class DisplayOutputPolicy(val token: String, val label: String) {
    AUTO("auto", "Auto (HDMI when plugged in)"),
    FORCE_HDMI("hdmi", "Force HDMI"),
    FORCE_LCD("lcd", "Force Built-in LCD");

    companion object {
        fun fromToken(raw: String?): DisplayOutputPolicy =
            entries.firstOrNull { it.token.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class DisplayMode(
    val width: Int,
    val height: Int,
) {
    val label: String get() = "${width}×${height}"
    val token: String get() = "${width}x${height}"

    companion object {
        val HDMI_1080P = DisplayMode(1920, 1080)
        val HDMI_720P = DisplayMode(1280, 720)
        val LCD_CARDPUTER = DisplayMode(320, 170)

        fun parse(raw: String): DisplayMode? {
            val parts = raw.trim().lowercase().split("x")
            if (parts.size != 2) return null
            val w = parts[0].toIntOrNull() ?: return null
            val h = parts[1].toIntOrNull() ?: return null
            if (w < 160 || h < 120) return null
            return DisplayMode(w, h)
        }
    }
}

data class ExternalDisplayState(
    val activeOutput: DisplayOutputTarget = DisplayOutputTarget.LCD,
    val hdmiConnected: Boolean = false,
    val activeWidthPx: Int = 320,
    val activeHeightPx: Int = 170,
    val availableHdmiModes: List<DisplayMode> = DEFAULT_HDMI_MODES,
    val policy: DisplayOutputPolicy = DisplayOutputPolicy.AUTO,
    val canSwitch: Boolean = false,
    val simulated: Boolean = false,
) {
    val isHdmiActive: Boolean get() = activeOutput == DisplayOutputTarget.HDMI
    val activeResolutionLabel: String get() = "${activeWidthPx}×${activeHeightPx}"

    companion object {
        val DEFAULT_HDMI_MODES = listOf(DisplayMode.HDMI_1080P, DisplayMode.HDMI_720P)
    }
}

/** Parses `/run/e39rpi/display-state` written by `e39rpi-cardputer-display` (linster/e39-rpi-yocto#37). */
object ExternalDisplayStateParser {
    fun parse(text: String, canSwitch: Boolean): ExternalDisplayState {
        val kv = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .associate { line ->
                val idx = line.indexOf('=')
                line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }

        val active = DisplayOutputTarget.fromToken(kv["active"])
        val hdmiConnected = kv["hdmi_connected"] == "1" || kv["hdmi_connected"].equals("true", ignoreCase = true)
        val defaultW = if (active == DisplayOutputTarget.HDMI) 1920 else 320
        val defaultH = if (active == DisplayOutputTarget.HDMI) 1080 else 170
        val width = kv["width"]?.toIntOrNull()?.takeIf { it >= 160 } ?: defaultW
        val height = kv["height"]?.toIntOrNull()?.takeIf { it >= 120 } ?: defaultH
        val policy = DisplayOutputPolicy.fromToken(kv["policy"])
        val modes = kv["hdmi_modes"]
            ?.split(',')
            ?.mapNotNull { DisplayMode.parse(it) }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: ExternalDisplayState.DEFAULT_HDMI_MODES
        val simulated = kv["simulated"] == "1" || kv["simulated"].equals("true", ignoreCase = true)

        return ExternalDisplayState(
            activeOutput = active,
            hdmiConnected = hdmiConnected,
            activeWidthPx = width,
            activeHeightPx = height,
            availableHdmiModes = modes,
            policy = policy,
            canSwitch = canSwitch,
            simulated = simulated,
        )
    }
}
