package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import kotlin.math.roundToInt

/** Snapshot of hardware backlight state (#145). */
data class BacklightState(
    /** User-configured active brightness percentage (`5..100`). */
    val percent: Int,
    /** Raw value currently written to sysfs `brightness`. */
    val rawBrightness: Int,
    /** Sysfs `max_brightness` (e.g. 100 on CardputerZero `m5stack,pwm-backlight`, 255/4095 on laptops). */
    val maxBrightness: Int,
    val screenOn: Boolean,
    val dimmed: Boolean,
    /** Idle screen-off timeout in seconds (`0` = Never). */
    val timeoutSeconds: Int,
    val deviceName: String? = null,
)

/** Standard idle screen-timeout choices for `BacklightSettingsScreen` (#145). */
enum class ScreenTimeoutOption(
    val seconds: Int,
    val label: String,
) {
    NEVER(0, "Never"),
    SEC_30(30, "30 sec"),
    MIN_1(60, "1 min"),
    MIN_2(120, "2 min"),
    MIN_5(300, "5 min");

    companion object {
        fun fromSeconds(seconds: Int): ScreenTimeoutOption =
            entries.firstOrNull { it.seconds == seconds } ?: MIN_1

        fun formatSeconds(seconds: Int): String =
            entries.firstOrNull { it.seconds == seconds }?.label ?: "${seconds}s"
    }
}

/** Hardware brightness hotkey actions (`KEY_BRIGHTNESSUP` / `KEY_BRIGHTNESSDOWN`). */
enum class BrightnessKeyAction {
    UP,
    DOWN,
}

/** Strongly-typed reasons that suppress idle screen dimming and blanking (#145). */
sealed interface ScreenBlankInhibitor {
    val label: String

    data object VideoPlayback : ScreenBlankInhibitor {
        override val label: String = "Video playback"
    }

    data object Slideshow : ScreenBlankInhibitor {
        override val label: String = "Slideshow"
    }

    data object VideoTranscode : ScreenBlankInhibitor {
        override val label: String = "Video transcode"
    }

    data object PhotoBooth : ScreenBlankInhibitor {
        override val label: String = "Photo Booth"
    }

    data object ArchiveOperation : ScreenBlankInhibitor {
        override val label: String = "Archive operation"
    }
}

/** Pure scaling and clamping helpers between 5..100% and arbitrary `max_brightness` ranges. */
object BacklightMath {
    const val MIN_ACTIVE_PERCENT = 5
    const val MAX_PERCENT = 100
    const val DIM_PERCENT = 15
    const val HOTKEY_STEP_PERCENT = 10

    fun clampActivePercent(percent: Int): Int = percent.coerceIn(MIN_ACTIVE_PERCENT, MAX_PERCENT)

    fun percentToRaw(percent: Int, maxBrightness: Int): Int {
        if (maxBrightness <= 0) return 0
        val clamped = percent.coerceIn(0, MAX_PERCENT)
        if (clamped == 0) return 0
        return ((clamped * maxBrightness) / 100.0).roundToInt().coerceIn(1, maxBrightness)
    }

    fun rawToPercent(rawBrightness: Int, maxBrightness: Int): Int {
        if (maxBrightness <= 0) return 0
        return ((rawBrightness.coerceIn(0, maxBrightness) * 100.0) / maxBrightness).roundToInt().coerceIn(0, MAX_PERCENT)
    }
}
