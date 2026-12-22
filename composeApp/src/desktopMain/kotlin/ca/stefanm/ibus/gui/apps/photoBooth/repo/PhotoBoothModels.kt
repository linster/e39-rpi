package ca.stefanm.ibus.gui.apps.photoBooth.repo

import java.io.File

/** A Linux V4L2 video capture device (or simulated camera in [FakeCameraRepository]) (#231). */
data class CameraDeviceInfo(
    val path: String,
    val name: String,
    val index: Int = 0,
) {
    val shortLabel: String
        get() = name.trim().ifEmpty { path }
}

/** Target capture resolutions balanced between 512 MB CardputerZero and desktop webcams (#231). */
enum class CameraResolutionPreset(
    val label: String,
    val width: Int,
    val height: Int,
) {
    SD_640X480("640×480", 640, 480),
    HD_1280X720("1280×720", 1280, 720);

    fun next(): CameraResolutionPreset {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

/** Knob-cycled countdown timer options for the Photo Booth shutter (#231). */
enum class CountdownTimerOption(
    val seconds: Int,
    val shortLabel: String,
    val label: String,
) {
    OFF(0, "Off", "Off (Instant)"),
    SEC_3(3, "3s", "3 seconds"),
    SEC_5(5, "5s", "5 seconds"),
    SEC_10(10, "10s", "10 seconds");

    fun next(): CountdownTimerOption {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromSeconds(seconds: Int): CountdownTimerOption =
            entries.firstOrNull { it.seconds == seconds } ?: OFF
    }
}

/** Single-shot vs multi-shot Photo Booth burst strip options (#231). */
enum class BurstModeOption(
    val shots: Int,
    val label: String,
) {
    SINGLE(1, "Single Shot"),
    BURST_3(3, "3-Shot Strip"),
    BURST_4(4, "4-Shot Strip");

    fun next(): BurstModeOption {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromShots(shots: Int): BurstModeOption =
            entries.firstOrNull { it.shots == shots } ?: SINGLE
    }
}

/** Lifecycle state of the Photo Booth camera session. */
sealed interface CameraSessionState {
    data object Idle : CameraSessionState
    data class Starting(val device: CameraDeviceInfo?) : CameraSessionState
    data class Streaming(
        val device: CameraDeviceInfo,
        val resolution: CameraResolutionPreset,
        val autoFocusEnabled: Boolean,
        val autoExposureEnabled: Boolean,
    ) : CameraSessionState
    data class NoCamera(val message: String) : CameraSessionState
    data class Error(val message: String) : CameraSessionState
}

/** Summary of best-effort V4L2 auto-focus / auto-exposure control configuration. */
data class V4l2AutoControlResult(
    val toolAvailable: Boolean,
    val autoFocusApplied: Boolean,
    val autoExposureApplied: Boolean,
    val autoWhiteBalanceApplied: Boolean,
)

/** Result of capturing one or more photos in a Photo Booth session. */
data class CapturedPhotoBatch(
    val files: List<File>,
) {
    val latest: File get() = files.last()
}
