@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.fileManager.FileManagerSaveActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.immich.ImmichUploadActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.MapViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pdfViewer.PdfViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoTranscodeActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoViewActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenResult
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoTranscodeScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbeOutcome
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreenParameters
import ca.stefanm.ibus.gui.map.mapScreen.MapScreenResult
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.immich.FakeImmichClient
import ca.stefanm.ibus.lib.immich.ImmichAssetSummary
import ca.stefanm.ibus.lib.immich.ImmichAssetType
import ca.stefanm.ibus.lib.immich.ImmichSettings
import ca.stefanm.ibus.lib.immich.ImmichSettingsRepository
import ca.stefanm.ibus.lib.immich.ImmichUploadQueue
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.overviewproject.mime_types.MimeTypeDetector
import java.io.File
import java.nio.file.Files
import javax.inject.Provider

class ActionRouterScaffoldingTest {

    private fun buildRouter(handlers: Set<ActionHandler>): Triple<ActionRouter, NotificationHub, ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService> {
        val hub = NotificationHub()
        val menu = createTestModalMenuService(hub)
        val router = ActionRouter(
            notificationHub = hub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = handlers,
            modalMenuService = menu,
        )
        return Triple(router, hub, menu)
    }

    @Test
    fun availableActionsFiltersByTypedSubjectVerbRecipientAndSortsDeterministically() = runBlocking {
        val executed = mutableListOf<String>()

        val viewPdf = object : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {
            override val id = "pdf.view"
            override val verb = ActionVerb.VIEW
            override val recipient = ActionRecipient.PDF_VIEWER
            override val priority = 10
            override fun canHandleTyped(subject: ActionSubject.ActionFile) =
                subject.displayName.endsWith(".pdf", ignoreCase = true)
            override fun labelTyped(subject: ActionSubject.ActionFile) = "Open PDF..."
            override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult {
                executed += "$id:${subject.displayName}"
                return ActionResult.Handled
            }
        }

        val extractArchive = object : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {
            override val id = "archive.extract"
            override val verb = ActionVerb.TRANSFORM
            override val recipient = ActionRecipient.ARCHIVE_EXTRACTOR
            override fun canHandleTyped(subject: ActionSubject.ActionFile) =
                subject.displayName.endsWith(".zip", ignoreCase = true)
            override fun labelTyped(subject: ActionSubject.ActionFile) = "Extract Archive..."
            override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult {
                executed += "$id:${subject.displayName}"
                return ActionResult.Handled
            }
        }

        val compressFile = object : TypedActionHandler<ActionSubject.FileManagerFile>(ActionSubject.FileManagerFile::class.java) {
            override val id = "archive.compress"
            override val verb = ActionVerb.TRANSFORM
            override val recipient = ActionRecipient.ARCHIVE_COMPRESSOR
            override fun canHandleTyped(subject: ActionSubject.FileManagerFile) = subject.allowModify
            override fun labelTyped(subject: ActionSubject.FileManagerFile) = "Compress..."
            override suspend fun handleTyped(subject: ActionSubject.FileManagerFile): ActionResult {
                executed += "$id:${subject.displayName}"
                return ActionResult.Handled
            }
        }

        val showOnMap = object : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {
            override val id = "map.view"
            override val verb = ActionVerb.VIEW
            override val recipient = ActionRecipient.MAP
            override fun canHandleTyped(subject: ActionSubject.LocationSubject) = true
            override fun labelTyped(subject: ActionSubject.LocationSubject) = "Show on Map"
            override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult {
                executed += "$id:${subject.displayName}"
                return ActionResult.Handled
            }
        }

        val (router, _, menu) = buildRouter(setOf(compressFile, showOnMap, extractArchive, viewPdf))

        val tmpPdf = Files.createTempFile("action-router", ".pdf").toFile()
        val tmpZip = Files.createTempFile("action-router", ".zip").toFile()
        try {
            val pdfSubject = ActionSubject.FileManagerFile(tmpPdf, allowModify = true)
            val pdfActions = router.availableActions(pdfSubject)
            // VIEW comes before TRANSFORM by ActionVerb ordinal
            assertEquals(listOf("pdf.view", "archive.compress"), pdfActions.map { it.id })

            // Read-only PDF excludes allowModify-gated compressFile
            val readOnlyPdf = ActionSubject.FileManagerFile(tmpPdf, allowModify = false)
            assertEquals(listOf("pdf.view"), router.availableActions(readOnlyPdf).map { it.id })

            // Single-match dispatch succeeds directly
            assertEquals(ActionResult.Handled, router.dispatch(pdfSubject, ActionVerb.VIEW, postNotification = false))
            assertEquals(listOf("pdf.view:${tmpPdf.name}"), executed)

            // Two TRANSFORM handlers match writable zip; null recipient opens chooser side pane,
            // dismissing it returns ActionResult.Cancelled, and explicit recipient disambiguates
            val zipSubject = ActionSubject.FileManagerFile(tmpZip, allowModify = true)
            assertEquals(
                listOf("archive.compress", "archive.extract"),
                router.availableActions(zipSubject, verb = ActionVerb.TRANSFORM).map { it.id },
            )
            val chooserDispatch = async(start = CoroutineStart.UNDISPATCHED) {
                router.dispatch(zipSubject, ActionVerb.TRANSFORM, recipient = null, postNotification = false)
            }
            assertTrue(menu.sidePaneOverlay.value.ui != null)
            menu.closeSidePaneOverlay(true)
            assertEquals(ActionResult.Cancelled(), chooserDispatch.await())

            assertEquals(
                ActionResult.Handled,
                router.dispatch(zipSubject, ActionVerb.TRANSFORM, recipient = ActionRecipient.ARCHIVE_EXTRACTOR, postNotification = false),
            )
            assertEquals("archive.extract:${tmpZip.name}", executed.last())

            // LocationSubject only matches LocationSubject handlers (not file handlers)
            val loc = ActionSubject.LocationWithName(LatLng(45.3189, -75.9156), "42 Maple Grove Rd")
            assertEquals(listOf("map.view"), router.availableActions(loc).map { it.id })
            assertEquals(ActionResult.Handled, router.dispatch(loc, ActionVerb.VIEW, postNotification = false))
            assertEquals("map.view:42 Maple Grove Rd", executed.last())

            // Zero matches returns Failed cleanly
            assertTrue(router.dispatch(loc, ActionVerb.UPLOAD, postNotification = false) is ActionResult.Failed)
        } finally {
            tmpPdf.delete()
            tmpZip.delete()
        }
    }

