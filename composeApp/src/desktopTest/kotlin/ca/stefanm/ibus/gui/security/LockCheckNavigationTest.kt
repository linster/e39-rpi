@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.security

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.docs.MailScreenDocPartition
import ca.stefanm.ibus.gui.docs.MainMenusScreenDocPartition
import ca.stefanm.ibus.gui.menu.EmptyMenu
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.uchuhimo.konf.Config
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.inject.Provider

internal class LockCheckNavigationTest {

    @MainMenusScreenDocPartition
    private class DummyRoot : NavigationNode<Nothing> {
        override val thisClass = DummyRoot::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @MainMenusScreenDocPartition
    private class DummyMainMenu : NavigationNode<Nothing> {
        override val thisClass = DummyMainMenu::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @MainMenusScreenDocPartition
    private class DummyLockCheck : NavigationNode<Nothing> {
        override val thisClass = DummyLockCheck::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @MailScreenDocPartition
    private class DummyMail : NavigationNode<Nothing> {
        override val thisClass = DummyMail::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @Test
    fun emptyMenuStartupDestinationRespectsOobeLockAndTestBypass() {
        assertEquals(
            EmptyMenu.StartupDestination.OOBE,
            EmptyMenu.resolveStartupDestination(oobeCompleted = false, requiresBootLockCheck = true),
        )
        assertEquals(
            EmptyMenu.StartupDestination.OOBE,
            EmptyMenu.resolveStartupDestination(oobeCompleted = false, requiresBootLockCheck = false),
        )
        assertEquals(
            EmptyMenu.StartupDestination.LOCK_CHECK,
            EmptyMenu.resolveStartupDestination(oobeCompleted = true, requiresBootLockCheck = true),
        )
        assertEquals(
            EmptyMenu.StartupDestination.MAIN_MENU,
            EmptyMenu.resolveStartupDestination(oobeCompleted = true, requiresBootLockCheck = false),
        )
    }

    @Test
    fun completeUnlockNavigationResumesPendingDestinationWithoutLeavingLockScreenOnBackStack() {
        val tmpDir = Files.createTempDirectory("lock-check-nav").toFile()
        try {
            val config = Config { addSpec(E39Config) }.apply {
                this[E39Config.SecurityConfig.lockEnabled] = true
            }
            val root = DummyRoot()
            val mainMenu = DummyMainMenu()
            val lockCheck = DummyLockCheck()
            val mail = DummyMail()
            val navigator = Navigator(root, SilentLogger)
            val traverser = NavigationNodeTraverser(
                Provider { navigator },
                Provider { setOf(root, mainMenu, lockCheck, mail) },
                SilentLogger,
            )
            val manager = HmiLockManager(
                config = config,
                pinAttemptLogStore = PinAttemptLogStore(File(tmpDir, "attempts.json"), SilentLogger),
                navigationNodeTraverser = traverser,
                modalMenuService = createTestModalMenuService(),
                logger = SilentLogger,
            )
            manager.setPin("2580").getOrThrow()
            manager.attachNavigationGate(DummyLockCheck::class.java)

            // Boot launch -> LockCheckScreen -> Continue Locked -> MainMenu
            traverser.navigateToNode(DummyLockCheck::class.java)
            traverser.navigateToNode(DummyMainMenu::class.java)
            assertEquals(DummyMainMenu::class.java, navigator.mainContentScreen.value.node.thisClass)
            assertTrue(manager.isLocked.value)

            // Trying to open Mail while locked redirects to LockCheckScreen with pending destination
            traverser.navigateToNodeWithParameters(DummyMail::class.java, "inbox-9")
            assertEquals(DummyLockCheck::class.java, navigator.mainContentScreen.value.node.thisClass)
            val pending = navigator.mainContentScreen.value.incomingResult?.requestParameters as PendingLockedNavigation
            assertEquals(DummyMail::class.java, pending.targetNodeClass)
            assertEquals("inbox-9", pending.parameters)

            // Unlocking resumes Mail with original params, and pressing Go Back returns to MainMenu (not LockCheckScreen)
            assertTrue(manager.unlockWithPin("2580"))
            assertFalse(manager.isLocked.value)
            LockCheckScreen.completeUnlockNavigation(traverser, pending, defaultHome = DummyMainMenu::class.java)

            assertEquals(DummyMail::class.java, navigator.mainContentScreen.value.node.thisClass)
            assertEquals("inbox-9", navigator.mainContentScreen.value.incomingResult?.requestParameters)

            traverser.goBack()
            assertEquals(DummyMainMenu::class.java, navigator.mainContentScreen.value.node.thisClass)

            // Boot-launch unlock (pending == null) navigates directly to MainMenu
            manager.lockNow()
            traverser.navigateToNode(DummyLockCheck::class.java)
            assertTrue(manager.unlockWithPin("2580"))
            LockCheckScreen.completeUnlockNavigation(traverser, pending = null, defaultHome = DummyMainMenu::class.java)
            assertEquals(DummyMainMenu::class.java, navigator.mainContentScreen.value.node.thisClass)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
