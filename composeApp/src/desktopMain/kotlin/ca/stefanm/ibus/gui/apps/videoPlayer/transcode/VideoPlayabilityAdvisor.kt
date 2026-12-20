package ca.stefanm.ibus.gui.apps.videoPlayer.transcode

/** Whether a probed video is likely to play smoothly over USB on the device (#198). */
enum class PlayabilityVerdict {
    OK,
    RECOMMEND_SHRINK,
}

data class PlayabilityAdvice(
    val verdict: PlayabilityVerdict,
    val reasons: List<String>,
    val suggestedPreset: VideoTranscodePreset,
    val summaryLine: String,
)

/**
 * Pure heuristic deciding whether a video is likely too heavy for smooth USB / software-decoded
 * playback on RPi / CardputerZero and suggesting a target [VideoTranscodePreset] (#198).
 */
object VideoPlayabilityAdvisor {

    data class Thresholds(
        /** Overall/effective bitrate above this is likely to stutter over USB or software decode. */
        val maxComfortableBitrateBps: Long = 3_500_000L, // 3.5 Mbps
        /** Height above 720p is needlessly heavy for 320x170 / 400x234 / 800x480 displays. */
        val maxComfortableHeight: Int = 720,
        /** Width above 1280px triggers shrink recommendation even for ultrawide videos. */
        val maxComfortableWidth: Int = 1280,
        /** Single files above 1.5 GB are cumbersome on USB media. */
        val maxComfortableFileSizeBytes: Long = 1_500L * 1024L * 1024L,
        /** Codecs expensive to software-decode above [heavyCodecMaxHeight]. */
        val heavyVideoCodecs: Set<String> = setOf("hevc", "h265", "av1", "vp9"),
        val heavyCodecMaxHeight: Int = 480,
    )

    val DEFAULT_THRESHOLDS = Thresholds()

    fun advise(
        probe: VideoProbeResult,
        thresholds: Thresholds = DEFAULT_THRESHOLDS,
        preferCompactDisplay: Boolean = false,
    ): PlayabilityAdvice {
        val reasons = mutableListOf<String>()

        val bitrate = probe.effectiveBitrateBps
        if (bitrate != null && bitrate > thresholds.maxComfortableBitrateBps) {
            reasons.add(
                "High bitrate (${VideoTranscodeFormatting.formatBitrate(bitrate)} > " +
                    "${VideoTranscodeFormatting.formatBitrate(thresholds.maxComfortableBitrateBps)})"
            )
        }

        val width = probe.width
        val height = probe.height
        val resolutionTooHigh = (height != null && height > thresholds.maxComfortableHeight) ||
            (width != null && width > thresholds.maxComfortableWidth)
        if (resolutionTooHigh) {
            val resLabel = if (width != null && height != null) "${width}x${height}" else "${height ?: width}px"
            reasons.add("High resolution ($resLabel)")
        }

        val codec = probe.videoCodec?.lowercase()
        if (codec != null && codec in thresholds.heavyVideoCodecs && (height == null || height > thresholds.heavyCodecMaxHeight)) {
            reasons.add("Heavy codec ($codec)")
        }

        if (probe.fileSizeBytes > thresholds.maxComfortableFileSizeBytes) {
            reasons.add("Large file (${VideoTranscodeFormatting.formatBytes(probe.fileSizeBytes)})")
        }

        val suggestedPreset = when {
            preferCompactDisplay -> VideoTranscodePreset.COMPACT_360P
            height != null && height <= VideoTranscodePreset.STANDARD_480P.maxHeight && reasons.isNotEmpty() ->
                VideoTranscodePreset.COMPACT_360P
            else -> VideoTranscodePreset.STANDARD_480P
        }

        val verdict = if (reasons.isEmpty()) {
            PlayabilityVerdict.OK
        } else {
            PlayabilityVerdict.RECOMMEND_SHRINK
        }

        val summaryLine = when (verdict) {
            PlayabilityVerdict.OK -> "Advice: Looks lightweight for USB playback"
            PlayabilityVerdict.RECOMMEND_SHRINK -> "Advice: Shrink recommended (${reasons.first()})"
        }

        return PlayabilityAdvice(
            verdict = verdict,
            reasons = reasons,
            suggestedPreset = suggestedPreset,
            summaryLine = summaryLine,
        )
    }
}
