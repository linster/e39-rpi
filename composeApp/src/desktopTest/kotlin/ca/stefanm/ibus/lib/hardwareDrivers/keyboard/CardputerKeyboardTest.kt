package ca.stefanm.ibus.lib.hardwareDrivers.keyboard

import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipIcon
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipTone
import ca.stefanm.ibus.lib.logging.StdOutLogger
import com.uchuhimo.konf.Config
import com.uchuhimo.konf.source.hocon
import com.uchuhimo.konf.source.hocon.toHocon
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class CardputerKeyboardTest {

    private fun makeRepo(
        machineType: () -> MachineType = { MachineType.CARDPUTER_ZERO },
        keyboardOpen: () -> Boolean = { false },
        initialBindings: CardputerKeyBindings = CardputerKeyBindings.DEFAULT,
    ): Triple<DefaultHardwareKeyboardRepository, CardputerKeyboardSettingsRepository, MutableList<InputEvent>> {
        val logger = StdOutLogger()
        var stored = initialBindings
        val settings = CardputerKeyboardSettingsRepository(
            readInitial = { stored },
            persist = { stored = it },
            logger = logger,
        )
        val emitted = mutableListOf<InputEvent>()
        val flow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 32)
        val repo = DefaultHardwareKeyboardRepository(
            settingsRepository = settings,
            inputEventsWriter = flow,
            machineTypeProvider = machineType,
            keyboardShowingProvider = keyboardOpen,
            logger = logger,
        )
        // Collect into list via replay-safe helper by reading tryEmit results via test collector or repo.lastMappedInputEvent.
        return Triple(repo, settings, emitted)
    }

    @Test
    fun defaultThumbKeysMapToKnobAndTrackEventsOnCardputerZero() {
        val (repo, _, _) = makeRepo()

        assertEquals(
            InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT),
            repo.dispatchKeyEvent(HardwareKeyEvent("1")).mappedInputEvent,
        )
        assertEquals(
            InputEvent.PrevTrack,
            repo.dispatchKeyEvent(HardwareKeyEvent("2")).mappedInputEvent,
        )
        assertEquals(
            InputEvent.NextTrack,
            repo.dispatchKeyEvent(HardwareKeyEvent("3")).mappedInputEvent,
        )
        assertEquals(
            InputEvent.NavKnobPressed,
            repo.dispatchKeyEvent(HardwareKeyEvent("9")).mappedInputEvent,
        )
        assertEquals(
            InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT),
            repo.dispatchKeyEvent(HardwareKeyEvent("0")).mappedInputEvent,
        )
        assertEquals(
            InputEvent.BMBTMenuPressed,
            repo.dispatchKeyEvent(HardwareKeyEvent("ESCAPE")).mappedInputEvent,
        )
        // Arrow + Enter navigation also active by default.
        assertEquals(
            InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT),
            repo.dispatchKeyEvent(HardwareKeyEvent("LEFT")).mappedInputEvent,
        )
        assertEquals(
            InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT),
            repo.dispatchKeyEvent(HardwareKeyEvent("RIGHT")).mappedInputEvent,
        )
        assertEquals(
            InputEvent.NavKnobPressed,
            repo.dispatchKeyEvent(HardwareKeyEvent("ENTER")).mappedInputEvent,
        )
        // Key releases do not trigger duplicate events.
        val release = repo.dispatchKeyEvent(HardwareKeyEvent("1", pressed = false))
        assertFalse(release.consumed)
        assertNull(release.mappedInputEvent)
    }

    @Test
    fun thumbKeysAreNotInterceptedWhenOnScreenKeyboardIsOpen() {
        var kbdOpen = true
        val (repo, _, _) = makeRepo(keyboardOpen = { kbdOpen })

        for (key in listOf("1", "2", "3", "9", "0", "ESCAPE", "LEFT", "RIGHT", "ENTER")) {
            val res = repo.dispatchKeyEvent(HardwareKeyEvent(key))
            assertFalse("key $key should not be intercepted while keyboard is open", res.consumed)
            assertNull(res.mappedInputEvent)
        }

        // Once keyboard closes, thumb keys resume immediately.
        kbdOpen = false
        val res = repo.dispatchKeyEvent(HardwareKeyEvent("9"))
        assertTrue(res.consumed)
        assertEquals(InputEvent.NavKnobPressed, res.mappedInputEvent)
    }

    @Test
    fun thumbKeysAreIgnoredOnNonCardputerMachines() {
        for (mt in listOf(MachineType.E39, MachineType.VOLVO_P2)) {
            val (repo, _, _) = makeRepo(machineType = { mt })
            for (key in listOf("1", "2", "3", "9", "0", "ESCAPE")) {
                val res = repo.dispatchKeyEvent(HardwareKeyEvent(key))
                assertFalse("$mt should not map $key", res.consumed)
                assertNull(res.mappedInputEvent)
            }
        }
    }

    @Test
    fun customBindingsAndConfigPersistenceRoundTrip() {
        val (repo, settings, _) = makeRepo()

        settings.setKey(CardputerKeyAction.KNOB_LEFT, "q")
        settings.setKey(CardputerKeyAction.PREV_TRACK, "NONE")
        settings.setArrowNavigationEnabled(false)

        assertFalse(repo.dispatchKeyEvent(HardwareKeyEvent("1")).consumed)
        assertFalse(repo.dispatchKeyEvent(HardwareKeyEvent("2")).consumed)
        assertFalse(repo.dispatchKeyEvent(HardwareKeyEvent("LEFT")).consumed)
        assertEquals(
            InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT),
            repo.dispatchKeyEvent(HardwareKeyEvent("Q")).mappedInputEvent,
        )

        // Reset restores 1/2/3/9/0 defaults.
        settings.resetToDefaults()
        assertEquals(CardputerKeyBindings.DEFAULT, settings.bindings.value)

        // Konf HOCON round-trip.
        val file = File(Files.createTempDirectory("cp0-kbd").toFile(), "config.conf")
        val cfg = Config { addSpec(E39Config) }.from.hocon.string(
            """
            e39Config.cardputerKeyboardConfig {
              knobLeftKey = "Q"
              prevTrackKey = "W"
              nextTrackKey = "E"
              knobPressKey = "O"
              knobRightKey = "P"
              menuKey = "TAB"
              arrowNavigationEnabled = false
            }
            """.trimIndent()
        )
        cfg.toHocon.toFile(file)
        val reloaded = Config { addSpec(E39Config) }.from.hocon.file(file)
        assertEquals("Q", reloaded[E39Config.CardputerKeyboardConfig.knobLeftKey])
        assertEquals("W", reloaded[E39Config.CardputerKeyboardConfig.prevTrackKey])
        assertEquals("E", reloaded[E39Config.CardputerKeyboardConfig.nextTrackKey])
        assertEquals("O", reloaded[E39Config.CardputerKeyboardConfig.knobPressKey])
        assertEquals("P", reloaded[E39Config.CardputerKeyboardConfig.knobRightKey])
        assertEquals("TAB", reloaded[E39Config.CardputerKeyboardConfig.menuKey])
        assertFalse(reloaded[E39Config.CardputerKeyboardConfig.arrowNavigationEnabled])
    }

    @Test
    fun modifierLayersAndBottomBarChipProvider() = runTest(UnconfinedTestDispatcher()) {
        val (repo, _, _) = makeRepo()
        val provider = KeyboardModifierStatusChipProvider(repo, backgroundScope)

        assertTrue(provider.supportedOn(MachineType.CARDPUTER_ZERO))
        assertTrue(provider.supportedOn(MachineType.SURFACE_RT))
        assertFalse(provider.supportedOn(MachineType.E39))
        assertFalse(provider.supportedOn(MachineType.VOLVO_P2))

        // Idle: no chip shown.
        assertNull(provider.chip.value)

        // Press FN -> ACCENT chip "FN".
        repo.dispatchKeyEvent(HardwareKeyEvent("FN"))
        assertEquals("FN", provider.chip.value?.label)
        assertEquals(StatusChipIcon.KEYBOARD, provider.chip.value?.icon)
        assertEquals(StatusChipTone.ACCENT, provider.chip.value?.tone)

        // Press CAPS_LOCK while FN is active -> "FN+CAPS".
        repo.dispatchKeyEvent(HardwareKeyEvent("CAPS_LOCK"))
        assertEquals("FN+CAPS", provider.chip.value?.label)

        // Press SYM -> switches layer from FN to SYM -> "SYM+CAPS".
        repo.dispatchKeyEvent(HardwareKeyEvent("SYM"))
        assertEquals("SYM+CAPS", provider.chip.value?.label)

        // Hardware FSM release of SYM clears SYM while preserving CAPS.
        repo.dispatchKeyEvent(HardwareKeyEvent("SYM", pressed = false))
        assertEquals("CAPS", provider.chip.value?.label)

        // Clear -> chip hidden again.
        repo.clearModifiers()
        assertNull(provider.chip.value)
    }

    @Test
    fun awtX11F13AndF14KeysymMappingsDriveFnAndSymBadges() = runTest(UnconfinedTestDispatcher()) {
        val (repo, _, _) = makeRepo()
        val provider = KeyboardModifierStatusChipProvider(repo, backgroundScope)
        val dummy = object : java.awt.Component() {}

        fun awtKey(id: Int, vk: Int) = java.awt.event.KeyEvent(
            dummy, id, 0L, 0, vk, java.awt.event.KeyEvent.CHAR_UNDEFINED
        )

        // OpenJDK on Linux/X11 maps XK_F14 -> VK_UNDO (SYM) and XK_F13 -> VK_PROPS (FN).
        assertTrue(repo.handleAwtKeyEvent(awtKey(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.VK_UNDO), pressed = true))
        assertEquals("SYM", provider.chip.value?.label)
        assertTrue(repo.handleAwtKeyEvent(awtKey(java.awt.event.KeyEvent.KEY_RELEASED, java.awt.event.KeyEvent.VK_UNDO), pressed = false))
        assertNull(provider.chip.value)

        assertTrue(repo.handleAwtKeyEvent(awtKey(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.VK_PROPS), pressed = true))
        assertEquals("FN", provider.chip.value?.label)
        assertTrue(repo.handleAwtKeyEvent(awtKey(java.awt.event.KeyEvent.KEY_RELEASED, java.awt.event.KeyEvent.VK_PROPS), pressed = false))
        assertNull(provider.chip.value)
    }
}
