@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.security

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.ZoneOffset
import javax.inject.Provider

internal class SecuritySettingsTest {

    private class DummyRoot : NavigationNode<Nothing> {
        override val thisClass = DummyRoot::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @Test
    fun validateNewPinPairChecksFormatAndMatch() {
        assertNotNull(SecuritySettingsScreen.validateNewPinPair("12", "12"))
        assertNotNull(SecuritySettingsScreen.validateNewPinPair("12a4", "12a4"))
        assertEquals(
            "PIN entries did not match",
            SecuritySettingsScreen.validateNewPinPair("1234", "4321"),
        )
        assertNull(SecuritySettingsScreen.validateNewPinPair("1234", "1234"))
        assertNull(SecuritySettingsScreen.validateNewPinPair("00112233", "00112233"))
    }

    @Test
    fun formatAttemptRowFormatsTimestampInZoneWithSource() {
        val attempt = InvalidPinAttempt(
            timestampEpochMs = 1_700_000_000_000L, // 2023-11-14 22:13:20 UTC
            source = "LockCheckScreen",
        )
        assertEquals(
            "2023-11-14 22:13:20 — LockCheckScreen",
            PinAttemptHistoryScreen.formatAttemptRow(attempt, ZoneOffset.UTC),
        )
    }

    @Test
    fun securitySettingsTogglesAndPinLifecycleWorkEndToEnd() {
        val tmpDir = Files.createTempDirectory("security-settings-test").toFile()
        try {
            val config = Config { addSpec(E39Config) }
            val root = DummyRoot()
            val navigator = Navigator(root, SilentLogger)
            val traverser = NavigationNodeTraverser(
                Provider { navigator },
                Provider { setOf(root) },
                SilentLogger,
            )
            val hub = NotificationHub()
            val modal = createTestModalMenuService(hub)
            val manager = HmiLockManager(
                config = config,
                pinAttemptLogStore = PinAttemptLogStore(File(tmpDir, "attempts.json"), SilentLogger),
                navigationNodeTraverser = traverser,
                modalMenuService = modal,
                logger = SilentLogger,
            )

            assertFalse(manager.lockEnabled.value)
            assertFalse(manager.unlockOnCarUnlock.value)
            assertFalse(manager.hasPinConfigured.value)

            assertTrue(manager.setPin("4242").isSuccess)
            assertTrue(manager.hasPinConfigured.value)
            assertTrue(manager.verifyPin("4242", "SecuritySettingsScreen"))
            assertFalse(manager.verifyPin("1111", "SecuritySettingsScreen", timestampEpochMs = 1_000L))
            assertEquals(1, manager.pinAttemptLogStore.attempts.value.size)

            manager.setUnlockOnCarUnlock(true)
            assertTrue(manager.unlockOnCarUnlock.value)
            assertTrue(config[E39Config.SecurityConfig.unlockOnCarUnlock])

            manager.setLockEnabled(true)
            assertTrue(manager.lockEnabled.value)
            assertTrue(manager.isLocked.value)

            manager.clearPin()
            assertFalse(manager.hasPinConfigured.value)

            manager.setLockEnabled(false)
            assertFalse(manager.lockEnabled.value)
            assertFalse(manager.isLocked.value)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun securitySettingsAndAttemptHistoryRenderCleanlyAtE39AndCardputerResolutions() {
        val tmpDir = Files.createTempDirectory("security-settings-render").toFile()
        try {
            val config = Config { addSpec(E39Config) }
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
            val logStore = PinAttemptLogStore(File(tmpDir, "attempts.json"), SilentLogger).apply {
                recordAttempt("LockCheckScreen", timestampEpochMs = 1_700_000_000_000L)
                recordAttempt("SecuritySettingsScreen", timestampEpochMs = 1_700_000_060_000L)
            }
            val manager = HmiLockManager(
                config = config,
                pinAttemptLogStore = logStore,
                navigationNodeTraverser = traverser,
                modalMenuService = modal,
                logger = SilentLogger,
            )
            manager.setPin("1234").getOrThrow()

            val settingsScreen = SecuritySettingsScreen(traverser, knob, modal, hub, manager, SilentLogger)
            val historyScreen = PinAttemptHistoryScreen(traverser, knob, modal, hub, manager, SilentLogger)

            for ((w, h) in listOf(400 to 234, 320 to 170)) {
                for (screen in listOf(settingsScreen, historyScreen)) {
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
                            ?: error("Failed to encode PNG for ${screen.thisClass.simpleName}")
                    }
                    assertTrue(bytes.size > 512)
                }
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun shouldGateSettingsNeverLocksOutWhenNoUnlockMethodExists() {
        // Locked with a PIN -> gated on all platforms.
        assertTrue(
            SecuritySettingsScreen.shouldGateSettings(
                lockEnabled = true, isLocked = true, hasPin = true, isBmw = false, unlockOnCarUnlock = false,
            )
        )
        // Locked on BMW E39 with car-door unlock (even without a PIN) -> gated.
        assertTrue(
            SecuritySettingsScreen.shouldGateSettings(
                lockEnabled = true, isLocked = true, hasPin = false, isBmw = true, unlockOnCarUnlock = true,
            )
        )
        // Locked with NO PIN on non-BMW (e.g. Surface RT, CardputerZero) -> NOT gated (prevents lockout).
        assertFalse(
            SecuritySettingsScreen.shouldGateSettings(
                lockEnabled = true, isLocked = true, hasPin = false, isBmw = false, unlockOnCarUnlock = false,
            )
        )
        assertFalse(
            SecuritySettingsScreen.shouldGateSettings(
                lockEnabled = true, isLocked = true, hasPin = false, isBmw = false, unlockOnCarUnlock = true,
            )
        )
        // Locked with NO PIN and NO car-door unlock on BMW E39 -> NOT gated (prevents lockout).
        assertFalse(
            SecuritySettingsScreen.shouldGateSettings(
                lockEnabled = true, isLocked = true, hasPin = false, isBmw = true, unlockOnCarUnlock = false,
            )
        )
        // Unlocked or lock disabled -> NOT gated.
        assertFalse(
            SecuritySettingsScreen.shouldGateSettings(
                lockEnabled = true, isLocked = false, hasPin = true, isBmw = false, unlockOnCarUnlock = false,
            )
        )
        assertFalse(
            SecuritySettingsScreen.shouldGateSettings(
                lockEnabled = false, isLocked = true, hasPin = true, isBmw = false, unlockOnCarUnlock = false,
            )
        )
    }

    @Test
    fun hasUnlockMethodTracksPinAndBmwDoorUnlock() {
        val tmpDir = Files.createTempDirectory("security-unlock-method").toFile()
        try {
            val config = Config { addSpec(E39Config) }.apply {
                this[E39Config.CarPlatformConfigSpec._machineType] = MachineType.SURFACE_RT
            }
            val root = DummyRoot()
            val navigator = Navigator(root, SilentLogger)
            val traverser = NavigationNodeTraverser(
                Provider { navigator },
                Provider { setOf(root) },
                SilentLogger,
            )
            val manager = HmiLockManager(
                config = config,
                pinAttemptLogStore = PinAttemptLogStore(File(tmpDir, "attempts.json"), SilentLogger),
                navigationNodeTraverser = traverser,
                modalMenuService = createTestModalMenuService(),
                logger = SilentLogger,
            )

            // Surface RT with no PIN -> no unlock method even if unlockOnCarUnlock is toggled.
            assertFalse(manager.hasUnlockMethod())
            manager.setUnlockOnCarUnlock(true)
            assertFalse(manager.hasUnlockMethod())

            // Once a PIN is configured -> unlock method is available.
            assertTrue(manager.setPin("1234").isSuccess)
            assertTrue(manager.hasUnlockMethod())

            // Clearing the PIN removes the unlock method again.
            manager.clearPin()
            assertFalse(manager.hasUnlockMethod())

            // On E39 with unlockOnCarUnlock = true, car-door unlock counts as an unlock method.
            config[E39Config.CarPlatformConfigSpec._machineType] = MachineType.E39
            assertTrue(manager.hasUnlockMethod())
            manager.setUnlockOnCarUnlock(false)
            assertFalse(manager.hasUnlockMethod())
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
