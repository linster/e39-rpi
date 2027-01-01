@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlin.time.ExperimentalTime::class)

package ca.stefanm.ibus.gui.menu.widgets.modalMenu

import androidx.compose.ui.unit.IntOffset
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyDispatchResult
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.event.KeyEvent
import javax.inject.Provider

/**
 * Verifies reactive, synchronous main-knob disabling in [ModalMenuService] (#82):
 * every interactive overlay takes the knob immediately on show (zero frame gap),
 * overlay swaps never flicker main back on, and passive side panes never touch main.
 */
internal class ModalMenuServiceKnobSyncTest {

    private data class Harness(
        val mainKnob: KnobListenerService,
        val mainAuxKnob: KnobListenerService,
        val modalKnob: KnobListenerService,
        val service: ModalMenuService,
    )

    private fun createHarness(): Harness {
        val events = MutableSharedFlow<InputEvent>()
        lateinit var mainKnob: KnobListenerService
        lateinit var mainAuxKnob: KnobListenerService
        lateinit var modalKnob: KnobListenerService
        val id = KnobListenerServiceIdentifier(
            main = Provider { mainKnob },
            mainAux = Provider { mainAuxKnob },
            modal = Provider { modalKnob },
        )
        mainKnob = KnobListenerService(events, id, SilentLogger)
        mainAuxKnob = KnobListenerService(events, id, SilentLogger)
        modalKnob = KnobListenerService(events, id, SilentLogger)

        val noopKeyboard = object : HardwareKeyboardRepository {
            override val modifierState = MutableStateFlow(KeyboardModifierState())
            override val lastKeyEvent = MutableStateFlow<HardwareKeyEvent?>(null)
            override val lastMappedInputEvent = MutableStateFlow<InputEvent?>(null)
            override val isPhysicalKeyboardConnected = MutableStateFlow(false)
            override fun currentMachineType() = MachineType.E39
            override fun isKeyboardOpen() = false
            override fun setModifiers(state: KeyboardModifierState) {}
            override fun toggleFn() {}
            override fun toggleSym() {}
            override fun toggleCapsLock() {}
            override fun clearModifiers() {}
            override fun dispatchKeyEvent(event: HardwareKeyEvent) = HardwareKeyDispatchResult(false)
            override suspend fun dispatchKeyEventSuspend(event: HardwareKeyEvent) = HardwareKeyDispatchResult(false)
            override fun handleAwtKeyEvent(event: KeyEvent, pressed: Boolean) = false
            override fun registerTextInputHandler(handler: (HardwareKeyEvent) -> Boolean): () -> Unit = {}
        }

        val service = ModalMenuService(
            knobListenerServiceMain = mainKnob,
            knobListenerServiceModal = modalKnob,
            logger = SilentLogger,
            notificationHub = NotificationHub(),
            hardwareKeyboardRepository = noopKeyboard,
        )
        return Harness(mainKnob, mainAuxKnob, modalKnob, service)
    }

