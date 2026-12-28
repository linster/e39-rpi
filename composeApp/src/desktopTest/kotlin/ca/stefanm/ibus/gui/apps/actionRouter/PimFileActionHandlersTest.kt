@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlin.time.ExperimentalTime::class)

package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageCollectionGridActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageCollectionSlideshowActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.EmailAttachFileActionHandler
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen
import ca.stefanm.ibus.gui.apps.gallery.PhotoCollectionGridScreen
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.pim.contacts.repo.FakeContactsRepository
import ca.stefanm.ibus.gui.pim.contacts.repo.api.ContactRecipientSuggestions
import ca.stefanm.ibus.gui.pim.email.repo.FakeMailRepository
import ca.stefanm.ibus.gui.pim.email.repo.MailAddress
import ca.stefanm.ibus.gui.pim.email.repo.MailRepository
import ca.stefanm.ibus.gui.pim.email.repo.api.FakeMailSenders
import ca.stefanm.ibus.gui.pim.email.repo.api.MailComposeRepo
import ca.stefanm.ibus.gui.pim.email.repo.api.MailboxListRepo
import ca.stefanm.ibus.gui.pim.email.repo.api.RecentCorrespondents
import ca.stefanm.ibus.gui.pim.email.views.MailComposeScreen
import ca.stefanm.ibus.lib.immich.ImmichAssetSummary
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.inject.Provider

