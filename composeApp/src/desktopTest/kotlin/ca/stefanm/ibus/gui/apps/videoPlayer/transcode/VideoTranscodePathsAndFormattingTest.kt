package ca.stefanm.ibus.gui.apps.videoPlayer.transcode

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoTranscodeScreen
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

internal class VideoTranscodePathsAndFormattingTest {

    @Test
    fun `defaultAdjacentOutputFile handles common extensions extensionless names and already-shrunk files`() {
        assertEquals(
            File("/usb/movies/movie.small.mp4"),
            VideoTranscodePaths.defaultAdjacentOutputFile(File("/usb/movies/movie.mp4")),
        )
        assertEquals(
            File("/usb/movies/roadtrip.small.mp4"),
            VideoTranscodePaths.defaultAdjacentOutputFile(File("/usb/movies/roadtrip.mkv")),
        )
        assertEquals(
            File("/usb/movies/rawclip.small.mp4"),
            VideoTranscodePaths.defaultAdjacentOutputFile(File("/usb/movies/rawclip")),
        )
        // Must never return sourceFile itself or snowball into movie.small.small.mp4.
        assertEquals(
            File("/usb/movies/movie.small-2.mp4"),
            VideoTranscodePaths.defaultAdjacentOutputFile(File("/usb/movies/movie.small.mp4")),
        )
    }

    @Test
    fun `isAlreadyShrunkName matches small and numbered small suffixes`() {
        assertTrue(VideoTranscodePaths.isAlreadyShrunkName(File("/usb/movie.small.mp4")))
        assertTrue(VideoTranscodePaths.isAlreadyShrunkName(File("/usb/movie.small-2.mp4")))
        assertTrue(VideoTranscodePaths.isAlreadyShrunkName(File("/usb/MOVIE.SMALL.MP4")))
        assertFalse(VideoTranscodePaths.isAlreadyShrunkName(File("/usb/movie.mp4")))
        assertFalse(VideoTranscodePaths.isAlreadyShrunkName(File("/usb/small_world.mp4")))
    }

    @Test
    fun `resolveOutputFile respects FIND_UNIQUE OVERWRITE and FAIL_IF_EXISTS policies`() {
        val source = File("/usb/movie.mp4")
        val existing = setOf(
            File("/usb/movie.small.mp4"),
            File("/usb/movie.small-2.mp4"),
        )

        assertEquals(
            File("/usb/movie.small-3.mp4"),
            VideoTranscodePaths.resolveOutputFile(source, CollisionPolicy.FIND_UNIQUE) { it in existing },
        )
        assertEquals(
            File("/usb/movie.small.mp4"),
            VideoTranscodePaths.resolveOutputFile(source, CollisionPolicy.OVERWRITE) { it in existing },
        )
        assertEquals(
            File("/usb/movie.small.mp4"),
            VideoTranscodePaths.resolveOutputFile(source, CollisionPolicy.FAIL_IF_EXISTS) { it in existing },
        )
    }

    @Test
    fun `tempPartFileFor creates hidden adjacent part file in same parent directory`() {
        val target = File("/usb/movies/movie.small.mp4")
        val part = VideoTranscodePaths.tempPartFileFor(target)
        assertEquals(target.parentFile, part.parentFile)
        assertEquals(".movie.small.mp4.part", part.name)
    }

    @Test
    fun `formatting helpers render compact human-readable strings`() {
        assertEquals("512 B", VideoTranscodeFormatting.formatBytes(512L))
        assertEquals("10 KB", VideoTranscodeFormatting.formatBytes(10L * 1024L))
        assertEquals("42.5 MB", VideoTranscodeFormatting.formatBytes((42.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", VideoTranscodeFormatting.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))

        assertEquals("800 kbps", VideoTranscodeFormatting.formatBitrate(800_000L))
        assertEquals("8.5 Mbps", VideoTranscodeFormatting.formatBitrate(8_500_000L))

        assertEquals("01:05", VideoTranscodeFormatting.formatDuration(65_000L))
        assertEquals("1:02:03", VideoTranscodeFormatting.formatDuration(3_723_000L))

        val progress = TranscodeProgress(
            percent = 42.4f,
            encodedTimeMs = 75_000L,
            totalDurationMs = 180_000L,
            speed = 2.4,
            etaMs = 44_000L,
            outputSizeBytes = 18L * 1024L * 1024L,
            fps = 60.0,
        )
        assertEquals("Progress: 42% (01:15 / 03:00)", VideoTranscodeFormatting.formatProgressLine(progress))
        assertEquals("2.4x · ETA 00:44 · 18.0 MB", VideoTranscodeFormatting.formatSpeedEtaLine(progress))
        assertEquals(
            "Size: 100.0 MB -> 25.0 MB (-75%)",
            VideoTranscodeFormatting.formatCompletionSizeLine(100L * 1024L * 1024L, 25L * 1024L * 1024L),
        )
    }

    @Test
    fun `VideoTranscodeScreen carries required ScreenDoc AutoDiscover and partition annotations`() {
        val clazz = VideoTranscodeScreen::class.java
        assertNotNull(clazz.getAnnotation(ScreenDoc::class.java))
        assertNotNull(clazz.getAnnotation(ScreenDoc.AllowsGoBack::class.java))
        assertNotNull(clazz.getAnnotation(AppsScreenDocPartition::class.java))
        assertTrue(
            "VideoTranscodeScreen must be registered in AutoDiscoveredNodesRegistry",
            clazz in AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses(),
        )
    }
}
