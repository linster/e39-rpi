@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.actionRouter

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoPlaybackOffer
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoViewActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoTranscodeScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbeOutcome
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbeResult
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscodePreset
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.overviewproject.mime_types.MimeTypeDetector
import java.io.File
import java.nio.file.Files
import javax.inject.Provider

/**
 * Unit & headless Compose render tests for #198 Phase 3 (VideoViewActionHandler auto-offer
 * on existing adjacent `.small.mp4` copies and heavy high-bitrate/resolution videos).
 */
internal class VideoViewAutoOfferTest {

    private fun <R> dummyScreen(clazz: Class<out NavigationNode<R>>) = object : NavigationNode<R> {
        override val thisClass: Class<out NavigationNode<R>> = clazz
        override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
    }

    private fun heavyProbe(file: File): VideoProbeResult = VideoProbeResult(
        file = file,
        fileSizeBytes = 480L * 1024L * 1024L,
        durationMs = 320_000L,
        width = 1920,
        height = 1080,
        videoCodec = "hevc",
        audioCodec = "aac",
        overallBitrateBps = 12_000_000L,
        videoBitrateBps = 11_500_000L,
        fps = 30.0,
    )

    private fun lightProbe(file: File): VideoProbeResult = VideoProbeResult(
        file = file,
        fileSizeBytes = 24L * 1024L * 1024L,
        durationMs = 160_000L,
        width = 854,
        height = 480,
        videoCodec = "h264",
        audioCodec = "aac",
        overallBitrateBps = 1_200_000L,
        videoBitrateBps = 1_050_000L,
        fps = 24.0,
    )

