package ca.stefanm.ibus.gui.apps.videoPlayer.transcode

import ca.stefanm.ibus.lib.logging.Logger
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.math.roundToLong

/** Structured media metadata extracted from `ffprobe` JSON output (#198). */
data class VideoProbeResult(
    val file: File,
    val fileSizeBytes: Long,
    val durationMs: Long?,
    val width: Int?,
    val height: Int?,
    val videoCodec: String?,
    val audioCodec: String?,
    val overallBitrateBps: Long?,
    val videoBitrateBps: Long?,
    val fps: Double?,
) {
    /**
     * Best available bitrate estimate in bits/sec: prefers container overall bitrate, then
     * primary video stream bitrate, then derived `(fileSizeBytes * 8) / durationSeconds`.
     */
    val effectiveBitrateBps: Long?
        get() = overallBitrateBps?.takeIf { it > 0L }
            ?: videoBitrateBps?.takeIf { it > 0L }
            ?: durationMs?.takeIf { it > 0L }?.let { dur ->
                if (fileSizeBytes > 0L) (fileSizeBytes * 8_000L) / dur else null
            }
}

sealed interface VideoProbeOutcome {
    data class Success(val result: VideoProbeResult) : VideoProbeOutcome
    data class BinaryMissing(val binary: String, val message: String) : VideoProbeOutcome
    data class UnreadableFile(val file: File, val message: String) : VideoProbeOutcome
    data class ProbeFailed(val message: String, val exitCode: Int? = null) : VideoProbeOutcome
}

internal data class CommandResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
)

/**
 * `ffprobe` wrapper that extracts duration, resolution, codecs, bitrate, and file size (#198).
 * Handles missing `ffprobe` binaries and corrupt/unreadable files without throwing.
 */