internal class PimFileActionHandlersTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun <R> dummyScreen(clazz: Class<out NavigationNode<R>>) = object : NavigationNode<R> {
        override val thisClass: Class<out NavigationNode<R>> = clazz
        override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
    }

    private fun createMailHarness(): Pair<FakeMailRepository, MailComposeRepo> {
        val mail = FakeMailRepository()
        val mailbox = MailboxListRepo(mail)
        val senders = FakeMailSenders(mail)
        val recent = RecentCorrespondents(mail, senders)
        val suggestions = ContactRecipientSuggestions(FakeContactsRepository(), recent)
        return mail to MailComposeRepo(mail, mailbox, senders, MutableStateFlow(emptyList()), suggestions)
    }

    @Test
    fun mailComposeRepoAddsRemovesValidatesLimitAndSendsAttachments() = runBlocking {
        val (mail, composeRepo) = createMailHarness()
        val file1 = tempFolder.newFile("invoice.pdf").apply { writeBytes("%PDF-1.4\nhello".toByteArray()) }
        val file2 = tempFolder.newFile("photo.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }

        composeRepo.startNew(to = listOf(MailAddress("Anna", "anna@example.com")))
        composeRepo.setSubject("With attachments")
        composeRepo.setText("See attached files.")

        val att1 = composeRepo.addAttachment(file1).getOrThrow()
        assertEquals("invoice.pdf", att1.displayName)
        assertEquals("application/pdf", att1.mimeType)
        assertEquals(file1.length(), att1.sizeBytes)

        // Duplicate canonical file is rejected cleanly
        assertTrue(composeRepo.addAttachment(file1).isFailure)

        val att2 = composeRepo.addAttachment(file2).getOrThrow()
        assertEquals(2, composeRepo.draft.value!!.attachments.size)
        assertEquals(file1.length() + file2.length(), composeRepo.draft.value!!.totalAttachmentBytes)

        // Remove first, send with second
        composeRepo.removeAttachment(att1)
        assertEquals(listOf(att2), composeRepo.draft.value!!.attachments)

        val outboxId = composeRepo.send().getOrThrow()
        assertNull(composeRepo.draft.value)

        val sent = mail.getMessage(outboxId, markSeen = false).getOrThrow()
        assertTrue(sent.summary.hasAttachments)
        assertEquals(1, sent.attachments.size)
        assertEquals("photo.png", sent.attachments[0].filename)
        assertArrayEquals(file2.readBytes(), mail.getAttachment(outboxId, 0).getOrThrow().bytes)
    }

    @Test
    fun emailAttachFileActionHandlerHandlesAllActionFileSourcesAndActiveDraftPrompt() = runBlocking {
        val dummyRoot = object : NavigationNode<Nothing> {
            override val thisClass = this::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val nav = Navigator(dummyRoot, SilentLogger)
        val traverser = NavigationNodeTraverser(
            Provider { nav },
            Provider { setOf(dummyRoot, dummyScreen(MailComposeScreen::class.java)) },
            SilentLogger,
        )
        val hub = NotificationHub()
        val menu = createTestModalMenuService(hub)
        val (_, composeRepo) = createMailHarness()
        val handler = EmailAttachFileActionHandler(composeRepo, menu, traverser)
        val router = ActionRouter(
            notificationHub = hub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = setOf(handler),
            modalMenuService = menu,
        )

        val localFile = tempFolder.newFile("flyer.pdf").apply { writeBytes("%PDF-1.4\nflyer".toByteArray()) }
        val fileManagerSubject = ActionSubject.FileManagerFile(localFile, allowModify = false)
        val matrixSubject = ActionSubject.MatrixFile(
            accountId = MatrixAccountId("acct1"),
            mxcUri = "mxc://example.org/abc",
            displayName = "chat-photo.jpg",
            mimeTypeHint = "image/jpeg",
            sizeBytes = 1024L,
            downloadToFile = { Result.success(localFile) },
        )
        val immichSubject = ActionSubject.ImmichAssetFile(
            asset = ImmichAssetSummary(
                id = "asset-1",
                originalFileName = "roadtrip.jpg",
            ),
            mimeTypeHint = "image/jpeg",
            sizeBytes = 2048L,
            downloadToFile = { Result.success(localFile) },
        )
        val mailAttachmentSubject = ActionSubject.MailAttachmentFile(
            messageId = "msg-1",
            attachmentIndex = 0,
            displayName = "policy.pdf",
            mimeTypeHint = "application/pdf",
            sizeBytes = 512L,
            downloadToFile = { _, _ -> Result.success(localFile) },
        )
        val oversizedSubject = ActionSubject.MailAttachmentFile(
            messageId = "msg-2",
            attachmentIndex = 0,
            displayName = "huge.mkv",
            mimeTypeHint = "video/x-matroska",
            sizeBytes = MailRepository.MAX_TOTAL_ATTACHMENT_BYTES + 1,
            downloadToFile = { _, _ -> Result.success(localFile) },
        )

        // Matches all 4 ActionFile sources, hides oversized files > 25 MiB
        assertTrue(handler.canHandle(fileManagerSubject))
        assertTrue(handler.canHandle(matrixSubject))
        assertTrue(handler.canHandle(immichSubject))
        assertTrue(handler.canHandle(mailAttachmentSubject))
        assertFalse(handler.canHandle(oversizedSubject))
        assertEquals(listOf("Attach to Email..."), router.availableActions(fileManagerSubject).map { it.label })

        // 1. No active draft -> starts new draft, attaches file, opens MailComposeScreen
        assertEquals(
            ActionResult.Handled,
            router.dispatch(fileManagerSubject, ActionVerb.ATTACH, ActionRecipient.EMAIL, postNotification = false),
        )
        assertEquals(MailComposeScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        assertNotNull(composeRepo.draft.value)
        assertEquals(listOf("flyer.pdf"), composeRepo.draft.value!!.attachments.map { it.displayName })
        assertNull(menu.sidePaneOverlay.value.ui)

        // 2. With active draft -> opens choice side pane and suspends; dismissing returns Cancelled
        //    without altering the existing draft.
        val secondFile = tempFolder.newFile("second.txt").apply { writeText("second") }
        val secondSubject = ActionSubject.FileManagerFile(secondFile, allowModify = false)
        val pendingDispatch = async {
            router.dispatch(secondSubject, ActionVerb.ATTACH, ActionRecipient.EMAIL, postNotification = false)
        }
        yield()
        assertNotNull("Expected Add-to-Current vs Start-New side pane", menu.sidePaneOverlay.value.ui)
        assertEquals(1, composeRepo.draft.value!!.attachments.size)
        menu.closeSidePaneOverlay(true)
        assertTrue("Expected ActionResult.Cancelled on dismiss", pendingDispatch.await() is ActionResult.Cancelled)
        assertEquals(1, composeRepo.draft.value!!.attachments.size)

        // 3. Failed materialization returns ActionResult.Failed cleanly
        val broken = ActionSubject.MailAttachmentFile(
            messageId = "missing",
            attachmentIndex = 0,
            displayName = "broken.pdf",
            downloadToFile = { _, _ -> Result.failure(IllegalStateException("offline")) },
        )
        val failResult = router.dispatch(broken, ActionVerb.ATTACH, ActionRecipient.EMAIL, postNotification = false)
        assertTrue(failResult is ActionResult.Failed)
    }

    @Test
    fun imageCollectionHandlersRouteToPhotoGridAndAdHocSlideshow() = runBlocking {
        val dummyRoot = object : NavigationNode<Nothing> {
            override val thisClass = this::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val nav = Navigator(dummyRoot, SilentLogger)
        val traverser = NavigationNodeTraverser(
            Provider { nav },
            Provider {
                setOf(
                    dummyRoot,
                    dummyScreen(PhotoCollectionGridScreen::class.java),
                    dummyScreen(AutoSlideshowScreen::class.java),
                )
            },
            SilentLogger,
        )
        val hub = NotificationHub()
        val menu = createTestModalMenuService(hub)
        val router = ActionRouter(
            notificationHub = hub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = setOf(
                ImageCollectionGridActionHandler(traverser),
                ImageCollectionSlideshowActionHandler(traverser),
            ),
            modalMenuService = menu,
        )

        val img1 = tempFolder.newFile("a.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }
        val img2 = tempFolder.newFile("b.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }
        val collection = ActionSubject.ImageCollection(
            title = "Spring meet",
            subtitle = "From: BMW Club",
            items = listOf(
                ActionSubject.FileManagerFile(img1, allowModify = false, explicitMimeTypeHint = "image/png"),
                ActionSubject.FileManagerFile(img2, allowModify = false, explicitMimeTypeHint = "image/png"),
            ),
        )

        assertEquals(
            listOf("View Pictures (2)...", "Play Slideshow (2)..."),
            router.availableActions(collection).map { it.label },
        )

        // Dispatch to Grid
        assertEquals(
            ActionResult.Handled,
            router.dispatch(collection, ActionVerb.VIEW, ActionRecipient.IMAGE_VIEWER, postNotification = false),
        )
        assertEquals(PhotoCollectionGridScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val gridParams = nav.mainContentScreen.value.incomingResult?.requestParameters as? PhotoCollectionGridScreen.Params
        assertEquals(collection, gridParams?.collection)

        // Dispatch to Slideshow -> passes ActionSubject.ImageCollection lazily without eager downloads
        assertEquals(
            ActionResult.Handled,
            router.dispatch(collection, ActionVerb.VIEW, ActionRecipient.SLIDESHOW, postNotification = false),
        )
        assertEquals(AutoSlideshowScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val slideParams = nav.mainContentScreen.value.incomingResult?.requestParameters as? AutoSlideshowScreen.Params
        assertEquals(collection, slideParams?.collection)
        assertEquals("Spring meet", slideParams?.fixedTitle)
    }
}