    @Test
    fun dispatchCatchesHandlerExceptionsAndPropagatesCancelled() = runBlocking {
        val cancelledHandler = object : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {
            override val id = "matrix.send"
            override val verb = ActionVerb.SEND
            override val recipient = ActionRecipient.MATRIX_CHAT
            override fun canHandleTyped(subject: ActionSubject.LocationSubject) = true
            override fun labelTyped(subject: ActionSubject.LocationSubject) = "Send to Chat..."
            override suspend fun handleTyped(subject: ActionSubject.LocationSubject) =
                ActionResult.Cancelled("Not logged into Matrix")
        }

        val crashingHandler = object : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {
            override val id = "email.send"
            override val verb = ActionVerb.SEND
            override val recipient = ActionRecipient.EMAIL
            override fun canHandleTyped(subject: ActionSubject.LocationSubject) = true
            override fun labelTyped(subject: ActionSubject.LocationSubject) = "Send via Email..."
            override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult =
                error("SMTP exploded")
        }

        val (router, _, _) = buildRouter(setOf(cancelledHandler, crashingHandler))
        val loc = ActionSubject.LocationWithName(LatLng(45.42, -75.69), "Ottawa")

        val cancelRes = router.dispatch(loc, ActionVerb.SEND, ActionRecipient.MATRIX_CHAT, postNotification = false)
        assertEquals(ActionResult.Cancelled("Not logged into Matrix"), cancelRes)

        val failRes = router.dispatch(loc, ActionVerb.SEND, ActionRecipient.EMAIL, postNotification = false)
        assertTrue(failRes is ActionResult.Failed)
        assertEquals("SMTP exploded", (failRes as ActionResult.Failed).message)
    }

