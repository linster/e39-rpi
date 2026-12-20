package ca.stefanm.ibus.gui.apps.videoPlayer.transcode

import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Target encoding presets tuned for smooth USB playback and software H.264 decoding (#198). */
enum class VideoTranscodePreset(
    val displayName: String,
    val shortLabel: String,
    val maxHeight: Int,
    val videoBitrateKbps: Int,
    val maxRateKbps: Int,
    val bufSizeKbps: Int,
    val audioBitrateKbps: Int,
) {
    STANDARD_480P(
        displayName = "480p (~1.5 Mbps)",
        shortLabel = "480p",
        maxHeight = 480,
        videoBitrateKbps = 1500,
        maxRateKbps = 1800,
        bufSizeKbps = 3000,
        audioBitrateKbps = 128,
    ),
    COMPACT_360P(
        displayName = "360p (~800 kbps)",
        shortLabel = "360p",
        maxHeight = 360,
        videoBitrateKbps = 800,
        maxRateKbps = 1000,
        bufSizeKbps = 1600,
        audioBitrateKbps = 96,
    );

    fun next(): VideoTranscodePreset {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    /** Estimated output size in bytes for [durationMs], including ~15% container/VBR headroom. */
    fun estimatedBytesWithMargin(durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        val totalKbps = (videoBitrateKbps + audioBitrateKbps).toDouble()
        val rawBytes = (totalKbps * 1000.0 / 8.0) * (durationMs / 1000.0)
        return (rawBytes * 1.15).roundToLong().coerceAtLeast(1L)
    }
}

/** Supported H.264 encoders for [VideoTranscoder]. */
enum class VideoEncoder(
    val ffmpegCodec: String,
    val displayName: String,
) {
    LIBX264(
        ffmpegCodec = "libx264",
        displayName = "Software (libx264)",
    ),
    H264_V4L2M2M(
        ffmpegCodec = "h264_v4l2m2m",
        displayName = "Hardware (V4L2 M2M)",
    ),
}

/** How [VideoTranscoder] handles an already-existing adjacent `<basename>.small.mp4`. */
enum class CollisionPolicy {
    /** Pick `<basename>.small-2.mp4`, `<basename>.small-3.mp4`, etc. if target already exists. */
    FIND_UNIQUE,

    /** Atomically replace `<basename>.small.mp4` on clean completion. */
    OVERWRITE,

    /** Fail preflight with [PreflightResult.Failed.OutputAlreadyExists] if target already exists. */
    FAIL_IF_EXISTS,
}

/** Pure path calculations for adjacent shrunk videos and atomic `.part` temporary files (#198). */
object VideoTranscodePaths {
    const val SMALL_SUFFIX = ".small"
    const val TARGET_EXTENSION = "mp4"

    private val SHRUNK_SUFFIX_REGEX = Regex("""(?i)\.small(?:-\d+)?$""")

    /** Returns true if [file] already follows the `<basename>.small.mp4` / `.small-N.mp4` convention. */
    fun isAlreadyShrunkName(file: File): Boolean =
        SHRUNK_SUFFIX_REGEX.containsMatchIn(file.nameWithoutExtension)

    /**
     * Strips any existing `.small` / `.small-N` suffix from [file]'s base name so re-shrinking
     * does not snowball into `movie.small.small.mp4`.
     */
    fun cleanBaseName(file: File): String {
        val raw = file.nameWithoutExtension.ifEmpty { file.name }
        val stripped = raw.replace(SHRUNK_SUFFIX_REGEX, "")
        return stripped.ifEmpty { raw }
    }

    /** Default adjacent shrunk path: `movie.mkv` -> `movie.small.mp4` in the same directory. */
    fun defaultAdjacentOutputFile(sourceFile: File): File {
        val base = cleanBaseName(sourceFile)
        val candidate = File(sourceFile.parentFile, "$base$SMALL_SUFFIX.$TARGET_EXTENSION")
        if (samePath(candidate, sourceFile)) {
            return File(sourceFile.parentFile, "$base$SMALL_SUFFIX-2.$TARGET_EXTENSION")
        }
        return candidate
    }

    /**
     * Resolves the final adjacent output path according to [policy]. Never returns [sourceFile]
     * itself so an in-place transcode can never clobber the original video.
     */
    fun resolveOutputFile(
        sourceFile: File,
        policy: CollisionPolicy,
        exists: (File) -> Boolean = { it.exists() },
    ): File {
        val base = cleanBaseName(sourceFile)
        val defaultTarget = defaultAdjacentOutputFile(sourceFile)

        return when (policy) {
            CollisionPolicy.OVERWRITE,
            CollisionPolicy.FAIL_IF_EXISTS -> defaultTarget

            CollisionPolicy.FIND_UNIQUE -> {
                if (!exists(defaultTarget) && !samePath(defaultTarget, sourceFile)) {
                    return defaultTarget
                }
                for (index in 2..999) {
                    val candidate = File(sourceFile.parentFile, "$base$SMALL_SUFFIX-$index.$TARGET_EXTENSION")
                    if (!exists(candidate) && !samePath(candidate, sourceFile)) {
                        return candidate
                    }
                }
                File(
                    sourceFile.parentFile,
                    "$base$SMALL_SUFFIX-${System.currentTimeMillis()}.$TARGET_EXTENSION"
                )
            }
        }
    }

    /** Hidden temporary file in the same directory as [outputFile] for atomic rename on completion. */
    fun tempPartFileFor(outputFile: File): File =
        File(outputFile.parentFile, ".${outputFile.name}.part")

    private fun samePath(a: File, b: File): Boolean =
        a.toPath().toAbsolutePath().normalize() == b.toPath().toAbsolutePath().normalize()
}

/** Compact formatting helpers tuned for small HMI displays (320x170, 400x234, 800x480). */
object VideoTranscodeFormatting {
    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatBitrate(bitsPerSecond: Long): String {
        if (bitsPerSecond <= 0L) return "unknown"
        return when {
            bitsPerSecond >= 1_000_000L -> String.format(Locale.US, "%.1f Mbps", bitsPerSecond / 1_000_000.0)
            bitsPerSecond >= 1_000L -> "${(bitsPerSecond / 1_000.0).roundToInt()} kbps"
            else -> "$bitsPerSecond bps"
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatSourceSummary(probe: VideoProbeResult): String {
        val parts = mutableListOf<String>()
        if (probe.width != null && probe.height != null) {
            parts.add("${probe.width}x${probe.height}")
        }
        probe.effectiveBitrateBps?.let { parts.add(formatBitrate(it)) }
        if (probe.fileSizeBytes > 0L) {
            parts.add(formatBytes(probe.fileSizeBytes))
        }
        probe.durationMs?.takeIf { it > 0L }?.let { parts.add(formatDuration(it)) }
        return if (parts.isEmpty()) "Unknown video details" else parts.joinToString(" · ")
    }

    fun formatProgressLine(progress: TranscodeProgress): String {
        val pctPart = progress.percent?.let { "${it.roundToInt()}%" }
        val timePart = if (progress.totalDurationMs != null && progress.totalDurationMs > 0L) {
            "${formatDuration(progress.encodedTimeMs)} / ${formatDuration(progress.totalDurationMs)}"
        } else {
            "${formatDuration(progress.encodedTimeMs)} encoded"
        }
        return if (pctPart != null) "Progress: $pctPart ($timePart)" else "Progress: $timePart"
    }

    fun formatSpeedEtaLine(progress: TranscodeProgress): String {
        val parts = mutableListOf<String>()
        progress.speed?.takeIf { it > 0.0 }?.let {
            parts.add(String.format(Locale.US, "%.1fx", it))
        }
        progress.etaMs?.takeIf { it >= 0L }?.let {
            parts.add("ETA ${formatDuration(it)}")
        }
        if (progress.outputSizeBytes > 0L) {
            parts.add(formatBytes(progress.outputSizeBytes))
        }
        return if (parts.isEmpty()) "Encoding..." else parts.joinToString(" · ")
    }

    fun formatCompletionSizeLine(sourceBytes: Long, outputBytes: Long): String {
        val base = "Size: ${formatBytes(sourceBytes)} -> ${formatBytes(outputBytes)}"
        if (sourceBytes <= 0L) return base
        val savedPct = (((sourceBytes - outputBytes).toDouble() / sourceBytes.toDouble()) * 100.0).roundToInt()
        return when {
            savedPct > 0 -> "$base (-$savedPct%)"
            savedPct < 0 -> "$base (+${-savedPct}%)"
            else -> base
        }
    }
}
