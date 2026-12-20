package ca.stefanm.ibus.gui.apps.videoPlayer.transcode

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

internal class VideoProbeTest {

    @Test
    fun `parseFfprobeJson extracts resolution duration codecs bitrates and fps`() {
        val sampleJson = """
            {
              "streams": [
                {
                  "index": 0,
                  "codec_name": "h264",
                  "codec_type": "video",
                  "width": 1920,
                  "height": 1080,
                  "r_frame_rate": "30000/1001",
                  "avg_frame_rate": "30000/1001",
                  "duration": "125.500000",
                  "bit_rate": "8200000",
                  "disposition": { "default": 1, "attached_pic": 0 }
                },
                {
                  "index": 1,
                  "codec_name": "aac",
                  "codec_type": "audio",
                  "bit_rate": "192000"
                }
              ],
              "format": {
                "filename": "/usb/movie.mp4",
                "duration": "125.500000",
                "size": "132000000",
                "bit_rate": "8414342"
              }
            }
        """.trimIndent()

        val outcome = VideoProbe.parseFfprobeJson(sampleJson, File("/usb/movie.mp4"), fallbackFileSizeBytes = 0L)
        assertTrue(outcome is VideoProbeOutcome.Success)
        val result = (outcome as VideoProbeOutcome.Success).result

        assertEquals(132_000_000L, result.fileSizeBytes)
        assertEquals(125_500L, result.durationMs)
        assertEquals(1920, result.width)
        assertEquals(1080, result.height)
        assertEquals("h264", result.videoCodec)
        assertEquals("aac", result.audioCodec)
        assertEquals(8_414_342L, result.overallBitrateBps)
        assertEquals(8_200_000L, result.videoBitrateBps)
        assertEquals(8_414_342L, result.effectiveBitrateBps)
        assertNotNull(result.fps)
        assertEquals(29.97, result.fps!!, 0.01)
    }

    @Test
    fun `parseFfprobeJson skips attached cover art stream in favor of real video stream`() {
        val json = """
            {
              "streams": [
                {
                  "index": 0,
                  "codec_name": "mjpeg",
                  "codec_type": "video",
                  "width": 600,
                  "height": 600,
                  "avg_frame_rate": "0/0",
                  "disposition": { "attached_pic": 1 }
                },
                {
                  "index": 1,
                  "codec_name": "hevc",
                  "codec_type": "video",
                  "width": 3840,
                  "height": 2160,
                  "avg_frame_rate": "24/1",
                  "disposition": { "attached_pic": 0 }
                }
              ],
              "format": {
                "duration": "60.0",
                "size": "60000000",
                "bit_rate": "N/A"
              }
            }
        """.trimIndent()

        val outcome = VideoProbe.parseFfprobeJson(json, File("/usb/4k.mkv"))
        assertTrue(outcome is VideoProbeOutcome.Success)
        val result = (outcome as VideoProbeOutcome.Success).result

        assertEquals("hevc", result.videoCodec)
        assertEquals(3840, result.width)
        assertEquals(2160, result.height)
        assertNull(result.audioCodec)
        assertNull(result.overallBitrateBps)
        // Derived from 60 MB / 60 s = 8_000_000 bps
        assertEquals(8_000_000L, result.effectiveBitrateBps)
        assertEquals(24.0, result.fps!!, 0.001)
    }

    @Test
    fun `parseFfprobeJson rejects invalid json empty output and audio-only files`() {
        val dummy = File("/usb/bad.mp4")
        assertTrue(VideoProbe.parseFfprobeJson("", dummy) is VideoProbeOutcome.ProbeFailed)
        assertTrue(VideoProbe.parseFfprobeJson("{not-json", dummy) is VideoProbeOutcome.ProbeFailed)

        val audioOnlyJson = """
            {
              "streams": [{ "codec_type": "audio", "codec_name": "mp3" }],
              "format": { "duration": "180.0", "size": "4000000" }
            }
        """.trimIndent()
        val outcome = VideoProbe.parseFfprobeJson(audioOnlyJson, dummy)
        assertTrue(outcome is VideoProbeOutcome.ProbeFailed)
    }

    @Test
    fun `parseFrameRate handles fractions integers and zero denominators`() {
        assertEquals(25.0, VideoProbe.parseFrameRate("25/1")!!, 0.001)
        assertEquals(23.976, VideoProbe.parseFrameRate("24000/1001")!!, 0.001)
        assertEquals(30.0, VideoProbe.parseFrameRate("30")!!, 0.001)
        assertNull(VideoProbe.parseFrameRate("0/0"))
        assertNull(VideoProbe.parseFrameRate("N/A"))
        assertNull(VideoProbe.parseFrameRate(null))
    }

    @Test
    fun `probe handles missing file missing ffprobe binary and non-zero exit`() = runBlocking {
        val tempDir = Files.createTempDirectory("video-probe-test").toFile()
        try {
            val missingFile = File(tempDir, "does-not-exist.mp4")
            val existingFile = File(tempDir, "clip.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }

            val missingBinaryProbe = VideoProbe(
                logger = null,
                ffprobeBinary = "nonexistent-ffprobe-binary",
                timeoutSeconds = 5L,
                commandRunner = { _, _ -> throw IOException("Cannot run program") },
            )
            assertTrue(missingBinaryProbe.probe(missingFile) is VideoProbeOutcome.UnreadableFile)
            assertTrue(missingBinaryProbe.probe(existingFile) is VideoProbeOutcome.BinaryMissing)

            val failingProbe = VideoProbe(
                logger = null,
                ffprobeBinary = "ffprobe",
                timeoutSeconds = 5L,
                commandRunner = { _, _ -> CommandResult(exitCode = 1, stdout = "", stderr = "Invalid data found") },
            )
            val failedOutcome = failingProbe.probe(existingFile)
            assertTrue(failedOutcome is VideoProbeOutcome.ProbeFailed)
            assertEquals(1, (failedOutcome as VideoProbeOutcome.ProbeFailed).exitCode)
            assertTrue(failedOutcome.message.contains("Invalid data found"))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
