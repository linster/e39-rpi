package ca.stefanm.ibus.gui.menu.navigator

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.chat.screens.ChatAppHomeScreen
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.ChatRoomScreen
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.docs.MailScreenDocPartition
import ca.stefanm.ibus.gui.docs.MainMenusScreenDocPartition
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.docs.SENSITIVE_SCREEN_PARTITION
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.generalSettings.SettingsRootMenu
import ca.stefanm.ibus.gui.map.guidance.setupScreens.GuidanceSetupScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.places.PlacesListScreen
import ca.stefanm.ibus.gui.map.places.PlacesNearbyScreen
import ca.stefanm.ibus.gui.map.poi.PoiManagerScreen
import ca.stefanm.ibus.gui.menu.BMWMainMenu
import ca.stefanm.ibus.gui.pim.accounts.views.PimAccountsScreen
import ca.stefanm.ibus.gui.pim.calendar.CalendarScreen
import ca.stefanm.ibus.gui.pim.contacts.views.ContactsScreen
import ca.stefanm.ibus.gui.pim.email.views.MailScreen
import ca.stefanm.ibus.lib.logging.SilentLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class NavigatorPartitionTest {

    @MainMenusScreenDocPartition
    private class TestRootNode : NavigationNode<Nothing> {
        override val thisClass = TestRootNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @SettingsScreenDocPartition
    private class TestSettingsNode : NavigationNode<Nothing> {
        override val thisClass = TestSettingsNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @AppsScreenDocPartition
    private class TestViewerNode : NavigationNode<Nothing> {
        override val thisClass = TestViewerNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @MailScreenDocPartition
    private class TestMailNode : NavigationNode<Nothing> {
        override val thisClass = TestMailNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @MatrixChatScreenDocPartition
    private class TestChatNode : NavigationNode<Nothing> {
        override val thisClass = TestChatNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    private class TestLockCheckNode : NavigationNode<Nothing> {
        override val thisClass = TestLockCheckNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @Test
    fun resolvesDirectAndTransitivePartitionsOnRealScreens() {
        // PIM hierarchy: Mail/Calendar/Contacts -> PIM -> Sensitive -> allPartitions
        assertTrue(ScreenPartitionResolver.isSensitive(MailScreen::class.java))
        assertTrue(ScreenPartitionResolver.isSensitive(CalendarScreen::class.java))
        assertTrue(ScreenPartitionResolver.isSensitive(ContactsScreen::class.java))
        assertTrue(ScreenPartitionResolver.isSensitive(PimAccountsScreen::class.java))
        assertEquals(
            setOf("Mail", "PIM", SENSITIVE_SCREEN_PARTITION, "allPartitions"),
            ScreenPartitionResolver.partitionsOf(MailScreen::class.java),
        )

        // Matrix chat
        assertTrue(ScreenPartitionResolver.isSensitive(ChatAppHomeScreen::class.java))
        assertTrue(ScreenPartitionResolver.isSensitive(ChatRoomScreen::class.java))

        // POIs, saved places, and guidance
        assertTrue(ScreenPartitionResolver.isSensitive(PoiManagerScreen::class.java))
        assertTrue(ScreenPartitionResolver.isSensitive(PlacesListScreen::class.java))
        assertTrue(ScreenPartitionResolver.isSensitive(PlacesNearbyScreen::class.java))
        assertTrue(ScreenPartitionResolver.isSensitive(GuidanceSetupScreen::class.java))

        // Non-sensitive screens stay outside Sensitive
        assertFalse(ScreenPartitionResolver.isSensitive(BMWMainMenu::class.java))
        assertFalse(ScreenPartitionResolver.isSensitive(SettingsRootMenu::class.java))
        assertFalse(ScreenPartitionResolver.isSensitive(MapScreen::class.java))
    }

    @Test
    fun currentPartitionsTracksScreenChangesAcrossNavigationAndBack() {
        val root = TestRootNode()
        val settings = TestSettingsNode()
        val mail = TestMailNode()
        val navigator = Navigator(root, SilentLogger)

        assertEquals(setOf("MainMenus", "allPartitions"), navigator.currentPartitions.value)

        navigator.navigateToNode(settings)
        assertTrue("Settings" in navigator.currentPartitions.value)
        assertFalse(SENSITIVE_SCREEN_PARTITION in navigator.currentPartitions.value)

        navigator.navigateToNode(mail)
        assertTrue("Mail" in navigator.currentPartitions.value)
        assertTrue("PIM" in navigator.currentPartitions.value)
        assertTrue(SENSITIVE_SCREEN_PARTITION in navigator.currentPartitions.value)

        navigator.goBack()
        assertEquals(settings, navigator.mainContentScreen.value.node)
        assertFalse(SENSITIVE_SCREEN_PARTITION in navigator.currentPartitions.value)

        navigator.navigateToRoot()
        assertEquals(root, navigator.mainContentScreen.value.node)
        assertTrue("MainMenus" in navigator.currentPartitions.value)
    }

    @Test
    fun navigationGateRedirectsSensitiveDestinationsWithParameters() {
        val root = TestRootNode()
        val settings = TestSettingsNode()
        val mail = TestMailNode()
        val lockCheck = TestLockCheckNode()
        val navigator = Navigator(root, SilentLogger)

        data class PendingTarget(val nodeClass: Class<out NavigationNode<*>>, val params: Any?)

        navigator.setNavigationGate { targetNode, parameters, targetPartitions ->
            if (SENSITIVE_SCREEN_PARTITION in targetPartitions) {
                Navigator.NavigationDecision.Redirect(
                    targetNode = lockCheck,
                    parameters = PendingTarget(targetNode.thisClass, parameters),
                )
            } else {
                Navigator.NavigationDecision.Allow
            }
        }

        // Non-sensitive screen passes through
        navigator.navigateToNode(settings)
        assertEquals(settings, navigator.mainContentScreen.value.node)

        // Sensitive screen with parameters redirects to LockCheckNode with pending destination preserved
        navigator.navigateToNodeWithParameters(mail, "inbox-42")
        assertEquals(lockCheck, navigator.mainContentScreen.value.node)
        assertEquals(
            PendingTarget(TestMailNode::class.java, "inbox-42"),
            navigator.mainContentScreen.value.incomingResult?.requestParameters,
        )

        // Removing the gate lets navigation proceed directly
        navigator.setNavigationGate(null)
        navigator.navigateToNodeWithParameters(mail, "inbox-42")
        assertEquals(mail, navigator.mainContentScreen.value.node)
        assertEquals("inbox-42", navigator.mainContentScreen.value.incomingResult?.requestParameters)
    }

    @Test
    fun evictPartitionPopsCurrentAndBuriedSensitiveScreensFromBackStack() {
        val root = TestRootNode()
        val settings = TestSettingsNode()
        val mail = TestMailNode()
        val chat = TestChatNode()
        val viewer = TestViewerNode()
        val navigator = Navigator(root, SilentLogger)

        // Case 1: Active sensitive stack -> root -> settings -> mail -> chat
        navigator.navigateToNode(settings)
        navigator.navigateToNode(mail)
        navigator.navigateToNode(chat)

        assertTrue(navigator.evictPartition(SENSITIVE_SCREEN_PARTITION))
        assertEquals(settings, navigator.mainContentScreen.value.node)
        assertFalse(SENSITIVE_SCREEN_PARTITION in navigator.currentPartitions.value)

        // Going back must never reveal mail or chat
        navigator.goBack()
        assertEquals(root, navigator.mainContentScreen.value.node)

        // Case 2: Sensitive screen buried under a non-sensitive viewer (root -> settings -> mail -> viewer)
        navigator.navigateToNode(settings)
        navigator.navigateToNode(mail)
        navigator.navigateToNode(viewer)

        assertTrue(navigator.evictPartition(SENSITIVE_SCREEN_PARTITION))
        assertEquals(viewer, navigator.mainContentScreen.value.node)
        navigator.goBack()
        assertEquals(settings, navigator.mainContentScreen.value.node)

        // Case 3: No sensitive screens present -> returns false, no change
        assertFalse(navigator.evictPartition(SENSITIVE_SCREEN_PARTITION))
        assertEquals(settings, navigator.mainContentScreen.value.node)
    }
}