class VideoProbe internal constructor(
    private val logger: Logger?,
    private val ffprobeBinary: String,
    private val timeoutSeconds: Long,
    private val commandRunner: (List<String>, Long) -> CommandResult,
) {
    @Inject
    constructor(logger: Logger) : this(
        logger = logger,
        ffprobeBinary = DEFAULT_FFPROBE_BINARY,
        timeoutSeconds = DEFAULT_TIMEOUT_SECONDS,
        commandRunner = ::runProcessBlocking,
    )

    suspend fun probe(file: File): VideoProbeOutcome = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return@withContext VideoProbeOutcome.UnreadableFile(
                file = file,
                message = "Cannot read video file: ${file.name}",
            )
        }

        val command = listOf(
            ffprobeBinary,
            "-v", "error",
            "-print_format", "json",
            "-show_format",
            "-show_streams",
            file.absolutePath,
        )

        val cmdResult = try {
            commandRunner(command, timeoutSeconds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            logger?.w(TAG, "ffprobe binary '$ffprobeBinary' unavailable: ${e.message}")
            return@withContext VideoProbeOutcome.BinaryMissing(
                binary = ffprobeBinary,
                message = "ffprobe is not installed or not on PATH",
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw CancellationException("ffprobe interrupted", e)
        } catch (e: Exception) {
            logger?.w(TAG, "ffprobe failed for ${file.name}: ${e.message}")
            return@withContext VideoProbeOutcome.ProbeFailed(
                message = e.message ?: "Failed to probe ${file.name}",
            )
        }

        if (cmdResult.exitCode != 0) {
            val detail = cmdResult.stderr.trim().ifEmpty { "exit code ${cmdResult.exitCode}" }
            logger?.w(TAG, "ffprobe exited ${cmdResult.exitCode} for ${file.name}: $detail")
            return@withContext VideoProbeOutcome.ProbeFailed(
                message = "ffprobe could not read ${file.name}: $detail",
                exitCode = cmdResult.exitCode,
            )
        }

        parseFfprobeJson(
            json = cmdResult.stdout,
            file = file,
            fallbackFileSizeBytes = file.length(),
        )
    }

    companion object {
        const val TAG = "VideoProbe"
        const val DEFAULT_FFPROBE_BINARY = "ffprobe"
        const val DEFAULT_TIMEOUT_SECONDS = 15L

        /** Pure parser for `ffprobe -print_format json -show_format -show_streams` output. */
        fun parseFfprobeJson(
            json: String,
            file: File,
            fallbackFileSizeBytes: Long = file.length(),
        ): VideoProbeOutcome {
            if (json.isBlank()) {
                return VideoProbeOutcome.ProbeFailed("Empty output from ffprobe for ${file.name}")
            }

            val root = try {
                JsonParser.parseString(json).asJsonObject
            } catch (e: Exception) {
                return VideoProbeOutcome.ProbeFailed("Invalid ffprobe JSON: ${e.message}")
            }

            val formatObj = root.getAsJsonObjectOrNull("format")
            val streams = root.getAsJsonArray("streams")
                ?.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
                .orEmpty()

            // Prefer real video streams over attached cover art (MP4/MKV embedded thumbnails).
            val videoStreams = streams.filter { it.stringOrNull("codec_type") == "video" }
            val primaryVideo = videoStreams.firstOrNull { !it.isAttachedPic() }
                ?: videoStreams.firstOrNull()
            val primaryAudio = streams.firstOrNull { it.stringOrNull("codec_type") == "audio" }

            val durationSec = formatObj?.doubleOrNull("duration")
                ?: primaryVideo?.doubleOrNull("duration")
            val durationMs = durationSec?.takeIf { it > 0.0 }?.let { (it * 1000.0).roundToLong() }

            if (primaryVideo == null) {
                return VideoProbeOutcome.ProbeFailed("No video stream found in ${file.name}")
            }

            val fileSizeBytes = formatObj?.longOrNull("size")?.takeIf { it > 0L }
                ?: fallbackFileSizeBytes.coerceAtLeast(0L)
            val width = primaryVideo.intOrNull("width")?.takeIf { it > 0 }
            val height = primaryVideo.intOrNull("height")?.takeIf { it > 0 }
            val videoCodec = primaryVideo.stringOrNull("codec_name")
            val audioCodec = primaryAudio?.stringOrNull("codec_name")
            val overallBitrateBps = formatObj?.longOrNull("bit_rate")?.takeIf { it > 0L }
            val videoBitrateBps = primaryVideo.longOrNull("bit_rate")?.takeIf { it > 0L }
            val fps = parseFrameRate(primaryVideo.stringOrNull("avg_frame_rate"))
                ?: parseFrameRate(primaryVideo.stringOrNull("r_frame_rate"))

            return VideoProbeOutcome.Success(
                VideoProbeResult(
                    file = file,
                    fileSizeBytes = fileSizeBytes,
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    videoCodec = videoCodec,
                    audioCodec = audioCodec,
                    overallBitrateBps = overallBitrateBps,
                    videoBitrateBps = videoBitrateBps,
                    fps = fps,
                )
            )
        }

        internal fun parseFrameRate(raw: String?): Double? {
            if (raw.isNullOrBlank() || raw.equals("N/A", ignoreCase = true)) return null
            val parts = raw.trim().split('/')
            return when (parts.size) {
                1 -> parts[0].toDoubleOrNull()?.takeIf { it > 0.0 && it.isFinite() }
                2 -> {
                    val num = parts[0].toDoubleOrNull() ?: return null
                    val den = parts[1].toDoubleOrNull() ?: return null
                    if (num <= 0.0 || den <= 0.0) null else (num / den).takeIf { it.isFinite() }
                }
                else -> null
            }
        }

        private fun JsonObject.getAsJsonObjectOrNull(key: String): JsonObject? =
            get(key)?.takeIf { it.isJsonObject }?.asJsonObject

        private fun JsonObject.stringOrNull(key: String): String? =
            get(key)?.takeIf { it.isJsonPrimitive }?.asString
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) }

        private fun JsonObject.longOrNull(key: String): Long? =
            stringOrNull(key)?.toLongOrNull()

        private fun JsonObject.intOrNull(key: String): Int? =
            stringOrNull(key)?.toIntOrNull()

        private fun JsonObject.doubleOrNull(key: String): Double? =
            stringOrNull(key)?.toDoubleOrNull()?.takeIf { it.isFinite() }

        private fun JsonObject.isAttachedPic(): Boolean =
            getAsJsonObjectOrNull("disposition")?.intOrNull("attached_pic") == 1

        private fun runProcessBlocking(command: List<String>, timeoutSeconds: Long): CommandResult {
            val process = ProcessBuilder(command).start()
            val stdoutBuilder = StringBuilder()
            val stderrBuilder = StringBuilder()

            val stdoutReader = Thread {
                process.inputStream.bufferedReader().use { reader ->
                    stdoutBuilder.append(reader.readText())
                }
            }.apply { isDaemon = true; start() }

            val stderrReader = Thread {
                process.errorStream.bufferedReader().use { reader ->
                    stderrBuilder.append(reader.readText())
                }
            }.apply { isDaemon = true; start() }

            return try {
                val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroy()
                    if (!process.waitFor(1, TimeUnit.SECONDS)) {
                        process.destroyForcibly()
                    }
                    throw RuntimeException("ffprobe timed out after ${timeoutSeconds}s")
                }
                stdoutReader.join(2_000L)
                stderrReader.join(2_000L)
                CommandResult(
                    exitCode = process.exitValue(),
                    stdout = stdoutBuilder.toString(),
                    stderr = stderrBuilder.toString(),
                )
            } catch (e: InterruptedException) {
                process.destroy()
                process.destroyForcibly()
                throw e
            }
        }
    }
}