    @Test
    fun builtInViewerVideoTranscodeAndMapHandlersMatchAndNavigateCleanly() = runBlocking {
        val dummyRoot = object : NavigationNode<Nothing> {
            override val thisClass = this::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        fun <R> dummyScreen(clazz: Class<out NavigationNode<R>>) = object : NavigationNode<R> {
            override val thisClass: Class<out NavigationNode<R>> = clazz
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }

        val nav = Navigator(dummyRoot, SilentLogger)
        val traverser = NavigationNodeTraverser(
            Provider { nav },
            Provider {
                setOf(
                    dummyRoot,
                    dummyScreen(PdfViewerScreen::class.java),
                    dummyScreen(ImageViewerScreen::class.java),
                    dummyScreen(VideoPlayerScreen::class.java),
                    dummyScreen(VideoTranscodeScreen::class.java),
                    dummyScreen<MapScreenResult>(MapScreen::class.java),
                )
            },
            SilentLogger,
        )
        val mimeTools = MimeTools(SilentLogger, MimeTypeDetector())
        val hub = NotificationHub()
        val menu = createTestModalMenuService(hub)
        val handlers: Set<ActionHandler> = setOf(
            PdfViewActionHandler(mimeTools, traverser),
            ImageViewActionHandler(mimeTools, traverser),
            VideoViewActionHandler(
                mimeTools = mimeTools,
                navigationNodeTraverser = traverser,
                modalMenuService = menu,
                probeVideo = { VideoProbeOutcome.BinaryMissing("ffprobe", "not needed in test") },
                preferCompactDisplay = { false },
            ),
            VideoTranscodeActionHandler(mimeTools, traverser),
            MapViewActionHandler(traverser),
        )
        val router = ActionRouter(
            notificationHub = hub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = handlers,
            modalMenuService = menu,
        )

        assertEquals(FileType.PDF, ActionFileTypes.fromHintOrName("application/pdf", "doc"))
        assertEquals(FileType.Movie, ActionFileTypes.fromHintOrName(null, "clip.mp4"))

        val tmpDir = Files.createTempDirectory("action-router-handlers").toFile()
        try {
            val mp4 = File(tmpDir, "drive.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
            val pdf = File(tmpDir, "manual.pdf").apply { writeBytes("%PDF-1.4\n".toByteArray()) }

            // Writable folder video gets both Open... (VIEW) and Shrink Video... (TRANSFORM), even when allowModify = false
            val videoSubject = ActionSubject.FileManagerFile(mp4, allowModify = false, explicitMimeTypeHint = "video/mp4")
            assertEquals(listOf("video.view", "video.transcode"), router.availableActions(videoSubject).map { it.id })

            // Dispatch TRANSFORM -> VideoTranscodeScreen
            assertEquals(ActionResult.Handled, router.dispatch(videoSubject, ActionVerb.TRANSFORM, postNotification = false))
            assertEquals(VideoTranscodeScreen::class.java, nav.mainContentScreen.value.node.thisClass)
            traverser.goBack()

            // Dispatch VIEW on PDF -> PdfViewerScreen
            val pdfSubject = ActionSubject.FileManagerFile(pdf, allowModify = false, explicitMimeTypeHint = "application/pdf")
            assertEquals(ActionResult.Handled, router.dispatch(pdfSubject, ActionVerb.VIEW, postNotification = false))
            assertEquals(PdfViewerScreen::class.java, nav.mainContentScreen.value.node.thisClass)
            traverser.goBack()

            // Dispatch VIEW on LocationWithName -> MapScreen 1-entry PoiBrowser
            val loc = ActionSubject.LocationWithName(
                location = LatLng(45.3189, -75.9156),
                name = "42 Maple Grove Rd",
                subtitle = "\$789,900",
                address = "42 Maple Grove Rd, Kanata, ON",
            )
            assertEquals(ActionResult.Handled, router.dispatch(loc, ActionVerb.VIEW, postNotification = false))
            assertEquals(MapScreen::class.java, nav.mainContentScreen.value.node.thisClass)
            val mapParams = nav.mainContentScreen.value.incomingResult?.requestParameters as MapScreenParameters
            val browser = mapParams.openMode as MapScreenParameters.MapScreenOpenMode.PoiBrowser
            assertEquals("42 Maple Grove Rd", browser.poiById.values.single().name)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun fileManagerSaveHandlerOnlyTargetsRemoteFilesAndAvoidsOverwrites() = runBlocking {
        val dummyRoot = object : NavigationNode<Nothing> {
            override val thisClass = this::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val dummyFm = object : NavigationNode<Nothing> {
            override val thisClass: Class<out NavigationNode<Nothing>> = FileManagerScreen::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val nav = Navigator(dummyRoot, SilentLogger)
        val traverser = NavigationNodeTraverser(
            Provider { nav },
            Provider { setOf(dummyRoot, dummyFm) },
            SilentLogger,
        )
        val hub = NotificationHub()
        val saveHandler = FileManagerSaveActionHandler(
            navigationNodeTraverser = traverser,
            notificationHub = hub,
            logger = SilentLogger,
        )
        val router = ActionRouter(
            notificationHub = hub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = setOf(saveHandler),
            modalMenuService = createTestModalMenuService(hub),
        )

        val tmpDir = Files.createTempDirectory("action-router-fm-save").toFile()
        try {
            val src = File(tmpDir, "source.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val destDir = File(tmpDir, "dest").apply { mkdirs() }

            // Local FileManagerFile must NOT offer Save to Folder...
            val localFile = ActionSubject.FileManagerFile(src, allowModify = true)
            assertEquals(emptyList<String>(), router.availableActions(localFile).map { it.id })

            // Remote MatrixFile DOES offer Save to Folder...
            val remoteFile = ActionSubject.MatrixFile(
                accountId = MatrixAccountId("home"),
                mxcUri = "mxc://home/photo1",
                displayName = "photo.jpg",
                mimeTypeHint = "image/jpeg",
                downloadToFile = { Result.success(src) },
            )
            assertEquals(listOf("fileManager.save"), router.availableActions(remoteFile).map { it.id })

            // Dispatch opens FileManagerScreen in SELECT_FOLDER_LOCATION mode; cancelling returns ActionResult.Cancelled
            val cancelDispatch = async(start = CoroutineStart.UNDISPATCHED) {
                router.dispatch(remoteFile, ActionVerb.SAVE, postNotification = false)
            }
            assertEquals(FileManagerScreen::class.java, nav.mainContentScreen.value.node.thisClass)
            val cancelParams = nav.mainContentScreen.value.incomingResult?.requestParameters as FileManagerScreenOpenParameters
            assertEquals(OpenMode.SELECT_FOLDER_LOCATION, cancelParams.openMode)
            traverser.goBack()
            cancelParams.onResult!!.invoke(
                FileManagerScreenResult.FileManagerScreenResultForSelectFolder.NoFolderSelected
            )
            assertEquals(ActionResult.Cancelled(), cancelDispatch.await())

            // Selecting a folder copies the file and returns ActionResult.Handled
            val saveDispatch = async(start = CoroutineStart.UNDISPATCHED) {
                router.dispatch(remoteFile, ActionVerb.SAVE, postNotification = false)
            }
            val saveParams = nav.mainContentScreen.value.incomingResult?.requestParameters as FileManagerScreenOpenParameters
            traverser.goBack()
            saveParams.onResult!!.invoke(
                FileManagerScreenResult.FileManagerScreenResultForSelectFolder.FolderSelected(destDir)
            )
            assertEquals(ActionResult.Handled, saveDispatch.await())
            assertTrue(File(destDir, "photo.jpg").isFile)

            // A second save avoids overwriting via "photo (1).jpg", and traversal names stay inside destDir
            val secondCopy = FileManagerSaveActionHandler.copyIntoFolder(src, destDir, "photo.jpg").getOrThrow()
            assertEquals("photo (1).jpg", secondCopy.name)
            assertEquals(4L, secondCopy.length())

            val traversalCopy = FileManagerSaveActionHandler.copyIntoFolder(src, destDir, "../../escape.jpg").getOrThrow()
            assertEquals(destDir.canonicalFile, traversalCopy.canonicalFile.parentFile)
            assertEquals("escape.jpg", traversalCopy.name)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun immichUploadHandlerGatesOnConfigurationAndMediaTypeAndOpensAlbumPicker() = runBlocking {
        val tmpDir = Files.createTempDirectory("action-router-immich").toFile()
        try {
            val settingsRepo = ImmichSettingsRepository(
                initial = ImmichSettings(),
                persist = {},
            )
            val fakeClient = FakeImmichClient(settingsRepo)
            val queue = ImmichUploadQueue(
                immichClient = fakeClient,
                settingsRepository = settingsRepo,
                queueFile = File(tmpDir, "immich-pending.json"),
                logger = SilentLogger,
            )
            val hub = NotificationHub()
            val menu = createTestModalMenuService(hub)
            val mimeTools = MimeTools(SilentLogger, MimeTypeDetector())
            val immichHandler = ImmichUploadActionHandler(
                immichClient = fakeClient,
                settingsRepository = settingsRepo,
                uploadQueue = queue,
                mimeTools = mimeTools,
                modalMenuService = menu,
                notificationHub = hub,
                logger = SilentLogger,
            )
            val router = ActionRouter(
                notificationHub = hub,
                coroutineScope = CoroutineScope(Dispatchers.Unconfined),
                logger = SilentLogger,
                handlers = setOf(immichHandler),
                modalMenuService = menu,
            )

            val jpg = File(tmpDir, "e39.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())) }
            val mp4 = File(tmpDir, "drive.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
            val pdf = File(tmpDir, "manual.pdf").apply { writeBytes("%PDF-1.4\n".toByteArray()) }

            val localJpg = ActionSubject.FileManagerFile(jpg, allowModify = false, explicitMimeTypeHint = "image/jpeg")
            val matrixVid = ActionSubject.MatrixFile(
                accountId = MatrixAccountId("home"),
                mxcUri = "mxc://home/vid1",
                displayName = "drive.mp4",
                mimeTypeHint = "video/mp4",
                downloadToFile = { Result.success(mp4) },
            )
            val localPdf = ActionSubject.FileManagerFile(pdf, allowModify = false, explicitMimeTypeHint = "application/pdf")
            val immichAsset = ActionSubject.ImmichAssetFile(
                asset = ImmichAssetSummary(id = "asset-1", originalFileName = "already.jpg", type = ImmichAssetType.IMAGE),
                mimeTypeHint = "image/jpeg",
                downloadToFile = { Result.success(jpg) },
            )

            // Unconfigured Immich hides the handler on everything
            assertEquals(emptyList<String>(), router.availableActions(localJpg).map { it.id })
            assertEquals(emptyList<String>(), router.availableActions(matrixVid).map { it.id })

            // Once configured, photos & videos (local or Matrix) show Upload to Immich...; PDFs & Immich assets do not
            settingsRepo.setServerUrl("http://immich.local:2283")
            settingsRepo.setApiKey("test-api-key")
            settingsRepo.setDefaultAlbumName("Road Trips")

            assertEquals(listOf("immich.uploadFile"), router.availableActions(localJpg).map { it.id })
            assertEquals(listOf("immich.uploadFile"), router.availableActions(matrixVid).map { it.id })
            assertEquals(emptyList<String>(), router.availableActions(localPdf).map { it.id })
            assertEquals(emptyList<String>(), router.availableActions(immichAsset).map { it.id })

            // Dispatch opens the album picker side pane overlay; dismissing returns ActionResult.Cancelled
            val immichDispatch = async(start = CoroutineStart.UNDISPATCHED) {
                router.dispatch(matrixVid, ActionVerb.UPLOAD, postNotification = false)
            }
            assertTrue(menu.sidePaneOverlay.value.ui != null)
            menu.closeSidePaneOverlay(true)
            assertEquals(ActionResult.Cancelled(), immichDispatch.await())
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
