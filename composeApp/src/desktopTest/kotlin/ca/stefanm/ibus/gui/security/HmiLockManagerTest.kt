@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.security

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.docs.MailScreenDocPartition
import ca.stefanm.ibus.gui.docs.MainMenusScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.uchuhimo.konf.Config
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.inject.Provider

internal class HmiLockManagerTest {

    @MainMenusScreenDocPartition
    private class RootNode : NavigationNode<Nothing> {
        override val thisClass = RootNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @SettingsScreenDocPartition
    private class SettingsNode : NavigationNode<Nothing> {
        override val thisClass = SettingsNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @MailScreenDocPartition
    private class MailNode : NavigationNode<Nothing> {
        override val thisClass = MailNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    private class LockCheckNode : NavigationNode<Nothing> {
        override val thisClass = LockCheckNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    private data class Harness(
        val config: Config,
        val attemptFile: File,
        val navigator: Navigator,
        val traverser: NavigationNodeTraverser,
        val modalMenuService: ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService,
        val root: RootNode,
        val settings: SettingsNode,
        val mail: MailNode,
        val lockCheck: LockCheckNode,
        val manager: HmiLockManager,
    )

    private fun buildHarness(
        tmpDir: File,
        lockEnabled: Boolean = false,
        skipLockCheck: Boolean = false,
        unlockOnCarUnlock: Boolean = false,
    ): Harness {
        val config = Config { addSpec(E39Config) }
        config[E39Config.SecurityConfig.lockEnabled] = lockEnabled
        config[E39Config.SecurityConfig.skipLockCheck] = skipLockCheck
        config[E39Config.SecurityConfig.unlockOnCarUnlock] = unlockOnCarUnlock

        val root = RootNode()
        val settings = SettingsNode()
        val mail = MailNode()
        val lockCheck = LockCheckNode()
        val navigator = Navigator(root, SilentLogger)
        val traverser = NavigationNodeTraverser(
            Provider { navigator },
            Provider { setOf(root, settings, mail, lockCheck) },
            SilentLogger,
        )
        val modal = createTestModalMenuService()
        val attemptFile = File(tmpDir, "security/pin-attempts.json")
        val logStore = PinAttemptLogStore(attemptFile, SilentLogger)
        val manager = HmiLockManager(
            config = config,
            pinAttemptLogStore = logStore,
            navigationNodeTraverser = traverser,
            modalMenuService = modal,
            logger = SilentLogger,
        )
        manager.attachNavigationGate(LockCheckNode::class.java)
        return Harness(config, attemptFile, navigator, traverser, modal, root, settings, mail, lockCheck, manager)
    }

    @Test
    fun pinHasherValidatesFormatSaltsAndVerifies() {
        assertNotNull(PinHasher.validatePinFormat("123"))
        assertNotNull(PinHasher.validatePinFormat("1234567890123"))
        assertNotNull(PinHasher.validatePinFormat("12a4"))
        assertNull(PinHasher.validatePinFormat("1234"))
        assertNull(PinHasher.validatePinFormat("004219"))

        val first = PinHasher.hash("2468")
        val second = PinHasher.hash("2468")
        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.hashBase64, second.hashBase64)
        assertFalse(first.hashBase64.contains("2468"))

        assertTrue(PinHasher.verify("2468", first.saltBase64, first.hashBase64))
        assertTrue(PinHasher.verify("2468", second.saltBase64, second.hashBase64))
        assertFalse(PinHasher.verify("2469", first.saltBase64, first.hashBase64))
        assertFalse(PinHasher.verify("", first.saltBase64, first.hashBase64))
        assertFalse(PinHasher.verify("2468", "not-base64!!!", first.hashBase64))
    }

