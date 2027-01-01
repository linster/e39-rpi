package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyDispatchResult
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.inject.Provider

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class SurfaceRtKeyboardPaneTest {

    private class FakeDetachableKeyboardRepo(
        private val machineType: MachineType,
        initiallyConnected: Boolean,
    ) : HardwareKeyboardRepository {
        override val modifierState = MutableStateFlow(KeyboardModifierState())
        override val lastKeyEvent = MutableStateFlow<HardwareKeyEvent?>(null)
        override val lastMappedInputEvent = MutableStateFlow<InputEvent?>(null)
        val connectedFlow = MutableStateFlow(initiallyConnected)
        override val isPhysicalKeyboardConnected: StateFlow<Boolean> = connectedFlow

        private var textHandler: ((HardwareKeyEvent) -> Boolean)? = null

        override fun currentMachineType(): MachineType = machineType
        override fun isKeyboardOpen(): Boolean = textHandler != null
        override fun setModifiers(state: KeyboardModifierState) { modifierState.value = state }
        override fun toggleFn() {}
        override fun toggleSym() {}
        override fun toggleCapsLock() {}
        override fun clearModifiers() { modifierState.value = KeyboardModifierState() }
        override fun handleAwtKeyEvent(event: java.awt.event.KeyEvent, pressed: Boolean): Boolean = false

        override fun registerTextInputHandler(handler: (HardwareKeyEvent) -> Boolean): () -> Unit {
            textHandler = handler
            return { if (textHandler === handler) textHandler = null }
        }

        override fun dispatchKeyEvent(event: HardwareKeyEvent): HardwareKeyDispatchResult {
            val handled = textHandler?.invoke(event) ?: false
            return HardwareKeyDispatchResult(consumed = handled)
        }

        override suspend fun dispatchKeyEventSuspend(event: HardwareKeyEvent): HardwareKeyDispatchResult =
            dispatchKeyEvent(event)

        fun sendKey(token: String) = dispatchKeyEvent(HardwareKeyEvent(keyToken = token, pressed = true))
    }

    private fun makeKnob(): Pair<KnobListenerService, MutableSharedFlow<InputEvent>> {
        val flow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 16)
        lateinit var svc: KnobListenerService
        val id = KnobListenerServiceIdentifier(
            main = Provider { svc },
            mainAux = Provider { svc },
            modal = Provider { svc },
        )
        svc = KnobListenerService(flow, id, SilentLogger)
        return svc to flow
    }

    @Test
    fun surfaceRtFallsBackToOnScreenKeyboardWhenDetachedAndSwitchesReactively() = runComposeUiTest {
        val repo = FakeDetachableKeyboardRepo(MachineType.SURFACE_RT, initiallyConnected = false)
        val (knob, _) = makeKnob()
        val metrics = DisplayMetrics.resolve(DisplayProfile.SURFACE_RT, 1366 to 768, devZoom = 1.0f, isKiosk = true)

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides metrics,
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    Keyboard.showKeyboard(
                        type = Keyboard.KeyboardType.FULL,
                        prefilled = "abc",
                        knobListenerService = knob,
                        onTextEntered = {},
                        closeWithoutEntry = {},
                        prompt = "Search",
                        hardwareKeyboardRepository = repo,
                    )()
                }
            }
        }

        waitForIdle()
        onNodeWithText("q").assertExists()
        onNodeWithText(PhysicalKeyboardLabel).assertExists()
        onNodeWithText(ON_SCREEN_KEYBOARD_ACTION_LABEL).assertDoesNotExist()

        // Snap Type Cover on while open -> reactively switches to physical keyboard pane preserving draft text.
        repo.connectedFlow.value = true
        waitForIdle()
        onNodeWithText(ON_SCREEN_KEYBOARD_ACTION_LABEL).assertExists()
        onNodeWithText("abc").assertExists()
        onNodeWithText("q").assertDoesNotExist()

        // Type on Type Cover, then detach -> switches back to OSK preserving typed text!
        repo.sendKey("D")
        waitForIdle()
        onNodeWithText("abcd").assertExists()

        repo.connectedFlow.value = false
        waitForIdle()
        onNodeWithText("q").assertExists()
        onNodeWithText("abcd").assertExists()
    }

    @Test
    fun surfaceRtAutoSwitchesToPhysicalPaneWhenKeystrokeArrivesInOsk() = runComposeUiTest {
        val repo = FakeDetachableKeyboardRepo(MachineType.SURFACE_RT, initiallyConnected = false)
        val (knob, _) = makeKnob()
        val metrics = DisplayMetrics.resolve(DisplayProfile.SURFACE_RT, 1366 to 768, devZoom = 1.0f, isKiosk = true)
        var submitted: String? = null

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides metrics,
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    Keyboard.showKeyboard(
                        type = Keyboard.KeyboardType.FULL,
                        prefilled = "",
                        knobListenerService = knob,
                        onTextEntered = { submitted = it },
                        closeWithoutEntry = {},
                        prompt = "Note",
                        hardwareKeyboardRepository = repo,
                    )()
                }
            }
        }

        waitForIdle()
        onNodeWithText("q").assertExists()

        // A real keystroke burst arrives while OSK is open -> auto-switches without dropping 'H' or 'I'!
        assertTrue(repo.sendKey("H").consumed)
        assertTrue(repo.sendKey("I").consumed)
        waitForIdle()

        onNodeWithText(ON_SCREEN_KEYBOARD_ACTION_LABEL).assertExists()
        onNodeWithText("hi").assertExists()

        repo.sendKey("ENTER")
        waitForIdle()
        assertEquals("hi", submitted)
    }

    @Test
    fun surfaceRtManualEscapeHatchWorksWithKnobAndTouchInBothDirections() = runComposeUiTest {
        val repo = FakeDetachableKeyboardRepo(MachineType.SURFACE_RT, initiallyConnected = true)
        val (knob, inputFlow) = makeKnob()
        val metrics = DisplayMetrics.resolve(DisplayProfile.SURFACE_RT, 1366 to 768, devZoom = 1.0f, isKiosk = true)

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides metrics,
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    Keyboard.showKeyboard(
                        type = Keyboard.KeyboardType.NUMERIC,
                        prefilled = "42",
                        knobListenerService = knob,
                        onTextEntered = {},
                        closeWithoutEntry = {},
                        prompt = "PIN",
                        hardwareKeyboardRepository = repo,
                    )()
                }
            }
        }

        waitForIdle()
        onNodeWithText(ON_SCREEN_KEYBOARD_ACTION_LABEL).assertExists()

        // Pressing the knob selects the initially focused "On-Screen Kbd" escape hatch.
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()

        onNodeWithText("7").assertExists()
        onNodeWithText("42").assertExists()
        onNodeWithText(PhysicalKeyboardLabel).assertExists()

        // Tapping "Phys Kbd" switches back to physical keyboard entry preserving text.
        onNodeWithText(PhysicalKeyboardLabel).performClick()
        waitForIdle()
        onNodeWithText(ON_SCREEN_KEYBOARD_ACTION_LABEL).assertExists()
        onNodeWithText("42").assertExists()
    }

    @Test
    fun e39KeepsRotaryOskWithoutPhysicalSwitchKey() = runComposeUiTest {
        val (e39Knob, _) = makeKnob()
        val e39Repo = FakeDetachableKeyboardRepo(MachineType.E39, initiallyConnected = false)
        val e39Metrics = DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234, devZoom = 2.0f, isKiosk = false)

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides e39Metrics,
            ) {
                Keyboard.showKeyboard(
                    type = Keyboard.KeyboardType.FULL,
                    knobListenerService = e39Knob,
                    onTextEntered = {},
                    closeWithoutEntry = {},
                    hardwareKeyboardRepository = e39Repo,
                )()
            }
        }

        waitForIdle()
        onNodeWithText("q").assertExists()
        onNodeWithText(PhysicalKeyboardLabel).assertDoesNotExist()
    }

    @Test
    fun cardputerZeroKeepsCompactPhysicalPaneWithoutOnScreenActionRow() = runComposeUiTest {
        val (cpKnob, _) = makeKnob()
        val cpRepo = FakeDetachableKeyboardRepo(MachineType.CARDPUTER_ZERO, initiallyConnected = true)
        val cpMetrics = DisplayMetrics.resolve(DisplayProfile.CARDPUTER_ZERO, 320 to 170, devZoom = 2.0f, isKiosk = false)

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides cpMetrics,
            ) {
                Keyboard.showKeyboard(
                    type = Keyboard.KeyboardType.FULL,
                    knobListenerService = cpKnob,
                    onTextEntered = {},
                    closeWithoutEntry = {},
                    hardwareKeyboardRepository = cpRepo,
                )()
            }
        }

        waitForIdle()
        onNodeWithText(ON_SCREEN_KEYBOARD_ACTION_LABEL).assertDoesNotExist()
        onNodeWithText("q").assertDoesNotExist()
    }
}
