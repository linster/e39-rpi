package ca.stefanm.ibus.gui.apps.videoPlayer.transcode

import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

data class TranscodeRequest(
    val sourceFile: File,
    val preset: VideoTranscodePreset = VideoTranscodePreset.STANDARD_480P,
    val collisionPolicy: CollisionPolicy = CollisionPolicy.FIND_UNIQUE,
    val sourceDurationMs: Long? = null,
    val preferHardwareEncoder: Boolean = false,
)

/** Real-time progress snapshot parsed from `ffmpeg -progress pipe:1 -nostats` (#198). */
data class TranscodeProgress(
    val percent: Float?,
    val encodedTimeMs: Long,
    val totalDurationMs: Long?,
    val speed: Double?,
    val etaMs: Long?,
    val outputSizeBytes: Long,
    val fps: Double?,
)

sealed interface TranscodeEvent {
    data class Progress(val progress: TranscodeProgress) : TranscodeEvent
    data class Completed(
        val outputFile: File,
        val outputSizeBytes: Long,
        val elapsedMs: Long,
    ) : TranscodeEvent
    data class Failed(
        val message: String,
        val exitCode: Int? = null,
    ) : TranscodeEvent
}

sealed interface PreflightResult {
    data class Ready(
        val outputFile: File,
        val tempPartFile: File,
        val requiredBytes: Long,
        val usableSpaceBytes: Long,
    ) : PreflightResult

    sealed interface Failed : PreflightResult {
        val message: String

        data class SourceMissing(val file: File) : Failed {
            override val message: String = "Source video not found or unreadable: ${file.name}"
        }

        data class FfmpegMissing(val binary: String) : Failed {
            override val message: String = "ffmpeg ('$binary') is not installed or not on PATH"
        }

        data class DirectoryNotWritable(val directory: File) : Failed {
            override val message: String = "Folder is read-only: ${directory.name.ifEmpty { directory.absolutePath }}"
        }

        data class OutputAlreadyExists(val outputFile: File) : Failed {
            override val message: String = "Target file already exists: ${outputFile.name}"
        }

        data class InsufficientDiskSpace(
            val requiredBytes: Long,
            val availableBytes: Long,
        ) : Failed {
            override val message: String =
                "Not enough space (need ~${VideoTranscodeFormatting.formatBytes(requiredBytes)}, " +
                    "have ${VideoTranscodeFormatting.formatBytes(availableBytes)})"
        }
    }
}

/**
 * Stateful parser for `ffmpeg -progress pipe:1` key=value blocks.
 * Emits a [TranscodeProgress] snapshot on each `progress=continue` or `progress=end` line.
 */