    @Test
    fun pinAttemptLogStorePersistsNewestFirstAndClears() {
        val tmpDir = Files.createTempDirectory("pin-attempts-test").toFile()
        try {
            val file = File(tmpDir, "security/pin-attempts.json")
            val store = PinAttemptLogStore(file, SilentLogger)
            assertTrue(store.attempts.value.isEmpty())

            store.recordAttempt("LockCheckScreen", timestampEpochMs = 1_000L)
            store.recordAttempt("SecuritySettingsScreen", timestampEpochMs = 2_000L)
            assertEquals(
                listOf(
                    InvalidPinAttempt(2_000L, "SecuritySettingsScreen"),
                    InvalidPinAttempt(1_000L, "LockCheckScreen"),
                ),
                store.attempts.value,
            )

            // Reload from disk (simulating HMI restart)
            val reloaded = PinAttemptLogStore(file, SilentLogger)
            assertEquals(store.attempts.value, reloaded.attempts.value)

            reloaded.clear()
            assertTrue(reloaded.attempts.value.isEmpty())
            assertTrue(PinAttemptLogStore(file, SilentLogger).attempts.value.isEmpty())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun lockStartsLockedAcrossRestartsAndSkipLockCheckBypassesGating() {
        val tmpDir = Files.createTempDirectory("hmi-lock-boot").toFile()
        try {
            val h = buildHarness(tmpDir, lockEnabled = true)
            assertTrue(h.manager.isLocked.value)
            assertTrue(h.manager.requiresBootLockCheck())
            assertTrue(h.manager.shouldGateSensitiveScreens())

            assertTrue(h.manager.setPin("1357").isSuccess)
            assertTrue(h.manager.hasPinConfigured.value)
            assertFalse(h.config[E39Config.SecurityConfig.pinHash].contains("1357"))

            // Unlock in memory
            assertTrue(h.manager.unlockWithPin("1357"))
            assertFalse(h.manager.isLocked.value)

            // Simulate an unclean Pi power pull -> new HmiLockManager built from same persisted config boots LOCKED
            val afterPowerPull = HmiLockManager(
                config = h.config,
                pinAttemptLogStore = PinAttemptLogStore(h.attemptFile, SilentLogger),
                navigationNodeTraverser = h.traverser,
                modalMenuService = h.modalMenuService,
                logger = SilentLogger,
            )
            assertTrue(afterPowerPull.isLocked.value)
            assertTrue(afterPowerPull.requiresBootLockCheck())

            // UI test bypass flag skips lock check and gating while lockEnabled stays true
            val bypassed = buildHarness(tmpDir, lockEnabled = true, skipLockCheck = true)
            assertTrue(bypassed.manager.lockEnabled.value)
            assertFalse(bypassed.manager.isLocked.value)
            assertFalse(bypassed.manager.requiresBootLockCheck())
            assertFalse(bypassed.manager.shouldGateSensitiveScreens())
            bypassed.traverser.navigateToNode(MailNode::class.java)
            assertEquals(MailNode::class.java, bypassed.navigator.mainContentScreen.value.node.thisClass)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun gatesSensitiveScreensLogsInvalidAttemptsAndEvictsOnLockNow() {
        val tmpDir = Files.createTempDirectory("hmi-lock-gate").toFile()
        try {
            val h = buildHarness(tmpDir, lockEnabled = true, unlockOnCarUnlock = false)
            h.manager.setPin("9988").getOrThrow()

            // Non-sensitive screen navigates freely while locked
            h.traverser.navigateToNode(SettingsNode::class.java)
            assertEquals(SettingsNode::class.java, h.navigator.mainContentScreen.value.node.thisClass)

            // Sensitive screen redirects to LockCheckNode with PendingLockedNavigation
            h.traverser.navigateToNodeWithParameters(MailNode::class.java, "folder-inbox")
            assertEquals(LockCheckNode::class.java, h.navigator.mainContentScreen.value.node.thisClass)
            assertEquals(
                PendingLockedNavigation(MailNode::class.java, "folder-inbox"),
                h.navigator.mainContentScreen.value.incomingResult?.requestParameters,
            )

            // Wrong PIN fails and records attempt
            assertFalse(h.manager.unlockWithPin("0000", attemptSource = "LockCheckScreen", timestampEpochMs = 5_000L))
            assertTrue(h.manager.isLocked.value)
            assertEquals(1, h.manager.pinAttemptLogStore.attempts.value.size)
            assertEquals(5_000L, h.manager.pinAttemptLogStore.attempts.value.single().timestampEpochMs)
            assertFalse(h.attemptFile.readText().contains("0000"))

            // Car door unlock does nothing when unlockOnCarUnlock is false
            assertFalse(h.manager.unlockFromCarDoor())
            assertTrue(h.manager.isLocked.value)

            // Correct PIN unlocks and lets sensitive navigation through
            assertTrue(h.manager.unlockWithPin("9988"))
            assertFalse(h.manager.isLocked.value)
            h.traverser.navigateToNode(MailNode::class.java)
            assertEquals(MailNode::class.java, h.navigator.mainContentScreen.value.node.thisClass)

            // Open a side pane on the sensitive screen, then lockNow()
            h.modalMenuService.showSidePaneOverlay(darkenBackground = true) {}
            assertNotNull(h.modalMenuService.sidePaneOverlay.value.ui)

            h.manager.lockNow()
            assertTrue(h.manager.isLocked.value)
            assertNull(h.modalMenuService.sidePaneOverlay.value.ui)
            // Evicted MailNode back to the nearest non-sensitive screen (LockCheckNode / SettingsNode)
            assertNotEquals(MailNode::class.java, h.navigator.mainContentScreen.value.node.thisClass)

            // Enabling unlockOnCarUnlock lets BMW door unlock transition locked -> unlocked
            h.manager.setUnlockOnCarUnlock(true)
            assertTrue(h.manager.unlockFromCarDoor())
            assertFalse(h.manager.isLocked.value)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
