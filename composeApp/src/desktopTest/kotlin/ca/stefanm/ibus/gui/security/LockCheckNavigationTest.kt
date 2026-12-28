@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.security

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.docs.MailScreenDocPartition
import ca.stefanm.ibus.gui.docs.MainMenusScreenDocPartition
import ca.stefanm.ibus.gui.menu.EmptyMenu
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.uchuhimo.konf.Config
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.EncodedImageFormat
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
    fun lockArtMatchesLockAndErrorState() {
        assertEquals(
            LockCheckScreen.LockArtState.LOCKED,
            LockCheckScreen.resolveLockArt(isLocked = true, hasError = false, hasPin = true, isBmw = false),
        )
        assertEquals(
            LockCheckScreen.LockArtState.LOCKED,
            LockCheckScreen.resolveLockArt(isLocked = true, hasError = false, hasPin = false, isBmw = true),
        )
        assertEquals(
            LockCheckScreen.LockArtState.NO_PIN,
            LockCheckScreen.resolveLockArt(isLocked = true, hasError = false, hasPin = false, isBmw = false),
        )
        assertEquals(
            LockCheckScreen.LockArtState.DENIED,
            LockCheckScreen.resolveLockArt(isLocked = true, hasError = true, hasPin = true, isBmw = false),
        )
        assertEquals(
            LockCheckScreen.LockArtState.UNLOCKED,
            LockCheckScreen.resolveLockArt(isLocked = false, hasError = false, hasPin = true, isBmw = false),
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

    @Test
    fun lockCheckScreenRendersAtE39AndCardputerResolutions() {
        val tmpDir = Files.createTempDirectory("lock-check-render").toFile()
        try {
            val config = Config { addSpec(E39Config) }.apply {
                this[E39Config.SecurityConfig.lockEnabled] = true
            }
            val root = DummyRoot()
            val navigator = Navigator(root, SilentLogger)
            val traverser = NavigationNodeTraverser(
                Provider { navigator },
                Provider { setOf(root) },
                SilentLogger,
            )
            lateinit var knob: KnobListenerService
            val id = KnobListenerServiceIdentifier(Provider { knob }, Provider { knob }, Provider { knob })
            knob = KnobListenerService(MutableSharedFlow(), id, SilentLogger)
            val hub = NotificationHub()
            val modal = createTestModalMenuService(hub)
            val manager = HmiLockManager(
                config = config,
                pinAttemptLogStore = PinAttemptLogStore(File(tmpDir, "attempts.json"), SilentLogger),
                navigationNodeTraverser = traverser,
                modalMenuService = modal,
                logger = SilentLogger,
            )
            manager.setPin("1234").getOrThrow()

            val screen = LockCheckScreen(
                navigationNodeTraverser = traverser,
                knobListenerServiceMain = knob,
                modalMenuService = modal,
                notificationHub = hub,
                hmiLockManager = manager,
                logger = SilentLogger,
            )

            val outDir = (System.getenv("LOCKSCREEN_RENDER_OUT_DIR") ?: System.getProperty("lockscreen.render.outDir"))
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it).apply { mkdirs() } }
            for ((label, dims) in listOf("e39" to (400 to 234), "cardputer" to (320 to 170))) {
                val (w, h) = dims
                val bytes = ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) {
                    CompositionLocalProvider(
                        ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                        MenuWindow.MenuWindowKnobListener provides knob,
                    ) {
                        screen.provideMainContent()(null)
                    }
                }.use { scene ->
                    scene.render()
                    scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                        ?: error("Failed to encode LockCheckScreen PNG for $label")
                }
                assertTrue("PNG for $label should be non-empty", bytes.size > 512)
                outDir?.resolve("lockcheck-$label.png")?.writeBytes(bytes)
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
