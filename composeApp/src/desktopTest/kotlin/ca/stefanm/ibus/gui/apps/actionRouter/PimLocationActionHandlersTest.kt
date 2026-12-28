@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.CalendarAttachLocationActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.EmailSendLocationActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.PimLocationFormatter
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.TodoCreateFromLocationActionHandler
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.pim.calendar.views.editor.CalendarEventEditScreen
import ca.stefanm.ibus.gui.pim.calendar.views.editor.TodoItemEditorScreen
import ca.stefanm.ibus.gui.pim.contacts.repo.FakeContactsRepository
import ca.stefanm.ibus.gui.pim.contacts.repo.api.ContactRecipientSuggestions
import ca.stefanm.ibus.gui.pim.email.repo.FakeMailRepository
import ca.stefanm.ibus.gui.pim.email.repo.api.FakeMailSenders
import ca.stefanm.ibus.gui.pim.email.repo.api.MailComposeRepo
import ca.stefanm.ibus.gui.pim.email.repo.api.MailboxListRepo
import ca.stefanm.ibus.gui.pim.email.repo.api.RecentCorrespondents
import ca.stefanm.ibus.gui.pim.email.views.MailComposeScreen
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import javax.inject.Provider

internal class PimLocationActionHandlersTest {

    private fun <R> dummyScreen(clazz: Class<out NavigationNode<R>>) = object : NavigationNode<R> {
        override val thisClass: Class<out NavigationNode<R>> = clazz
        override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
    }

    private fun createMailComposeRepo(): MailComposeRepo {
        val mail = FakeMailRepository()
        val mailbox = MailboxListRepo(mail)
        val senders = FakeMailSenders(mail)
        val recent = RecentCorrespondents(mail, senders)
        val suggestions = ContactRecipientSuggestions(FakeContactsRepository(), recent)
        return MailComposeRepo(mail, mailbox, senders, MutableStateFlow(emptyList()), suggestions)
    }

    @Test
    fun emailCalendarAndTodoHandlersMatchLocationsPrefillAndRespectActiveDraft() = runBlocking {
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
                    dummyScreen(MailComposeScreen::class.java),
                    dummyScreen(CalendarEventEditScreen::class.java),
                    dummyScreen(TodoItemEditorScreen::class.java),
                )
            },
            SilentLogger,
        )
        val hub = NotificationHub()
        val menu = createTestModalMenuService(hub)
        val mailComposeRepo = createMailComposeRepo()

        val handlers = setOf(
            EmailSendLocationActionHandler(mailComposeRepo, menu, traverser),
            CalendarAttachLocationActionHandler(traverser),
            TodoCreateFromLocationActionHandler(traverser),
        )
        val router = ActionRouter(
            notificationHub = hub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = handlers,
            modalMenuService = menu,
        )

        val loc = ActionSubject.LocationWithName(
            location = LatLng(45.3189, -75.9156),
            name = "42 Maple Grove Rd",
            subtitle = "$789,900",
            address = "42 Maple Grove Rd, Kanata, ON",
        )

        // All 3 PIM location handlers appear in deterministic order (SEND -> ATTACH priority 65 -> 60)
        assertEquals(
            listOf("pim.email.sendLocation", "pim.calendar.createEvent", "pim.todo.createFromLocation"),
            router.availableActions(loc).map { it.id },
        )

        // Non-location subjects do not match
        val tmpFile = Files.createTempFile("pim-loc-test", ".jpg").toFile()
        try {
            assertEquals(
                emptyList<String>(),
                router.availableActions(ActionSubject.FileManagerFile(tmpFile, allowModify = true)).map { it.id },
            )
        } finally {
            tmpFile.delete()
        }

        // 1. Email with no active draft -> starts new draft with subject + body and opens MailComposeScreen
        assertEquals(
            ActionResult.Handled,
            router.dispatch(loc, ActionVerb.SEND, ActionRecipient.EMAIL, postNotification = false),
        )
        assertEquals(MailComposeScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val draft = mailComposeRepo.draft.value
        assertNotNull(draft)
        assertEquals("42 Maple Grove Rd", draft!!.subject)
        assertTrue(draft.text.contains("42 Maple Grove Rd, Kanata, ON"))
        assertTrue(draft.text.contains("geo:45.318900,-75.915600"))
        assertNull(menu.sidePaneOverlay.value.ui)
        traverser.goBack()

        // 2. Email when a draft is ALREADY open -> prompts Append vs New and suspends;
        //    dismissing returns ActionResult.Cancelled without clobbering unsent text.
        mailComposeRepo.setText("Existing unsent message")
        val pendingSend = async {
            router.dispatch(loc, ActionVerb.SEND, ActionRecipient.EMAIL, postNotification = false)
        }
        yield()
        assertEquals("Existing unsent message", mailComposeRepo.draft.value?.text)
        assertNotNull(menu.sidePaneOverlay.value.ui)
        menu.closeSidePaneOverlay(true)
        assertTrue(pendingSend.await() is ActionResult.Cancelled)
        assertEquals("Existing unsent message", mailComposeRepo.draft.value?.text)

        // 3. Calendar -> opens CalendarEventEditScreen with NewPrefilledEvent(summary, location, description)
        assertEquals(
            ActionResult.Handled,
            router.dispatch(loc, ActionVerb.ATTACH, ActionRecipient.CALENDAR, postNotification = false),
        )
        assertEquals(CalendarEventEditScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val calParams = nav.mainContentScreen.value.incomingResult?.requestParameters
            as CalendarEventEditScreen.CreateCalendarEventEditScreenOpenMode.NewPrefilledEvent
        assertEquals("42 Maple Grove Rd", calParams.initialSummary)
        assertEquals("42 Maple Grove Rd, Kanata, ON", calParams.initialLocation)
        assertTrue(calParams.initialDescription.contains("45.31890, -75.91560"))
        traverser.goBack()

        // 4. Todo -> opens TodoItemEditorScreen with OpenMode.Prefilled(summary, description)
        assertEquals(
            ActionResult.Handled,
            router.dispatch(loc, ActionVerb.ATTACH, ActionRecipient.TODO, postNotification = false),
        )
        assertEquals(TodoItemEditorScreen::class.java, nav.mainContentScreen.value.node.thisClass)
        val todoParams = nav.mainContentScreen.value.incomingResult?.requestParameters
            as TodoItemEditorScreen.OpenMode.Prefilled
        assertEquals("42 Maple Grove Rd", todoParams.summary)
        assertTrue(todoParams.description.contains("42 Maple Grove Rd, Kanata, ON"))
        assertTrue(todoParams.description.contains("geo:45.318900,-75.915600"))
        traverser.goBack()

        // Formatter falls back to "Name (coords)" when address is omitted
        val noAddr = ActionSubject.LocationWithName(LatLng(51.1784, -115.5708), "Banff Overlook")
        assertEquals(
            "Banff Overlook (51.17840, -115.57080)",
            PimLocationFormatter.formatLocationField(noAddr, noAddr.location),
        )
    }
}
