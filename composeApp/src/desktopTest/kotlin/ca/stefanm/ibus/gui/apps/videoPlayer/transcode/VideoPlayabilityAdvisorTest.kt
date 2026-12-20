package ca.stefanm.ibus.gui.apps.videoPlayer.transcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

internal class VideoPlayabilityAdvisorTest {

    private fun probeResult(
        width: Int? = 854,
        height: Int? = 480,
        videoCodec: String? = "h264",
        overallBitrateBps: Long? = 1_500_000L,
        fileSizeBytes: Long = 120L * 1024L * 1024L,
        durationMs: Long? = 600_000L,
    ) = VideoProbeResult(
        file = File("/usb/movie.mp4"),
        fileSizeBytes = fileSizeBytes,
        durationMs = durationMs,
        width = width,
        height = height,
        videoCodec = videoCodec,
        audioCodec = "aac",
        overallBitrateBps = overallBitrateBps,
        videoBitrateBps = overallBitrateBps,
        fps = 24.0,
    )

    @Test
    fun `lightweight 480p h264 clip is playable as-is`() {
        val advice = VideoPlayabilityAdvisor.advise(probeResult())
        assertEquals(PlayabilityVerdict.OK, advice.verdict)
        assertTrue(advice.reasons.isEmpty())
        assertEquals(VideoTranscodePreset.STANDARD_480P, advice.suggestedPreset)
    }

    @Test
    fun `high bitrate triggers shrink recommendation`() {
        val advice = VideoPlayabilityAdvisor.advise(
            probeResult(width = 1280, height = 720, overallBitrateBps = 9_500_000L)
        )
        assertEquals(PlayabilityVerdict.RECOMMEND_SHRINK, advice.verdict)
        assertTrue(advice.reasons.any { it.contains("High bitrate") })
        assertEquals(VideoTranscodePreset.STANDARD_480P, advice.suggestedPreset)
    }

    @Test
    fun `1080p resolution triggers shrink recommendation even at modest bitrate`() {
        val advice = VideoPlayabilityAdvisor.advise(
            probeResult(width = 1920, height = 1080, overallBitrateBps = 2_800_000L)
        )
        assertEquals(PlayabilityVerdict.RECOMMEND_SHRINK, advice.verdict)
        assertTrue(advice.reasons.any { it.contains("High resolution") && it.contains("1920x1080") })
    }

    @Test
    fun `heavy codec above 480p recommends shrink but small 360p hevc is ok`() {
        val heavy720p = VideoPlayabilityAdvisor.advise(
            probeResult(width = 1280, height = 720, videoCodec = "hevc", overallBitrateBps = 2_000_000L)
        )
        assertEquals(PlayabilityVerdict.RECOMMEND_SHRINK, heavy720p.verdict)
        assertTrue(heavy720p.reasons.any { it.contains("Heavy codec") })

        val tiny360p = VideoPlayabilityAdvisor.advise(
            probeResult(width = 640, height = 360, videoCodec = "hevc", overallBitrateBps = 700_000L)
        )
        assertEquals(PlayabilityVerdict.OK, tiny360p.verdict)
    }

    @Test
    fun `very large file triggers shrink recommendation`() {
        val advice = VideoPlayabilityAdvisor.advise(
            probeResult(fileSizeBytes = 2_500L * 1024L * 1024L, overallBitrateBps = 2_000_000L)
        )
        assertEquals(PlayabilityVerdict.RECOMMEND_SHRINK, advice.verdict)
        assertTrue(advice.reasons.any { it.contains("Large file") })
    }

    @Test
    fun `compact display and already-480p heavy files suggest 360p preset`() {
        val onCardputer = VideoPlayabilityAdvisor.advise(
            probeResult(width = 1920, height = 1080, overallBitrateBps = 8_000_000L),
            preferCompactDisplay = true,
        )
        assertEquals(VideoTranscodePreset.COMPACT_360P, onCardputer.suggestedPreset)

        val heavy480p = VideoPlayabilityAdvisor.advise(
            probeResult(width = 720, height = 480, overallBitrateBps = 6_000_000L),
            preferCompactDisplay = false,
        )
        assertEquals(PlayabilityVerdict.RECOMMEND_SHRINK, heavy480p.verdict)
        assertEquals(VideoTranscodePreset.COMPACT_360P, heavy480p.suggestedPreset)
    }
}
