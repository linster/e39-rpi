package ca.stefanm.ibus.gui.apps.videoPlayer.transcode

import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal class VideoTranscoderTest {

    @Test
    fun `FfmpegProgressParser parses progress blocks computes percent and eta and clamps end`() {
        val parser = FfmpegProgressParser(totalDurationMs = 100_000L)

        val block1 = listOf(
            "frame=250",
            "fps=50.00",
            "bitrate=1480.0kbits/s",
            "total_size=4500000",
            "out_time_us=25000000",
            "out_time_ms=25000000",
            "out_time=00:00:25.000000",
            "speed=2.5x",
            "progress=continue",
        )
        val emitted1 = block1.mapNotNull { parser.feedLine(it) }
        assertEquals(1, emitted1.size)
        val p1 = emitted1.single()
        assertEquals(25.0f, p1.percent!!, 0.05f)
        assertEquals(25_000L, p1.encodedTimeMs)
        assertEquals(100_000L, p1.totalDurationMs)
        assertEquals(2.5, p1.speed!!, 0.001)
        // Remaining 75_000 ms / 2.5x = 30_000 ms
        assertEquals(30_000L, p1.etaMs)
        assertEquals(4_500_000L, p1.outputSizeBytes)
        assertEquals(50.0, p1.fps!!, 0.001)

        // Fallback to out_time HH:MM:SS.ffffff when out_time_us/ms are N/A
        val block2 = listOf(
            "total_size=N/A",
            "out_time_us=N/A",
            "out_time_ms=N/A",
            "out_time=00:01:39.500000",
            "speed=N/A",
            "progress=end",
        )
        val emitted2 = block2.mapNotNull { parser.feedLine(it) }
        assertEquals(1, emitted2.size)
        val p2 = emitted2.single()
        assertEquals(100.0f, p2.percent!!, 0.001f)
        assertEquals(0L, p2.etaMs)
        assertEquals(100_000L, p2.encodedTimeMs)
    }

    @Test
    fun `FfmpegProgressParser handles unknown total duration gracefully`() {
        val parser = FfmpegProgressParser(totalDurationMs = null)
        parser.feedLine("out_time_us=12000000")
        parser.feedLine("total_size=1024000")
        parser.feedLine("speed=1.5x")
        val p = parser.feedLine("progress=continue")
        assertNotNull(p)
        assertNull(p!!.percent)
        assertNull(p.etaMs)
        assertEquals(12_000L, p.encodedTimeMs)
        assertEquals(1_024_000L, p.outputSizeBytes)
    }

    @Test
    fun `preflight checks missing source read-only dir existing file missing ffmpeg and disk space`() {
        val tempDir = Files.createTempDirectory("transcode-preflight-test").toFile()
        try {
            val source = File(tempDir, "movie.mp4").apply { writeBytes(ByteArray(4096)) }

            fun makeTranscoder(
                binaryAvailable: Boolean = true,
                writable: Boolean = true,
                usableSpaceBytes: Long = 500L * 1024L * 1024L,
            ) = VideoTranscoder(
                logger = null,
                ffmpegBinary = "ffmpeg",
                isBinaryAvailable = { binaryAvailable },
                availableEncodersProvider = { setOf("libx264") },
                isDirectoryWritable = { writable },
                usableSpaceBytesProvider = { usableSpaceBytes },
                processStarter = { error("not expected during preflight") },
                nowMs = { 0L },
            )

            // Missing source
            assertTrue(
                makeTranscoder().preflight(TranscodeRequest(File(tempDir, "missing.mp4")))
                    is PreflightResult.Failed.SourceMissing
            )

            // Read-only parent directory
            assertTrue(
                makeTranscoder(writable = false).preflight(TranscodeRequest(source))
                    is PreflightResult.Failed.DirectoryNotWritable
            )

            // Existing target under FAIL_IF_EXISTS
            val existingSmall = File(tempDir, "movie.small.mp4").apply { writeBytes(ByteArray(16)) }
            assertTrue(
                makeTranscoder().preflight(
                    TranscodeRequest(source, collisionPolicy = CollisionPolicy.FAIL_IF_EXISTS)
                ) is PreflightResult.Failed.OutputAlreadyExists
            )
            existingSmall.delete()

            // Missing ffmpeg binary
            assertTrue(
                makeTranscoder(binaryAvailable = false).preflight(TranscodeRequest(source))
                    is PreflightResult.Failed.FfmpegMissing
            )

            // Insufficient disk space
            assertTrue(
                makeTranscoder(usableSpaceBytes = 1024L).preflight(TranscodeRequest(source))
                    is PreflightResult.Failed.InsufficientDiskSpace
            )

            // Happy path
            val ready = makeTranscoder().preflight(TranscodeRequest(source))
            assertTrue(ready is PreflightResult.Ready)
            ready as PreflightResult.Ready
            assertEquals(File(tempDir, "movie.small.mp4"), ready.outputFile)
            assertEquals(File(tempDir, ".movie.small.mp4.part"), ready.tempPartFile)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `buildFfmpegCommand generates faststart mp4 command with progress pipe and preset bitrates`() {
        val transcoder = VideoTranscoder(
            logger = null,
            ffmpegBinary = "/usr/bin/ffmpeg",
            isBinaryAvailable = { true },
            availableEncodersProvider = { setOf("libx264", "h264_v4l2m2m") },
            isDirectoryWritable = { true },
            usableSpaceBytesProvider = { Long.MAX_VALUE },
            processStarter = { error("not called") },
            nowMs = { 0L },
        )

        val source = File("/usb/movie.mkv")
        val part = File("/usb/.movie.small.mp4.part")

        val cmd480 = transcoder.buildFfmpegCommand(
            TranscodeRequest(source, preset = VideoTranscodePreset.STANDARD_480P),
            part,
            VideoEncoder.LIBX264,
        )
        assertEquals("/usr/bin/ffmpeg", cmd480.first())
        assertTrue(cmd480.contains("-nostats"))
        assertTrue(cmd480.contains("pipe:1"))
        assertTrue(cmd480.contains("libx264"))
        assertTrue(cmd480.contains("veryfast"))
        assertTrue(cmd480.contains("1500k"))
        assertTrue(cmd480.contains("+faststart"))
        assertTrue(cmd480.contains("-f"))
        assertTrue(cmd480.contains("mp4"))
        assertEquals(part.absolutePath, cmd480.last())

        val cmd360Hw = transcoder.buildFfmpegCommand(
            TranscodeRequest(source, preset = VideoTranscodePreset.COMPACT_360P),
            part,
            VideoEncoder.H264_V4L2M2M,
        )
        assertTrue(cmd360Hw.contains("h264_v4l2m2m"))
        assertFalse(cmd360Hw.contains("veryfast"))
        assertTrue(cmd360Hw.contains("800k"))
        assertTrue(cmd360Hw.any { it.contains("360") })
    }

    @Test
    fun `cancelling transcode terminates subprocess and deletes partial temp file`() = runBlocking {
        val tempDir = Files.createTempDirectory("transcode-cancel-test").toFile()
        try {
            val source = File(tempDir, "movie.mp4").apply { writeBytes(ByteArray(4096)) }
            val expectedOutput = File(tempDir, "movie.small.mp4")
            val expectedPart = File(tempDir, ".movie.small.mp4.part")
            var spawnedProcess: Process? = null

            // Launch a tiny POSIX shell subprocess that creates the `.part` file, emits one
            // progress block, and sleeps until terminated.
            val transcoder = VideoTranscoder(
                logger = null,
                ffmpegBinary = "ffmpeg",
                isBinaryAvailable = { true },
                availableEncodersProvider = { setOf("libx264") },
                isDirectoryWritable = { true },
                usableSpaceBytesProvider = { 100L * 1024L * 1024L },
                processStarter = { cmd ->
                    val partPath = cmd.last()
                    val proc = ProcessBuilder(
                        "sh", "-c",
                        "printf 'partial-bytes' > \"$partPath\"; " +
                            "printf 'out_time_us=5000000\\ntotal_size=13\\nspeed=1.0x\\nprogress=continue\\n'; " +
                            "sleep 30"
                    ).start()
                    spawnedProcess = proc
                    proc
                },
                nowMs = { 1000L },
            )

            val receivedProgress = mutableListOf<TranscodeProgress>()
            val job = launch {
                transcoder.transcode(TranscodeRequest(source, sourceDurationMs = 20_000L)).collect { event ->
                    if (event is TranscodeEvent.Progress) {
                        receivedProgress.add(event.progress)
                        assertTrue("temp .part file should exist while running", expectedPart.exists())
                        cancel("User pressed Cancel")
                    }
                }
            }
            job.join()

            assertEquals(1, receivedProgress.size)
            assertEquals(25.0f, receivedProgress.single().percent!!, 0.1f)
            assertNotNull(spawnedProcess)
            assertFalse("subprocess must be terminated on cancel", spawnedProcess!!.isAlive)
            assertFalse("temp .part file must be deleted on cancel", expectedPart.exists())
            assertFalse("final output file must not be created on cancel", expectedOutput.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `hardware encoder failure falls back cleanly to software libx264`() = runBlocking {
        val tempDir = Files.createTempDirectory("transcode-fallback-test").toFile()
        try {
            val source = File(tempDir, "movie.mp4").apply { writeBytes(ByteArray(4096)) }
            val attempts = AtomicInteger(0)

            val transcoder = VideoTranscoder(
                logger = null,
                ffmpegBinary = "ffmpeg",
                isBinaryAvailable = { true },
                availableEncodersProvider = { setOf("h264_v4l2m2m", "libx264") },
                isDirectoryWritable = { true },
                usableSpaceBytesProvider = { 100L * 1024L * 1024L },
                processStarter = { cmd ->
                    val partPath = cmd.last()
                    val attempt = attempts.incrementAndGet()
                    if (attempt == 1) {
                        assertTrue(cmd.contains("h264_v4l2m2m"))
                        ProcessBuilder("sh", "-c", "printf 'v4l2 device busy' >&2; exit 1").start()
                    } else {
                        assertTrue(cmd.contains("libx264"))
                        ProcessBuilder(
                            "sh", "-c",
                            "printf 'encoded-mp4-data' > \"$partPath\"; " +
                                "printf 'out_time_us=1000000\\ntotal_size=16\\nspeed=4.0x\\nprogress=end\\n'"
                        ).start()
                    }
                },
                nowMs = { 5000L },
            )

            val events = transcoder.transcode(
                TranscodeRequest(
                    sourceFile = source,
                    sourceDurationMs = 1_000L,
                    preferHardwareEncoder = true,
                )
            ).toList()

            assertEquals(2, attempts.get())
            val completed = events.filterIsInstance<TranscodeEvent.Completed>().single()
            assertEquals(File(tempDir, "movie.small.mp4"), completed.outputFile)
            assertTrue(completed.outputFile.exists())
            assertFalse(File(tempDir, ".movie.small.mp4.part").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `non-zero ffmpeg exit cleans up partial temp file and emits Failed`() = runBlocking {
        val tempDir = Files.createTempDirectory("transcode-fail-test").toFile()
        try {
            val source = File(tempDir, "movie.mp4").apply { writeBytes(ByteArray(4096)) }
            val expectedPart = File(tempDir, ".movie.small.mp4.part")
            val expectedOutput = File(tempDir, "movie.small.mp4")

            val transcoder = VideoTranscoder(
                logger = null,
                ffmpegBinary = "ffmpeg",
                isBinaryAvailable = { true },
                availableEncodersProvider = { setOf("libx264") },
                isDirectoryWritable = { true },
                usableSpaceBytesProvider = { 100L * 1024L * 1024L },
                processStarter = { cmd ->
                    val partPath = cmd.last()
                    ProcessBuilder(
                        "sh", "-c",
                        "printf 'corrupt' > \"$partPath\"; printf 'Invalid stream' >&2; exit 2"
                    ).start()
                },
                nowMs = { 1000L },
            )

            val events = transcoder.transcode(TranscodeRequest(source)).toList()
            val failed = events.filterIsInstance<TranscodeEvent.Failed>().single()
            assertEquals(2, failed.exitCode)
            assertTrue(failed.message.contains("Invalid stream"))
            assertFalse(expectedPart.exists())
            assertFalse(expectedOutput.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `real ffmpeg and ffprobe end-to-end transcode when binaries are installed`() = runBlocking {
        if (!isToolAvailable("ffmpeg") || !isToolAvailable("ffprobe")) {
            return@runBlocking
        }

        val tempDir = Files.createTempDirectory("transcode-e2e-test").toFile()
        try {
            val source = File(tempDir, "sample.mp4")
            // Generate a 1-second 1280x720 synthetic H.264 + AAC video.
            val gen = ProcessBuilder(
                "ffmpeg", "-y", "-loglevel", "error",
                "-f", "lavfi", "-i", "testsrc=duration=1:size=1280x720:rate=25",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=1",
                "-c:v", "libx264", "-preset", "ultrafast",
                "-c:a", "aac",
                source.absolutePath,
            ).start()
            assertTrue(gen.waitFor(20, TimeUnit.SECONDS))
            assertEquals(0, gen.exitValue())

            val probe = VideoProbe(
                logger = null,
                ffprobeBinary = "ffprobe",
                timeoutSeconds = 15L,
                commandRunner = { cmd, timeoutSec ->
                    val p = ProcessBuilder(cmd).start()
                    val stdout = p.inputStream.bufferedReader().readText()
                    val stderr = p.errorStream.bufferedReader().readText()
                    p.waitFor(timeoutSec, TimeUnit.SECONDS)
                    CommandResult(p.exitValue(), stdout, stderr)
                },
            )
            val sourceOutcome = probe.probe(source)
            assertTrue(sourceOutcome is VideoProbeOutcome.Success)
            val sourceProbe = (sourceOutcome as VideoProbeOutcome.Success).result
            assertEquals(1280, sourceProbe.width)
            assertEquals(720, sourceProbe.height)

            val transcoder = VideoTranscoder(
                logger = null,
                ffmpegBinary = "ffmpeg",
                isBinaryAvailable = { true },
                availableEncodersProvider = { setOf("libx264") },
                isDirectoryWritable = { it.canWrite() },
                usableSpaceBytesProvider = { it.usableSpace },
                processStarter = { cmd -> ProcessBuilder(cmd).start() },
                nowMs = { System.currentTimeMillis() },
            )

            val events = transcoder.transcode(
                TranscodeRequest(
                    sourceFile = source,
                    preset = VideoTranscodePreset.COMPACT_360P,
                    sourceDurationMs = sourceProbe.durationMs,
                )
            ).toList()

            assertTrue(events.any { it is TranscodeEvent.Progress })
            val completed = events.filterIsInstance<TranscodeEvent.Completed>().single()
            assertEquals(File(tempDir, "sample.small.mp4"), completed.outputFile)
            assertTrue(completed.outputFile.exists())
            assertTrue(completed.outputSizeBytes > 0L)
            assertFalse(File(tempDir, ".sample.small.mp4.part").exists())

            val outputOutcome = probe.probe(completed.outputFile)
            assertTrue(outputOutcome is VideoProbeOutcome.Success)
            val outputProbe = (outputOutcome as VideoProbeOutcome.Success).result
            assertEquals(360, outputProbe.height)
            assertEquals("h264", outputProbe.videoCodec)
            assertEquals("aac", outputProbe.audioCodec)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun isToolAvailable(binary: String): Boolean = try {
        val p = ProcessBuilder(binary, "-version").redirectErrorStream(true).start()
        p.inputStream.use { it.readBytes() }
        p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0
    } catch (_: Exception) {
        false
    }
}
