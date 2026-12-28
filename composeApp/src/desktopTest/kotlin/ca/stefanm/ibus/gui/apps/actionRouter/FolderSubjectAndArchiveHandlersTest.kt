@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.actionRouter

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.archive.ArchiveCompressFileActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.archive.ArchiveCompressFolderActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.archive.ArchiveExtractActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.archive.ArchiveInspectActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageCollectionGridActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageCollectionSlideshowActionHandler
import ca.stefanm.ibus.gui.apps.archiver.ArchiveCompressScreen
import ca.stefanm.ibus.gui.apps.archiver.ArchiveExtractScreen
import ca.stefanm.ibus.gui.apps.archiver.ArchiveInspectScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.fileManager.impl.views.parts.FolderSidebar
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen
import ca.stefanm.ibus.gui.apps.gallery.PhotoCollectionGridScreen
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.overviewproject.mime_types.MimeTypeDetector
import java.io.File
import javax.inject.Provider

class FolderSubjectAndArchiveHandlersTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun dummyNode(cls: Class<out NavigationNode<*>>): NavigationNode<*> =
        object : NavigationNode<Nothing> {
            @Suppress("UNCHECKED_CAST")
            override val thisClass: Class<out NavigationNode<Nothing>> = cls as Class<out NavigationNode<Nothing>>
            override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
        }

    private fun buildNavAndRouter(extraHandlers: Set<ActionHandler> = emptySet()): Triple<Navigator, ActionRouter, NavigationNodeTraverser> {
        val root = object : NavigationNode<Nothing> {
            override val thisClass = this::class.java
            override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
        }
        val nodes: Set<NavigationNode<*>> = setOf(
            root,
            dummyNode(ArchiveCompressScreen::class.java),
            dummyNode(ArchiveExtractScreen::class.java),
            dummyNode(ArchiveInspectScreen::class.java),
            dummyNode(PhotoCollectionGridScreen::class.java),
            dummyNode(AutoSlideshowScreen::class.java),
        )
        val nav = Navigator(root, SilentLogger)
        val traverser = NavigationNodeTraverser(
            Provider { nav },
            Provider { nodes },
            SilentLogger,
        )
        val mimeTools = MimeTools(SilentLogger, MimeTypeDetector())
        val hub = NotificationHub()
        val menu = createTestModalMenuService(hub)
        val handlers: Set<ActionHandler> = setOf(
            ImageCollectionGridActionHandler(traverser),
            ImageCollectionSlideshowActionHandler(traverser),
            ArchiveInspectActionHandler(mimeTools, traverser),
            ArchiveExtractActionHandler(mimeTools, traverser),
            ArchiveCompressFileActionHandler(mimeTools, traverser),
            ArchiveCompressFolderActionHandler(traverser),
        ) + extraHandlers
        val router = ActionRouter(
            notificationHub = hub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = handlers,
            modalMenuService = menu,
        )
        return Triple(nav, router, traverser)
    }

    @Test
    fun folderSidebarMergesImageCollectionAndFolderSubjectActionsWithoutHardcoding() = runBlocking {
        val customSyncHandler = object : TypedActionHandler<ActionSubject.FolderSubject>(ActionSubject.FolderSubject::class.java) {
            override val id = "immich.sync.folder"
            override val verb = ActionVerb.SYNC
            override val recipient = ActionRecipient.IMMICH
            override fun canHandleTyped(subject: ActionSubject.FolderSubject) = subject.folder.isDirectory
            override fun labelTyped(subject: ActionSubject.FolderSubject) = "Sync with Immich..."
            override suspend fun handleTyped(subject: ActionSubject.FolderSubject) = ActionResult.Handled
        }

        val (nav, router, traverser) = buildNavAndRouter(extraHandlers = setOf(customSyncHandler))

        // 1. Folder WITH images gets VIEW (ImageCollection) + TRANSFORM (Compress Folder) + SYNC (custom FolderSubject handler)
        val photoDir = tempFolder.newFolder("RoadTripPhotos")
        File(photoDir, "sunset.jpg").writeBytes(byteArrayOf(1, 2, 3))
        File(photoDir, "notes.txt").writeText("trip log")

        val photoFolderActions = FolderSidebar.resolveActionsForFolder(router, photoDir, allowModify = false)
        assertEquals(
            listOf(
                "imageViewer.viewGrid",
                "slideshow.playCollection",
                "archive.compress.folder",
                "immich.sync.folder",
            ),
            photoFolderActions.map { it.id },
        )

        // 2. Folder WITHOUT images still gets FolderSubject actions
        val docsDir = tempFolder.newFolder("Manuals")
        File(docsDir, "e39.pdf").writeText("pdf")
        val docFolderActions = FolderSidebar.resolveActionsForFolder(router, docsDir, allowModify = true)
        assertEquals(
            listOf("archive.compress.folder", "immich.sync.folder"),
            docFolderActions.map { it.id },
        )

        // 3. Dispatching TRANSFORM on FolderSubject opens ArchiveCompressScreen targeting the folder
        val subject = ActionSubject.FolderSubject(folder = docsDir, allowModify = false)
        assertEquals("Manuals", subject.displayName)
        assertEquals(
            ActionResult.Handled,
            router.dispatch(subject, ActionVerb.TRANSFORM, recipient = ActionRecipient.ARCHIVE_COMPRESSOR, postNotification = false),
        )
        assertEquals(ArchiveCompressScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val params = nav.mainContentScreen.value.incomingResult?.requestParameters as ArchiveCompressScreen.ArchiveCompressScreenParams
        assertEquals(docsDir, params.source)
        traverser.goBack()
    }

    @Test
    fun archiveFileHandlersRouteLocalAndRemoteArchivesAndNonArchiveFiles() = runBlocking {
        val (nav, router, traverser) = buildNavAndRouter()
        val mimeTools = MimeTools(SilentLogger, MimeTypeDetector())

        val dir = tempFolder.newFolder("files")
        val tarGz = File(dir, "backup.tar.gz").apply { writeBytes(byteArrayOf(0x1F, 0x8B.toByte(), 0, 0)) }
        val zip = File(dir, "photos.zip").apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) }
        val rar = File(dir, "legacy.rar").apply { writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21)) }
        val txt = File(dir, "notes.txt").apply { writeText("hello") }

        // MimeTools recognizes .tar.gz and .zip as FileType.Archive
        assertEquals(FileType.Archive, mimeTools.getFileTypeForFile(tarGz))
        assertEquals(FileType.Archive, mimeTools.getFileTypeForFile(zip))
        assertEquals(FileType.Archive, ActionFileTypes.fromHintOrName("application/x-compressed-tar", "dump.bin"))

        // Local supported archive gets View Archive Contents... (VIEW) and Extract Archive... (TRANSFORM), NOT Compress File...
        val tarSubject = ActionSubject.FileManagerFile(tarGz, allowModify = true)
        assertEquals(
            listOf("archive.inspect", "archive.extract"),
            router.availableActions(tarSubject).map { it.id },
        )

        // Dispatch VIEW -> ArchiveInspectScreen
        assertEquals(ActionResult.Handled, router.dispatch(tarSubject, ActionVerb.VIEW, postNotification = false))
        assertEquals(ArchiveInspectScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val inspectParams = nav.mainContentScreen.value.incomingResult?.requestParameters as ArchiveInspectScreen.ArchiveInspectScreenParams
        assertEquals(tarGz, inspectParams.archiveFile)
        assertFalse(inspectParams.preferDefaultBrowseDir)
        traverser.goBack()

        // Dispatch TRANSFORM -> ArchiveExtractScreen
        assertEquals(ActionResult.Handled, router.dispatch(tarSubject, ActionVerb.TRANSFORM, postNotification = false))
        assertEquals(ArchiveExtractScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val extractParams = nav.mainContentScreen.value.incomingResult?.requestParameters as ArchiveExtractScreen.ArchiveExtractScreenParams
        assertEquals(tarGz, extractParams.archiveFile)
        assertFalse(extractParams.preferDefaultBrowseDir)
        traverser.goBack()

        // Unsupported archive (.rar) is recognized as FileType.Archive by MimeTools, but extract/inspect handlers cleanly return false
        val rarSubject = ActionSubject.FileManagerFile(rar, allowModify = true)
        assertTrue(router.availableActions(rarSubject).isEmpty())

        // Regular non-archive local file gets Compress File... (TRANSFORM)
        val txtSubject = ActionSubject.FileManagerFile(txt, allowModify = false)
        assertEquals(listOf("archive.compress.file"), router.availableActions(txtSubject).map { it.id })
        assertEquals(ActionResult.Handled, router.dispatch(txtSubject, ActionVerb.TRANSFORM, postNotification = false))
        assertEquals(ArchiveCompressScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val compParams = nav.mainContentScreen.value.incomingResult?.requestParameters as ArchiveCompressScreen.ArchiveCompressScreenParams
        assertEquals(txt, compParams.source)
        traverser.goBack()

        // Remote Matrix .zip archive gets inspect + extract and sets preferDefaultBrowseDir = true
        val remoteZip = ActionSubject.MatrixFile(
            accountId = MatrixAccountId("@alice:home"),
            mxcUri = "mxc://home/zip1",
            displayName = "roadtrip.zip",
            mimeTypeHint = "application/zip",
            downloadToFile = { Result.success(zip) },
        )
        assertEquals(listOf("archive.inspect", "archive.extract"), router.availableActions(remoteZip).map { it.id })
        assertEquals(ActionResult.Handled, router.dispatch(remoteZip, ActionVerb.TRANSFORM, postNotification = false))
        assertEquals(ArchiveExtractScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val remoteExtractParams = nav.mainContentScreen.value.incomingResult?.requestParameters as ArchiveExtractScreen.ArchiveExtractScreenParams
        assertEquals("roadtrip.zip", remoteExtractParams.displayName)
        assertTrue(remoteExtractParams.preferDefaultBrowseDir)
    }
}
