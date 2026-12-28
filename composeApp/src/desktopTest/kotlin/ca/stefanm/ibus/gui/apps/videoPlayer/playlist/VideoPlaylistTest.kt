@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.videoPlayer.playlist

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
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoAddToPlaylistActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoPlaylistViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenFileSelectionResultHelper
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerAppHomeScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlaylistEditorScreen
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.overviewproject.mime_types.MimeTypeDetector
import java.io.File
import java.nio.file.Files
import javax.inject.Provider
import kotlin.random.Random

internal class VideoPlaylistTest {

    private fun newMimeTools(): MimeTools = MimeTools(SilentLogger, MimeTypeDetector())

    private fun <R> dummyScreen(clazz: Class<out NavigationNode<R>>) = object : NavigationNode<R> {
        override val thisClass: Class<out NavigationNode<R>> = clazz
        override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
    }

    @Test
    fun m3uCodecParsesRelativeAndAbsoluteEntriesWithExtinfAndRoundTrips() {
        val dir = Files.createTempDirectory("video-playlist-m3u").toFile()
        try {
            val subDir = File(dir, "season1").apply { mkdirs() }
            val ep1 = File(subDir, "ep1.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val ep2 = File(dir, "ep2.mkv").apply { writeBytes(byteArrayOf(4, 5, 6)) }
            val outsideDir = Files.createTempDirectory("video-playlist-outside").toFile()
            val ep3 = File(outsideDir, "ep3.mp4").apply { writeBytes(byteArrayOf(7, 8, 9)) }

            try {
                val m3uFile = File(dir, "Roadtrip.m3u8")
                m3uFile.writeText(
                    "\uFEFF#EXTM3U\r\n" +
                        "# comment line\r\n" +
                        "#EXTINF:123,Episode One\r\n" +
                        "season1\\ep1.mp4\r\n" +
                        "\r\n" +
                        "https://example.com/ignored-stream.m3u8\r\n" +
                        "ep2.mkv\r\n" +
                        "#EXTINF:-1,Outside Clip\r\n" +
                        ep3.toURI().toString() + "\r\n" +
                        "missing.mp4\r\n",
                )

                val parsedAll = M3uPlaylistCodec.parseFile(m3uFile, skipMissingFiles = false)
                assertEquals("Roadtrip", parsedAll.name)
                assertEquals(4, parsedAll.items.size)
                assertEquals(ep1.canonicalFile, parsedAll.items[0].canonicalFile)
                assertEquals(ep2.canonicalFile, parsedAll.items[1].canonicalFile)
                assertEquals(ep3.canonicalFile, parsedAll.items[2].canonicalFile)
                assertEquals("Episode One", parsedAll.titleFor(0))
                assertEquals("ep2.mkv", parsedAll.titleFor(1))
                assertEquals("Outside Clip", parsedAll.titleFor(2))

                val parsedExisting = M3uPlaylistCodec.parseFile(m3uFile, skipMissingFiles = true)
                assertEquals(3, parsedExisting.items.size)

                // Round-trip format: entries under baseDirectory serialize as relative paths.
                val formatted = M3uPlaylistCodec.format(parsedExisting, baseDirectory = dir)
                assertTrue(formatted.contains("#EXTM3U"))
                assertTrue(formatted.contains("#EXTINF:-1,Episode One"))
                assertTrue(formatted.contains("season1/ep1.mp4"))
                assertTrue(formatted.contains("ep2.mkv"))
                assertTrue(formatted.contains(ep3.toPath().toAbsolutePath().normalize().toString()))

                val outFile = File(dir, "Rewritten.m3u")
                M3uPlaylistCodec.writeFile(outFile, parsedExisting)
                val reparsed = M3uPlaylistCodec.parseFile(outFile)
                assertEquals(parsedExisting.items, reparsed.items)
                assertEquals("Episode One", reparsed.titleFor(0))
                assertEquals("Outside Clip", reparsed.titleFor(2))
            } finally {
                outsideDir.deleteRecursively()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun playlistNavigatorHandlesRepeatModesShufflePrevThresholdAndShrunkPreference() {
        val linear = VideoPlaylistNavigator.buildPlayOrder(size = 3, currentIndex = 0, shuffle = false)
        assertEquals(listOf(0, 1, 2), linear)

        // Natural playback end with RepeatMode.OFF
        assertEquals(1, VideoPlaylistNavigator.nextIndex(0, 3, RepeatMode.OFF, linear, manualSkip = false))
        assertNull(VideoPlaylistNavigator.nextIndex(2, 3, RepeatMode.OFF, linear, manualSkip = false))

        // RepeatMode.ALL wraps around
        assertEquals(0, VideoPlaylistNavigator.nextIndex(2, 3, RepeatMode.ALL, linear, manualSkip = false))

        // RepeatMode.ONE repeats on natural end, but advances on manual skip
        assertEquals(1, VideoPlaylistNavigator.nextIndex(1, 3, RepeatMode.ONE, linear, manualSkip = false))
        assertEquals(2, VideoPlaylistNavigator.nextIndex(1, 3, RepeatMode.ONE, linear, manualSkip = true))

        // Previous track restarts if > 3s into clip, else goes to previous (wrapping on RepeatMode.ALL)
        assertEquals(
            VideoPlaylistNavigator.PrevAction.RestartCurrent,
            VideoPlaylistNavigator.prevAction(1, 3, RepeatMode.OFF, linear, currentTimeMs = 4500.0),
        )
        assertEquals(
            VideoPlaylistNavigator.PrevAction.GoToIndex(0),
            VideoPlaylistNavigator.prevAction(1, 3, RepeatMode.OFF, linear, currentTimeMs = 1500.0),
        )
        assertEquals(
            VideoPlaylistNavigator.PrevAction.RestartCurrent,
            VideoPlaylistNavigator.prevAction(0, 3, RepeatMode.OFF, linear, currentTimeMs = 500.0),
        )
        assertEquals(
            VideoPlaylistNavigator.PrevAction.GoToIndex(2),
            VideoPlaylistNavigator.prevAction(0, 3, RepeatMode.ALL, linear, currentTimeMs = 500.0),
        )

        // Shuffle keeps currentIndex first and visits every track
        val shuffled = VideoPlaylistNavigator.buildPlayOrder(
            size = 5,
            currentIndex = 2,
            shuffle = true,
            random = Random(42),
        )
        assertEquals(2, shuffled.first())
        assertEquals(setOf(0, 1, 2, 3, 4), shuffled.toSet())

        // resolvePlayableFile auto-prefers adjacent non-empty .small.mp4 when enabled
        val dir = Files.createTempDirectory("video-playlist-shrunk").toFile()
        try {
            val orig = File(dir, "movie.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val shrunk = File(dir, "movie.small.mp4").apply { writeBytes(byteArrayOf(1, 2)) }
            assertEquals(shrunk, VideoPlaylistNavigator.resolvePlayableFile(orig, preferShrunkCopy = true))
            assertEquals(orig, VideoPlaylistNavigator.resolvePlayableFile(orig, preferShrunkCopy = false))
        } finally {
            dir.deleteRecursively()
        }

        // Header & duration parsing
        val playlist = VideoPlaylist(
            name = "Mix",
            items = listOf(File("/tmp/a.mp4"), File("/tmp/b.mp4")),
        )
        assertEquals("[2/2] b.mp4", VideoPlaylistNavigator.formatHeader(playlist, 1, shuffle = false))
        assertEquals("[2/2] [🔀] b.mp4", VideoPlaylistNavigator.formatHeader(playlist, 1, shuffle = true))
        assertEquals(83_000L, VideoPlaylistNavigator.parseDurationTextMs("01:23"))
        assertEquals(3_723_000L, VideoPlaylistNavigator.parseDurationTextMs("1:02:03"))
        assertNull(VideoPlaylistNavigator.parseDurationTextMs("00:00"))
    }

    @Test
    fun repositoryCrudAndFolderPlaylistDeduplicatesShrunkCopies() {
        val root = Files.createTempDirectory("video-playlist-repo").toFile()
        try {
            val playlistsDir = File(root, "playlists")
            val repo = VideoPlaylistRepository(playlistsDir, SilentLogger)

            val mediaDir = File(root, "media").apply { mkdirs() }
            // Write minimal valid MP4-like headers or rely on extension via MimeTools
            val mp4Header = byteArrayOf(0, 0, 0, 20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0, 0, 2, 0, 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte())
            val a = File(mediaDir, "a_clip.mp4").apply { writeBytes(mp4Header); setLastModified(1_000L) }
            val aShrunk = File(mediaDir, "a_clip.small.mp4").apply { writeBytes(mp4Header); setLastModified(1_500L) }
            val b = File(mediaDir, "b_clip.mp4").apply { writeBytes(mp4Header); setLastModified(2_000L) }
            val standaloneShrunk = File(mediaDir, "c_only.small.mp4").apply { writeBytes(mp4Header); setLastModified(3_000L) }
            File(mediaDir, "notes.txt").writeText("not a video")

            // Folder playlist: excludes notes.txt and deduplicates a_clip.small.mp4, keeps standalone c_only.small.mp4
            val folderPlaylist = repo.buildFolderPlaylist(mediaDir, newMimeTools(), VideoFolderSortMode.NAME_ASC)
            assertEquals(listOf(a, b, standaloneShrunk), folderPlaylist.items)
            assertFalse(aShrunk in folderPlaylist.items)

            val newestFirst = repo.buildFolderPlaylist(mediaDir, newMimeTools(), VideoFolderSortMode.MODIFIED_DESC)
            assertEquals(listOf(standaloneShrunk, b, a), newestFirst.items)

            // CRUD
            val created1 = repo.createPlaylist("My / Trip!", listOf(a))
            val created2 = repo.createPlaylist("My / Trip!")
            assertTrue(created1.isFile)
            assertTrue(created2.isFile)
            assertEquals(listOf(created1, created2).sortedBy { it.name.lowercase() }, repo.listPlaylists())

            val appended = repo.appendToPlaylist(created1, b)
            assertEquals(listOf(a.canonicalFile, b.canonicalFile), appended.items.map { it.canonicalFile })

            val renamed = repo.renamePlaylist(created2, "Dashcam")
            assertNotNull(renamed)
            assertEquals("Dashcam.m3u", renamed!!.name)
            assertTrue(repo.deletePlaylist(renamed))
            assertEquals(1, repo.listPlaylists().size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun resumeStorePersistsAppliesAndClearsResumeState() {
        val dir = Files.createTempDirectory("video-playlist-resume").toFile()
        try {
            val storeFile = File(dir, "playlist-resume.json")
            val store = VideoPlaylistResumeStore(storeFile, SilentLogger, maxEntries = 2)

            store.save("key1", trackIndex = 1, positionMs = 45_000L, sliderPos = 320f, nowEpochMs = 100L)
            store.save("key2", trackIndex = 0, positionMs = 10_000L, sliderPos = 100f, nowEpochMs = 200L)
            store.save("key3", trackIndex = 2, positionMs = 90_000L, sliderPos = 750f, nowEpochMs = 300L)

            // Evicted oldest entry ("key1") because maxEntries = 2
            assertNull(store.load("key1"))

            // Reload from disk in a fresh store instance
            val reloaded = VideoPlaylistResumeStore(storeFile, SilentLogger, maxEntries = 2)
            val state3 = reloaded.load("key3")
            assertNotNull(state3)
            assertEquals(2, state3!!.trackIndex)
            assertEquals(90_000L, state3.positionMs)
            assertEquals(750f, state3.sliderPos, 0.01f)

            val playlist = VideoPlaylist(
                name = "Test",
                items = listOf(File("/tmp/1.mp4"), File("/tmp/2.mp4"), File("/tmp/3.mp4")),
                sourceKey = "key3",
            )
            val (resumed, sliderPos) = reloaded.applyResume(playlist)
            assertEquals(2, resumed.startIndex)
            assertEquals(750f, sliderPos, 0.01f)

            reloaded.clear("key3")
            assertNull(reloaded.load("key3"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mimeToolsAndActionHandlersRecognizeAndLaunchM3uPlaylists() = runBlocking {
        val dir = Files.createTempDirectory("video-playlist-handlers").toFile()
        try {
            val mimeTools = newMimeTools()
            val mp4Header = byteArrayOf(0, 0, 0, 20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0, 0, 2, 0, 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte())
            val vid1 = File(dir, "clip1.mp4").apply { writeBytes(mp4Header) }
            val vid2 = File(dir, "clip2.mp4").apply { writeBytes(mp4Header) }
            val m3u = File(dir, "drive.m3u").apply {
                writeText("#EXTM3U\nclip1.mp4\nclip2.mp4\n")
            }

            assertEquals(FileType.Playlist, mimeTools.getFileTypeForFile(m3u))
            assertEquals(
                FileType.Playlist,
                ActionFileTypes.resolve(ActionSubject.FileManagerFile(m3u, allowModify = true), mimeTools),
            )
            assertEquals(FileType.Playlist, ActionFileTypes.fromHintOrName("audio/x-mpegurl", "remote.bin"))

            val dummyRoot = object : NavigationNode<Nothing> {
                override val thisClass = this::class.java
                override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
            }
            val playerScreen = dummyScreen(VideoPlayerScreen::class.java)
            val navigator = Navigator(dummyRoot, SilentLogger)
            val traverser = NavigationNodeTraverser(
                Provider { navigator },
                Provider { setOf(dummyRoot, playerScreen) },
                SilentLogger,
            )
            val resumeStore = VideoPlaylistResumeStore(File(dir, "resume.json"), SilentLogger)
            resumeStore.save(m3u.canonicalPath, trackIndex = 1, positionMs = 15_000L, sliderPos = 250f)

            val viewHandler = VideoPlaylistViewActionHandler(mimeTools, traverser, resumeStore)
            val m3uSubject = ActionSubject.FileManagerFile(m3u, allowModify = false)
            assertTrue(viewHandler.canHandle(m3uSubject))
            assertFalse(viewHandler.canHandle(ActionSubject.FileManagerFile(vid1, allowModify = false)))
            assertEquals("Open Playlist...", viewHandler.label(m3uSubject))

            val viewResult = viewHandler.handle(m3uSubject)
            assertEquals(ActionResult.Handled, viewResult)
            val navState = navigator.mainContentScreen.value
            assertEquals(VideoPlayerScreen::class.java, navState.node.thisClass)
            val params = navState.incomingResult?.requestParameters as VideoPlayerScreen.VideoPlayerScreenParams
            assertEquals(vid2.canonicalFile, params.file.canonicalFile)
            assertEquals(1, params.playlist?.startIndex)
            assertEquals(250f, params.initialSliderPos, 0.01f)

            // Add-to-playlist handler cancels cleanly when side pane is dismissed
            val repo = VideoPlaylistRepository(File(dir, "saved"), SilentLogger)
            val hub = NotificationHub()
            val modalService = createTestModalMenuService(hub)
            val addHandler = VideoAddToPlaylistActionHandler(
                mimeTools = mimeTools,
                playlistRepository = repo,
                modalMenuService = modalService,
                notificationHub = hub,
            )
            val videoSubject = ActionSubject.FileManagerFile(vid1, allowModify = true)
            assertTrue(addHandler.canHandle(videoSubject))
            assertFalse(addHandler.canHandle(m3uSubject))

            val deferred = async(Dispatchers.Unconfined) { addHandler.handle(videoSubject) }
            yield()
            assertNotNull(modalService.sidePaneOverlay.value.ui)
            modalService.closeSidePaneOverlay(true)
            val addResult = deferred.await()
            assertTrue(addResult is ActionResult.Cancelled)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rendersVideoPlaylistScreensAtE39AndCardputerResolutions() = runBlocking {
        val dir = Files.createTempDirectory("video-playlist-render").toFile()
        try {
            val outDir = File("build/ui-screenshots/issue-8").apply { mkdirs() }
            val mimeTools = newMimeTools()
            val hub = NotificationHub()
            val menu = createTestModalMenuService(hub)
            lateinit var knob: KnobListenerService
            val knobId = KnobListenerServiceIdentifier(Provider { knob }, Provider { knob }, Provider { knob })
            knob = KnobListenerService(MutableSharedFlow(), knobId, SilentLogger)

            val repo = VideoPlaylistRepository(File(dir, "playlists"), SilentLogger)
            val resumeStore = VideoPlaylistResumeStore(File(dir, "resume.json"), SilentLogger)

            val mediaDir = File(dir, "usb_videos").apply { mkdirs() }
            val ep1 = File(mediaDir, "01_autobahn_run.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val ep2 = File(mediaDir, "02_nurburgring_lap.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val ep3 = File(mediaDir, "03_mountain_pass.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val roadtripFile = repo.createPlaylist("Roadtrip Mix", listOf(ep1, ep2, ep3))
            repo.createPlaylist("Dashcam Highlights", listOf(ep2, ep3))
            resumeStore.save(roadtripFile.canonicalPath, trackIndex = 1, positionMs = 42_000L, sliderPos = 350f)

            val dummyRoot = object : NavigationNode<Nothing> {
                override val thisClass = this::class.java
                override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
            }
            val navigator = Navigator(dummyRoot, SilentLogger)
            val traverser = NavigationNodeTraverser(
                Provider { navigator },
                Provider { setOf(dummyRoot, dummyScreen(VideoPlayerScreen::class.java)) },
                SilentLogger,
            )
            val router = ActionRouter(
                notificationHub = hub,
                coroutineScope = CoroutineScope(Dispatchers.Unconfined),
                logger = SilentLogger,
                handlers = emptySet(),
                modalMenuService = menu,
            )

            // 1. VideoPlayerAppHomeScreen
            val homeScreen = VideoPlayerAppHomeScreen(
                navigationNodeTraverser = traverser,
                logger = SilentLogger,
                fileSelectionResultHelper = FileManagerScreenFileSelectionResultHelper(),
                actionRouter = router,
                mimeTools = mimeTools,
                playlistRepository = repo,
                resumeStore = resumeStore,
                notificationHub = hub,
            )
            renderFullScreenScreenshots(outDir, "01-video-home", knob) {
                homeScreen.provideMainContent()(null)
            }

            // 2. VideoPlaylistEditorScreen (Saved Playlists Manager)
            val editorScreen = VideoPlaylistEditorScreen(
                knobListenerServiceMain = knob,
                logger = SilentLogger,
                navigationNodeTraverser = traverser,
                modalMenuService = menu,
                notificationHub = hub,
                playlistRepository = repo,
                resumeStore = resumeStore,
            )
            renderFullScreenScreenshots(outDir, "02-playlists-manager", knob) {
                editorScreen.provideMainContent()(
                    Navigator.IncomingResult(
                        requestParameters = VideoPlaylistEditorScreen.VideoPlaylistEditorParams(playlistFile = null),
                        resultFrom = null,
                        result = null,
                    )
                )
            }

            // 3. VideoPlaylistEditorScreen (Reorderable Queue Editor)
            renderFullScreenScreenshots(outDir, "03-playlist-queue-editor", knob) {
                editorScreen.provideMainContent()(
                    Navigator.IncomingResult(
                        requestParameters = VideoPlaylistEditorScreen.VideoPlaylistEditorParams(playlistFile = roadtripFile),
                        resultFrom = null,
                        result = null,
                    )
                )
            }

            // 4. VideoAddToPlaylistActionHandler side pane overlay
            val addHandler = VideoAddToPlaylistActionHandler(
                mimeTools = mimeTools,
                playlistRepository = repo,
                modalMenuService = menu,
                notificationHub = hub,
            )
            val subject = ActionSubject.FileManagerFile(ep1, allowModify = true, explicitMimeTypeHint = "video/mp4")
            val deferred = async(Dispatchers.Unconfined) { addHandler.handle(subject) }
            yield()
            val sidePaneUi = menu.sidePaneOverlay.value.ui
            assertNotNull(sidePaneUi)
            renderSidePaneScreenshots(outDir, "04-add-to-playlist-pane", knob, "BROWSE : /USB_VIDEOS", sidePaneUi!!)
            menu.closeSidePaneOverlay(true)
            assertTrue(deferred.await() is ActionResult.Cancelled)

            // 5. Saved Playlists Manager — Playlist Options side pane (Resume / Play from Start / Edit / Delete)
            renderSidePaneOverContentScreenshots(
                outDir = outDir,
                prefix = "05-playlist-manager-options-pane",
                knob = knob,
                backgroundContent = {
                    editorScreen.provideMainContent()(
                        Navigator.IncomingResult(
                            requestParameters = VideoPlaylistEditorScreen.VideoPlaylistEditorParams(playlistFile = null),
                            resultFrom = null,
                            result = null,
                        )
                    )
                },
                sidePaneContent = editorScreen.buildPlaylistOptionsSidePane(
                    playlistName = "Roadtrip Mix",
                    itemCount = 3,
                    resumeTrackIndex = 1,
                    onDismiss = {},
                    onPlay = {},
                    onEdit = {},
                    onDelete = {},
                ),
            )

            // 6. Queue Editor — "Playlist Actions..." side pane (Play / Add Video / Remove Video / Rename / Delete)
            renderSidePaneOverContentScreenshots(
                outDir = outDir,
                prefix = "06-playlist-editor-actions-pane",
                knob = knob,
                backgroundContent = {
                    editorScreen.provideMainContent()(
                        Navigator.IncomingResult(
                            requestParameters = VideoPlaylistEditorScreen.VideoPlaylistEditorParams(playlistFile = roadtripFile),
                            resultFrom = null,
                            result = null,
                        )
                    )
                },
                sidePaneContent = editorScreen.buildEditorActionsSidePane(
                    playlistName = "Roadtrip Mix",
                    itemCount = 3,
                    onDismiss = {},
                    onPlay = {},
                    onAddVideo = {},
                    onRemoveVideo = {},
                    onRename = {},
                    onDelete = {},
                ),
            )

            // 7. Queue Editor — "Remove Video..." sub-side pane
            renderSidePaneOverContentScreenshots(
                outDir = outDir,
                prefix = "07-playlist-remove-video-pane",
                knob = knob,
                backgroundContent = {
                    editorScreen.provideMainContent()(
                        Navigator.IncomingResult(
                            requestParameters = VideoPlaylistEditorScreen.VideoPlaylistEditorParams(playlistFile = roadtripFile),
                            resultFrom = null,
                            result = null,
                        )
                    )
                },
                sidePaneContent = editorScreen.buildRemoveVideoSidePane(
                    itemLabels = listOf(ep1.name, ep2.name, ep3.name),
                    onDismiss = {},
                    onRemoveAt = {},
                ),
            )

            // 8. VideoPlayerScreen — in-playback "Queue" side pane (Shuffle + direct track jump)
            val roadtripPlaylist = repo.loadPlaylist(roadtripFile)
            renderSidePaneOverContentScreenshots(
                outDir = outDir,
                prefix = "08-player-queue-pane",
                knob = knob,
                backgroundContent = {
                    Column(Modifier.fillMaxSize().background(Color.Black)) {
                        BmwSingleLineHeader(
                            VideoPlaylistNavigator.formatHeader(roadtripPlaylist, currentIndex = 1, shuffle = false)
                        )
                    }
                },
                sidePaneContent = VideoPlayerScreen.buildQueueSidePaneContent(
                    playlist = roadtripPlaylist,
                    currentIndex = 1,
                    repeatMode = RepeatMode.ALL,
                    shuffle = false,
                    onGoBack = {},
                    onToggleShuffle = {},
                    onSelectTrack = {},
                ),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun renderFullScreenScreenshots(
        outDir: File,
        prefix: String,
        knob: KnobListenerService,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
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
                    MenuWindow.MenuWindowLogger provides SilentLogger,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        content()
                    }
                }
            }.use { scene ->
                scene.render()
                scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                    ?: error("Failed to encode PNG for ${outFile.name}")
            }
            assertTrue(bytes.size > 512)
            outFile.writeBytes(bytes)
        }
    }

    private fun renderSidePaneScreenshots(
        outDir: File,
        prefix: String,
        knob: KnobListenerService,
        header: String,
        sidePaneContent: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        renderSidePaneOverContentScreenshots(
            outDir = outDir,
            prefix = prefix,
            knob = knob,
            backgroundContent = {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
                ) {
                    BmwSingleLineHeader(header)
                }
            },
            sidePaneContent = sidePaneContent,
        )
    }

    private fun renderSidePaneOverContentScreenshots(
        outDir: File,
        prefix: String,
        knob: KnobListenerService,
        backgroundContent: @androidx.compose.runtime.Composable () -> Unit,
        sidePaneContent: @androidx.compose.runtime.Composable () -> Unit,
    ) {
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
                    MenuWindow.MenuWindowLogger provides SilentLogger,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        backgroundContent()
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
            outFile.writeBytes(bytes)
        }
    }
}