class FfmpegProgressParser(
    private val totalDurationMs: Long?,
) {
    private var outTimeUs: Long? = null
    private var totalSizeBytes: Long = 0L
    private var speed: Double? = null
    private var fps: Double? = null

    fun feedLine(rawLine: String): TranscodeProgress? {
        val line = rawLine.trim()
        val eqIdx = line.indexOf('=')
        if (eqIdx <= 0) return null

        val key = line.substring(0, eqIdx).trim()
        val value = line.substring(eqIdx + 1).trim()

        when (key) {
            "out_time_us" -> {
                value.toLongOrNull()?.takeIf { it >= 0L }?.let { outTimeUs = it }
            }
            "out_time_ms" -> {
                // Note: ffmpeg historically writes microseconds to `out_time_ms` as well.
                // Only use it if `out_time_us` hasn't already provided a timestamp for this block.
                if (outTimeUs == null) {
                    value.toLongOrNull()?.takeIf { it >= 0L }?.let { outTimeUs = it }
                }
            }
            "out_time" -> {
                if (outTimeUs == null) {
                    parseOutTimeToUs(value)?.let { outTimeUs = it }
                }
            }
            "total_size" -> {
                value.toLongOrNull()?.takeIf { it >= 0L }?.let { totalSizeBytes = it }
            }
            "speed" -> {
                val cleaned = value.removeSuffix("x").removeSuffix("X").trim()
                speed = cleaned.toDoubleOrNull()?.takeIf { it > 0.0 && it.isFinite() }
            }
            "fps" -> {
                fps = value.toDoubleOrNull()?.takeIf { it >= 0.0 && it.isFinite() }
            }
            "progress" -> {
                val isEnd = value.equals("end", ignoreCase = true)
                if (!isEnd && !value.equals("continue", ignoreCase = true)) {
                    return null
                }
                val encodedMs = ((outTimeUs ?: 0L) / 1_000L).coerceAtLeast(0L)
                val duration = totalDurationMs?.takeIf { it > 0L }
                val percent = when {
                    duration == null -> null
                    isEnd -> 100f
                    else -> ((encodedMs.toDouble() / duration.toDouble()) * 100.0)
                        .coerceIn(0.0, 100.0)
                        .toFloat()
                }
                val etaMs = when {
                    duration == null -> null
                    isEnd -> 0L
                    speed != null && speed!! > 0.01 -> {
                        val remainingMs = (duration - encodedMs).coerceAtLeast(0L)
                        (remainingMs / speed!!).toLong()
                    }
                    else -> null
                }
                val snapshot = TranscodeProgress(
                    percent = percent,
                    encodedTimeMs = if (isEnd && duration != null) maxOf(encodedMs, duration) else encodedMs,
                    totalDurationMs = duration,
                    speed = speed,
                    etaMs = etaMs,
                    outputSizeBytes = totalSizeBytes,
                    fps = fps,
                )
                // Reset per-block timestamp so stale values aren't carried across frames.
                outTimeUs = null
                return snapshot
            }
        }
        return null
    }

    companion object {
        /** Parses `HH:MM:SS.ffffff` into microseconds. */
        internal fun parseOutTimeToUs(value: String): Long? {
            if (value.isBlank() || value.equals("N/A", ignoreCase = true)) return null
            val parts = value.split(':')
            if (parts.size != 3) return null
            val hours = parts[0].toLongOrNull() ?: return null
            val minutes = parts[1].toLongOrNull() ?: return null
            val seconds = parts[2].toDoubleOrNull() ?: return null
            if (hours < 0 || minutes < 0 || seconds < 0.0 || !seconds.isFinite()) return null
            val totalSeconds = (hours * 3600L) + (minutes * 60L) + seconds
            return (totalSeconds * 1_000_000.0).toLong()
        }
    }
}

/**
 * `ffmpeg`-backed video transcoder with preflight checks, `-progress pipe:1` streaming,
 * adjacent hidden `.part` atomic rename, optional hardware encoder fallback, and clean
 * cancellation/temp-file cleanup (#198).
 */