    @Test
    fun existingAdjacentShrunkCopyOfferedWithoutRunningFfprobe() = runBlocking {
        val tmpDir = Files.createTempDirectory("video-auto-offer-existing").toFile()
        try {
            val original = File(tmpDir, "roadtrip.mkv").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
            val shrunk = File(tmpDir, "roadtrip.small.mp4").apply { writeBytes(byteArrayOf(4, 5, 6, 7, 8)) }

            var probeCalls = 0
            val offer = VideoViewActionHandler.evaluatePlaybackOffer(
                file = original,
                allowShrink = false, // even on read-only mounts, existing shrunk copy is offered
                probeVideo = {
                    probeCalls++
                    VideoProbeOutcome.Success(heavyProbe(it))
                },
            )
            assertTrue(offer is VideoPlaybackOffer.OfferExistingShrunkCopy)
            offer as VideoPlaybackOffer.OfferExistingShrunkCopy
            assertEquals(original, offer.original)
            assertEquals(shrunk, offer.shrunkCopy)
            assertEquals(0, probeCalls)

            // Opening the .small.mp4 directly plays immediately without re-prompting
            val directOffer = VideoViewActionHandler.evaluatePlaybackOffer(
                file = shrunk,
                allowShrink = true,
                probeVideo = {
                    probeCalls++
                    VideoProbeOutcome.Success(heavyProbe(it))
                },
            )
            assertEquals(VideoPlaybackOffer.PlayDirectly(shrunk), directOffer)
            assertEquals(0, probeCalls)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun heavyVideoPromptsShrinkWhenWritableAndPlaysDirectlyWhenReadOnlyOrLightweight() = runBlocking {
        val tmpDir = Files.createTempDirectory("video-auto-offer-heavy").toFile()
        try {
            val movie = File(tmpDir, "dashcam_4k.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }

            // Heavy video + writable + allowModify -> OfferShrinkAndPlay (with 360p preset on compact display)
            val heavyCompact = VideoViewActionHandler.evaluatePlaybackOffer(
                file = movie,
                allowShrink = true,
                probeVideo = { VideoProbeOutcome.Success(heavyProbe(it)) },
                preferCompactDisplay = true,
            )
            assertTrue(heavyCompact is VideoPlaybackOffer.OfferShrinkAndPlay)
            heavyCompact as VideoPlaybackOffer.OfferShrinkAndPlay
            assertEquals(VideoTranscodePreset.COMPACT_360P, heavyCompact.advice.suggestedPreset)

            // Heavy video + read-only (allowShrink = false) -> PlayDirectly
            assertEquals(
                VideoPlaybackOffer.PlayDirectly(movie),
                VideoViewActionHandler.evaluatePlaybackOffer(
                    file = movie,
                    allowShrink = false,
                    probeVideo = { VideoProbeOutcome.Success(heavyProbe(it)) },
                ),
            )

            // Lightweight video -> PlayDirectly
            assertEquals(
                VideoPlaybackOffer.PlayDirectly(movie),
                VideoViewActionHandler.evaluatePlaybackOffer(
                    file = movie,
                    allowShrink = true,
                    probeVideo = { VideoProbeOutcome.Success(lightProbe(it)) },
                ),
            )

            // Missing ffprobe -> PlayDirectly (never blocks playback)
            assertEquals(
                VideoPlaybackOffer.PlayDirectly(movie),
                VideoViewActionHandler.evaluatePlaybackOffer(
                    file = movie,
                    allowShrink = true,
                    probeVideo = { VideoProbeOutcome.BinaryMissing("ffprobe", "not installed") },
                ),
            )
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun handlerDispatchesPromptsAndRendersBothSidePanesAtE39AndCardputerResolutions() = runBlocking {
        val dummyRoot = object : NavigationNode<Nothing> {
            override val thisClass = this::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val nav = Navigator(dummyRoot, SilentLogger)
        val traverser = NavigationNodeTraverser(
            Provider { nav },
            Provider { setOf(dummyRoot, dummyScreen(VideoPlayerScreen::class.java), dummyScreen(VideoTranscodeScreen::class.java)) },
            SilentLogger,
        )
        val hub = NotificationHub()
        val menu = createTestModalMenuService(hub)
        val mimeTools = MimeTools(SilentLogger, MimeTypeDetector())

        val tmpDir = Files.createTempDirectory("video-auto-offer-ui").toFile()
        try {
            val heavyFile = File(tmpDir, "dashcam_4k.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
            val handler = VideoViewActionHandler(
                mimeTools = mimeTools,
                navigationNodeTraverser = traverser,
                modalMenuService = menu,
                probeVideo = { VideoProbeOutcome.Success(heavyProbe(it)) },
                preferCompactDisplay = { false },
            )
            val router = ActionRouter(
                notificationHub = hub,
                coroutineScope = CoroutineScope(Dispatchers.Unconfined),
                logger = SilentLogger,
                handlers = setOf(handler),
                modalMenuService = menu,
            )

            // 1. Heavy video in writable folder opens "Large Video" side pane and suspends;
            //    dismissing returns ActionResult.Cancelled
            val subject = ActionSubject.FileManagerFile(
                file = heavyFile,
                allowModify = false,
                explicitMimeTypeHint = "video/mp4",
            )
            val heavyDispatch = async { router.dispatch(subject, ActionVerb.VIEW, postNotification = false) }
            yield()
            assertEquals(dummyRoot.thisClass, nav.mainContentScreen.value.node.thisClass)
            val heavyPaneUi = menu.sidePaneOverlay.value.ui
            assertNotNull(heavyPaneUi)

            // Render "Large Video" side pane screenshots
            val outDir = File("build/ui-screenshots/pr-198")
            renderSidePaneScreenshots(outDir, "01-large-video-prompt", heavyPaneUi!!)
            menu.closeSidePaneOverlay(true)
            assertTrue(heavyDispatch.await() is ActionResult.Cancelled)

            // 2. Remote ActionFile (e.g. MatrixFile) skips local adjacent shrink prompt and plays directly
            val remoteSubject = ActionSubject.MatrixFile(
                accountId = ca.stefanm.ibus.gui.chat.service.MatrixAccountId("home"),
                mxcUri = "mxc://home/vid1",
                displayName = "dashcam_4k.mp4",
                mimeTypeHint = "video/mp4",
                downloadToFile = { Result.success(heavyFile) },
            )
            assertEquals(ActionResult.Handled, router.dispatch(remoteSubject, ActionVerb.VIEW, postNotification = false))
            assertNull(menu.sidePaneOverlay.value.ui)
            assertEquals(VideoPlayerScreen::class.java, nav.mainContentScreen.value.node.thisClass)
            traverser.goBack()

            // 3. Once dashcam_4k.small.mp4 exists, opening dashcam_4k.mp4 opens "Shrunk Copy Found" side pane;
            //    dismissing returns ActionResult.Cancelled
            File(tmpDir, "dashcam_4k.small.mp4").writeBytes(ByteArray(18_432))
            val shrunkDispatch = async { router.dispatch(subject, ActionVerb.VIEW, postNotification = false) }
            yield()
            assertEquals(dummyRoot.thisClass, nav.mainContentScreen.value.node.thisClass)
            val shrunkPaneUi = menu.sidePaneOverlay.value.ui
            assertNotNull(shrunkPaneUi)

            renderSidePaneScreenshots(outDir, "02-shrunk-copy-found-prompt", shrunkPaneUi!!)
            menu.closeSidePaneOverlay(true)
            assertTrue(shrunkDispatch.await() is ActionResult.Cancelled)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    private fun renderSidePaneScreenshots(
        outDir: File,
        prefix: String,
        sidePaneContent: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        lateinit var knob: KnobListenerService
        val id = KnobListenerServiceIdentifier(Provider { knob }, Provider { knob }, Provider { knob })
        knob = KnobListenerService(MutableSharedFlow(), id, SilentLogger)

        val resolutions = listOf(
            "e39-400x234" to (400 to 234),
            "cardputer-320x170" to (320 to 170),
        )
        for ((tag, size) in resolutions) {
            val (w, h) = size
            val outFile = File(outDir, "$prefix-$tag.png")
            val bytes = ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) {
                CompositionLocalProvider(
                    ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                    MenuWindow.MenuWindowKnobListener provides knob,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
                        ) {
                            BmwSingleLineHeader("BROWSE : /MEDIA")
                        }
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(0.55f).fillMaxHeight())
                            Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                                sidePaneContent()
                            }
                        }
                    }
                }
            }.use { scene ->
                scene.render()
                scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                    ?: error("Failed to encode PNG for ${outFile.name}")
            }
            assertTrue(bytes.size > 512)
            outFile.parentFile?.mkdirs()
            outFile.writeBytes(bytes)
        }
    }
}