    @Test
    fun everyInteractiveOverlayDisablesMainSynchronouslyWithoutComposition() {
        val (mainKnob, _, _, service) = createHarness()
        assertTrue(mainKnob.listenerEnabled.value)
        assertFalse(service.overlayTakesKnob.value)

        // 1. showModalMenu
        service.showModalMenu(
            dimensions = ModalMenuService.NormalModalMenuDimensions(IntOffset(0, 0), 200),
            menuData = ModalMenu(chipOrientation = ItemChipOrientation.W, items = emptyList()),
        )
        assertFalse("showModalMenu must disable main immediately", mainKnob.listenerEnabled.value)
        assertTrue(service.overlayTakesKnob.value)
        service.closeModalMenu()
        assertTrue(mainKnob.listenerEnabled.value)
        assertFalse(service.overlayTakesKnob.value)

        // 2. showKeyboard
        service.showKeyboard(Keyboard.KeyboardType.FULL, onTextEntered = {})
        assertFalse("showKeyboard must disable main immediately", mainKnob.listenerEnabled.value)
        service.closeModalMenu()
        assertTrue(mainKnob.listenerEnabled.value)

        // 3. showDayPicker
        service.showDayPicker(onDayPicked = {})
        assertFalse("showDayPicker must disable main immediately", mainKnob.listenerEnabled.value)
        service.closeModalMenu()
        assertTrue(mainKnob.listenerEnabled.value)

        // 4. showModalWaitDialog
        service.showModalWaitDialog(headerText = "Wait", autoCloseTimeout = null)
        assertFalse("showModalWaitDialog must disable main immediately", mainKnob.listenerEnabled.value)
        service.closeModalMenu()
        assertTrue(mainKnob.listenerEnabled.value)

        // 5. showIntSlider
        service.showIntSlider(initialValue = 10, validItems = 0..100, onCurrentValueChanged = {})
        assertFalse("showIntSlider must disable main immediately", mainKnob.listenerEnabled.value)
        service.closeModalMenu()
        assertTrue(mainKnob.listenerEnabled.value)

        // 6. showArbitraryToolbar
        service.showArbitraryToolbar(tag = "test") { _, _ -> }
        assertFalse("showArbitraryToolbar must disable main immediately", mainKnob.listenerEnabled.value)
        service.closeModalMenu()
        assertTrue(mainKnob.listenerEnabled.value)

        // 7. showSidePaneOverlay
        service.showSidePaneOverlay(darkenBackground = true) {}
        assertFalse("showSidePaneOverlay must disable main immediately", mainKnob.listenerEnabled.value)
        service.closeSidePaneOverlay(true)
        assertTrue(mainKnob.listenerEnabled.value)

        // 8. showSidePaneOverlayWithKnobListener
        service.showSidePaneOverlayWithKnobListener(darkenBackground = false) {}
        assertFalse("showSidePaneOverlayWithKnobListener must disable main immediately", mainKnob.listenerEnabled.value)
        service.closeSidePaneOverlay(true)
        assertTrue(mainKnob.listenerEnabled.value)
    }

    @Test
    fun overlappingAndReplacedOverlaysNeverFlickerMainBackOn() {
        val (mainKnob, _, _, service) = createHarness()
        val transitions = mutableListOf<Boolean>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val job = scope.launch { mainKnob.listenerEnabled.collect { transitions += it } }
        try {
            // Initial: [true]
            service.showSidePaneOverlay(darkenBackground = false) {}
            // Replace with another side pane
            service.showSidePaneOverlay(darkenBackground = true) {}
            // Open a modal on top of the side pane
            service.showKeyboard(Keyboard.KeyboardType.FULL, onTextEntered = {})
            // Close the modal while side pane is still open -> main MUST stay disabled
            service.closeModalMenu()
            assertFalse(mainKnob.listenerEnabled.value)
            assertTrue(service.overlayTakesKnob.value)

            // Finally close the side pane -> main re-enables once
            service.closeSidePaneOverlay(true)
            assertTrue(mainKnob.listenerEnabled.value)
            assertFalse(service.overlayTakesKnob.value)

            assertEquals(listOf(true, false, true), transitions)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun passiveSidePaneNeverDisablesOrClobbersMainListener() {
        val (mainKnob, _, _, service) = createHarness()

        // Normal screen with main enabled: passive side pane leaves main enabled
        assertTrue(service.showPassiveSidePaneOverlay("guidance") {})
        assertTrue(mainKnob.listenerEnabled.value)
        assertFalse(service.overlayTakesKnob.value)
        service.closeSidePaneOverlayIfTagged("guidance")
        assertTrue(mainKnob.listenerEnabled.value)

        // Screen using mainAux (main disabled by caller, e.g. PdfViewerScreen / ScreenTimeoutController):
        // passive side pane opening and closing must NOT re-enable main
        mainKnob.disableListener()
        assertFalse(mainKnob.listenerEnabled.value)
        assertTrue(service.showPassiveSidePaneOverlay("guidance") {})
        assertFalse(mainKnob.listenerEnabled.value)
        service.closeSidePaneOverlayIfTagged("guidance")
        assertFalse("closing passive side pane must not clobber caller's disabled main listener", mainKnob.listenerEnabled.value)
    }
}