class VideoTranscoder internal constructor(
    private val logger: Logger?,
    private val ffmpegBinary: String,
    private val isBinaryAvailable: (String) -> Boolean,
    private val availableEncodersProvider: (String) -> Set<String>,
    private val isDirectoryWritable: (File) -> Boolean,
    private val usableSpaceBytesProvider: (File) -> Long,
    private val processStarter: (List<String>) -> Process,
    private val nowMs: () -> Long,
) {
    @Inject
    constructor(logger: Logger) : this(
        logger = logger,
        ffmpegBinary = DEFAULT_FFMPEG_BINARY,
        isBinaryAvailable = ::defaultCheckBinaryAvailable,
        availableEncodersProvider = ::defaultProbeEncoders,
        isDirectoryWritable = ::defaultIsDirectoryWritable,
        usableSpaceBytesProvider = { dir -> dir.usableSpace },
        processStarter = { cmd -> ProcessBuilder(cmd).start() },
        nowMs = { System.currentTimeMillis() },
    )

    fun preflight(request: TranscodeRequest): PreflightResult {
        val source = request.sourceFile
        if (!source.exists() || !source.isFile || !source.canRead()) {
            return PreflightResult.Failed.SourceMissing(source)
        }

        val parentDir = source.absoluteFile.parentFile
            ?: return PreflightResult.Failed.DirectoryNotWritable(source)
        if (!parentDir.exists() || !parentDir.isDirectory || !isDirectoryWritable(parentDir)) {
            return PreflightResult.Failed.DirectoryNotWritable(parentDir)
        }

        val outputFile = VideoTranscodePaths.resolveOutputFile(
            sourceFile = source,
            policy = request.collisionPolicy,
        )
        if (request.collisionPolicy == CollisionPolicy.FAIL_IF_EXISTS && outputFile.exists()) {
            return PreflightResult.Failed.OutputAlreadyExists(outputFile)
        }

        if (!isBinaryAvailable(ffmpegBinary)) {
            return PreflightResult.Failed.FfmpegMissing(ffmpegBinary)
        }

        val requiredBytes = estimateRequiredSpaceBytes(request)
        val usableBytes = usableSpaceBytesProvider(parentDir)
        if (usableBytes >= 0L && usableBytes < requiredBytes) {
            return PreflightResult.Failed.InsufficientDiskSpace(
                requiredBytes = requiredBytes,
                availableBytes = usableBytes,
            )
        }

        return PreflightResult.Ready(
            outputFile = outputFile,
            tempPartFile = VideoTranscodePaths.tempPartFileFor(outputFile),
            requiredBytes = requiredBytes,
            usableSpaceBytes = usableBytes,
        )
    }

    /** Estimates free space needed on the target filesystem before starting a transcode. */
    fun estimateRequiredSpaceBytes(request: TranscodeRequest): Long {
        val sourceSize = request.sourceFile.length().coerceAtLeast(0L)
        val durationMs = request.sourceDurationMs
        val estimated = if (durationMs != null && durationMs > 0L) {
            val fromPreset = request.preset.estimatedBytesWithMargin(durationMs)
            if (sourceSize > 0L) minOf(fromPreset, sourceSize) else fromPreset
        } else {
            sourceSize
        }
        return maxOf(estimated, MIN_REQUIRED_DISK_SPACE_BYTES)
    }

    fun selectEncodersToTry(preferHardwareEncoder: Boolean): List<VideoEncoder> {
        if (!preferHardwareEncoder) return listOf(VideoEncoder.LIBX264)
        val encoders = availableEncodersProvider(ffmpegBinary)
        return if (VideoEncoder.H264_V4L2M2M.ffmpegCodec in encoders) {
            listOf(VideoEncoder.H264_V4L2M2M, VideoEncoder.LIBX264)
        } else {
            listOf(VideoEncoder.LIBX264)
        }
    }

    /** Builds the `ffmpeg` CLI invocation for [request] writing MP4 output to [tempPartFile]. */
    fun buildFfmpegCommand(
        request: TranscodeRequest,
        tempPartFile: File,
        encoder: VideoEncoder = VideoEncoder.LIBX264,
    ): List<String> {
        val preset = request.preset
        // Keep aspect ratio, never upscale, and guarantee even width & height for yuv420p H.264.
        val scaleFilter = "scale=-2:'trunc(min(ih,${preset.maxHeight})/2)*2'"

        return buildList {
            add(ffmpegBinary)
            add("-y")
            add("-hide_banner")
            add("-loglevel"); add("error")
            add("-nostats")
            add("-progress"); add("pipe:1")
            add("-i"); add(request.sourceFile.absolutePath)
            add("-map"); add("0:v:0")
            add("-map"); add("0:a:0?")
            add("-vf"); add(scaleFilter)
            add("-c:v"); add(encoder.ffmpegCodec)
            if (encoder == VideoEncoder.LIBX264) {
                add("-preset"); add("veryfast")
                add("-profile:v"); add("high")
                add("-level"); add("3.1")
            }
            add("-pix_fmt"); add("yuv420p")
            add("-b:v"); add("${preset.videoBitrateKbps}k")
            add("-maxrate"); add("${preset.maxRateKbps}k")
            add("-bufsize"); add("${preset.bufSizeKbps}k")
            add("-c:a"); add("aac")
            add("-b:a"); add("${preset.audioBitrateKbps}k")
            add("-ac"); add("2")
            add("-movflags"); add("+faststart")
            // Explicit container format because tempPartFile ends in `.part` rather than `.mp4`.
            add("-f"); add("mp4")
            add(tempPartFile.absolutePath)
        }
    }

    /**
     * Runs preflight checks and streams [TranscodeEvent] updates while transcoding to an
     * adjacent hidden `.part` file, atomically renaming to `<basename>.small.mp4` only on clean
     * exit. Cancelling the collecting coroutine terminates `ffmpeg` and deletes `.part`.
     */
    fun transcode(request: TranscodeRequest): Flow<TranscodeEvent> = flow {
        val preflight = preflight(request)
        if (preflight is PreflightResult.Failed) {
            emit(TranscodeEvent.Failed(preflight.message))
            return@flow
        }
        val ready = preflight as PreflightResult.Ready
        val startedAt = nowMs()
        val encodersToTry = selectEncodersToTry(request.preferHardwareEncoder)

        var lastError: TranscodeEvent.Failed? = null
        for ((attemptIndex, encoder) in encodersToTry.withIndex()) {
            val isLastAttempt = attemptIndex == encodersToTry.lastIndex
            val attemptResult = runSingleAttempt(
                request = request,
                ready = ready,
                encoder = encoder,
                onProgress = { progress -> emit(TranscodeEvent.Progress(progress)) },
            )
            when (attemptResult) {
                is AttemptOutcome.Success -> {
                    val elapsedMs = (nowMs() - startedAt).coerceAtLeast(0L)
                    emit(
                        TranscodeEvent.Completed(
                            outputFile = ready.outputFile,
                            outputSizeBytes = ready.outputFile.length(),
                            elapsedMs = elapsedMs,
                        )
                    )
                    return@flow
                }
                is AttemptOutcome.Failure -> {
                    lastError = TranscodeEvent.Failed(attemptResult.message, attemptResult.exitCode)
                    if (!isLastAttempt) {
                        logger?.w(
                            TAG,
                            "Encoder ${encoder.ffmpegCodec} failed (${attemptResult.message}); falling back to ${encodersToTry[attemptIndex + 1].ffmpegCodec}"
                        )
                    }
                }
            }
        }

        emit(lastError ?: TranscodeEvent.Failed("Video transcoding failed"))
    }.flowOn(Dispatchers.IO)

    private sealed interface AttemptOutcome {
        data object Success : AttemptOutcome
        data class Failure(val message: String, val exitCode: Int? = null) : AttemptOutcome
    }

    private suspend fun runSingleAttempt(
        request: TranscodeRequest,
        ready: PreflightResult.Ready,
        encoder: VideoEncoder,
        onProgress: suspend (TranscodeProgress) -> Unit,
    ): AttemptOutcome {
        val tempPartFile = ready.tempPartFile
        deleteQuietly(tempPartFile)

        val command = buildFfmpegCommand(request, tempPartFile, encoder)
        logger?.i(TAG, "Starting transcode (${encoder.ffmpegCodec}): ${request.sourceFile.name} -> ${ready.outputFile.name}")

        val process = try {
            processStarter(command)
        } catch (e: IOException) {
            return AttemptOutcome.Failure("Failed to start ffmpeg: ${e.message}")
        }

        val stderrBuffer = StringBuilder()
        val stderrThread = Thread {
            runCatching {
                process.errorStream.bufferedReader().use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        if (stderrBuffer.length < MAX_STDERR_CHARS) {
                            if (stderrBuffer.isNotEmpty()) stderrBuffer.append('\n')
                            stderrBuffer.append(line)
                        }
                        line = reader.readLine()
                    }
                }
            }
        }.apply {
            isDaemon = true
            name = "ffmpeg-stderr-drain"
            start()
        }

        var succeeded = false
        try {
            val exitCode = coroutineScope {
                // Destroy the subprocess immediately if the coroutine is cancelled while blocked in readLine().
                val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        terminateProcess(process)
                    }
                }

                try {
                    val parser = FfmpegProgressParser(request.sourceDurationMs)
                    process.inputStream.bufferedReader().use { reader ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val line = try {
                                reader.readLine()
                            } catch (e: IOException) {
                                coroutineContext.ensureActive()
                                break
                            } ?: break
                            parser.feedLine(line)?.let { progress ->
                                onProgress(progress)
                            }
                        }
                    }
                    coroutineContext.ensureActive()
                    process.waitFor()
                } finally {
                    cancelWatcher.cancel()
                }
            }

            stderrThread.join(2_000L)

            if (exitCode != 0) {
                val errSummary = stderrBuffer.toString().trim().ifEmpty { "ffmpeg exited with code $exitCode" }
                logger?.w(TAG, "ffmpeg failed (exit $exitCode): $errSummary")
                return AttemptOutcome.Failure(errSummary, exitCode)
            }

            if (!tempPartFile.exists() || tempPartFile.length() <= 0L) {
                return AttemptOutcome.Failure("ffmpeg finished without producing an output file", exitCode)
            }

            movePartFileAtomically(tempPartFile, ready.outputFile)
            succeeded = true
            logger?.i(
                TAG,
                "Transcode complete: ${ready.outputFile.name} (${VideoTranscodeFormatting.formatBytes(ready.outputFile.length())})"
            )
            return AttemptOutcome.Success
        } catch (e: CancellationException) {
            logger?.i(TAG, "Transcode cancelled for ${request.sourceFile.name}; cleaning up ${tempPartFile.name}")
            terminateProcess(process)
            throw e
        } catch (e: Exception) {
            logger?.w(TAG, "Unexpected transcode error: ${e.message}")
            terminateProcess(process)
            return AttemptOutcome.Failure(e.message ?: "Unexpected transcode error")
        } finally {
            if (!succeeded) {
                terminateProcess(process)
                deleteQuietly(tempPartFile)
            }
        }
    }

    companion object {
        const val TAG = "VideoTranscoder"
        const val DEFAULT_FFMPEG_BINARY = "ffmpeg"
        const val MIN_REQUIRED_DISK_SPACE_BYTES = 2L * 1024L * 1024L
        private const val MAX_STDERR_CHARS = 2_048

        internal fun terminateProcess(process: Process, gracefulWaitMs: Long = 1_500L) {
            if (!process.isAlive) return
            runCatching { process.destroy() }
            val exited = runCatching {
                process.waitFor(gracefulWaitMs, TimeUnit.MILLISECONDS)
            }.getOrDefault(false)
            if (!exited && process.isAlive) {
                runCatching { process.destroyForcibly() }
                runCatching { process.waitFor(1_000L, TimeUnit.MILLISECONDS) }
            }
        }

        private fun movePartFileAtomically(tempPartFile: File, outputFile: File) {
            try {
                Files.move(
                    tempPartFile.toPath(),
                    outputFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempPartFile.toPath(),
                    outputFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        }

        private fun deleteQuietly(file: File) {
            runCatching {
                if (file.exists()) {
                    file.delete()
                }
            }
        }

        private fun defaultIsDirectoryWritable(dir: File): Boolean =
            runCatching { dir.canWrite() && Files.isWritable(dir.toPath()) }.getOrDefault(false)

        private fun defaultCheckBinaryAvailable(binary: String): Boolean {
            return try {
                val proc = ProcessBuilder(binary, "-version")
                    .redirectErrorStream(true)
                    .start()
                proc.inputStream.use { it.readBytes() }
                val finished = proc.waitFor(5, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    false
                } else {
                    proc.exitValue() == 0
                }
            } catch (_: Exception) {
                false
            }
        }

        private fun defaultProbeEncoders(binary: String): Set<String> {
            return try {
                val proc = ProcessBuilder(binary, "-hide_banner", "-encoders")
                    .redirectErrorStream(true)
                    .start()
                val text = proc.inputStream.bufferedReader().use { it.readText() }
                if (!proc.waitFor(5, TimeUnit.SECONDS)) {
                    proc.destroyForcibly()
                    return emptySet()
                }
                val result = mutableSetOf<String>()
                text.lineSequence().forEach { line ->
                    val trimmed = line.trim()
                    // Encoder rows start with 6 capability flags (e.g. "V..... libx264 ...")
                    if (trimmed.length > 7 && trimmed[0] == 'V' && trimmed[6] == ' ') {
                        val name = trimmed.substring(7).trim().substringBefore(' ')
                        if (name.isNotEmpty()) result.add(name)
                    }
                }
                result
            } catch (_: Exception) {
                emptySet()
            }
        }
    }
}
