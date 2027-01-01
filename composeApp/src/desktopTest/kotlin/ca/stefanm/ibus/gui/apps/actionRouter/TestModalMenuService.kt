@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyDispatchResult
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import java.awt.event.KeyEvent
import javax.inject.Provider

internal fun createTestModalMenuService(
    notificationHub: NotificationHub = NotificationHub(),
): ModalMenuService {
    val events = MutableSharedFlow<InputEvent>()
    lateinit var mainKnob: KnobListenerService
    lateinit var modalKnob: KnobListenerService
    val id = KnobListenerServiceIdentifier(
        main = Provider { mainKnob },
        mainAux = Provider { mainKnob },
        modal = Provider { modalKnob },
    )
    mainKnob = KnobListenerService(events, id, SilentLogger)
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
    return ModalMenuService(
        knobListenerServiceMain = mainKnob,
        knobListenerServiceModal = modalKnob,
        logger = SilentLogger,
        notificationHub = notificationHub,
        hardwareKeyboardRepository = noopKeyboard,
    )
}
