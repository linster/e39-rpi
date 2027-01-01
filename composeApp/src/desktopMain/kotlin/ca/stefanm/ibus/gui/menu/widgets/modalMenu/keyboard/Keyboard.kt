package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

object Keyboard {

    enum class KeyboardType {
        FULL,
        NUMERIC,
        TELEPHONE,
        TIME_PICKER
    }

    internal enum class InputModeOverride {
        PHYSICAL,
        ON_SCREEN,
    }

    fun showKeyboard(
        type: KeyboardType,
        prefilled: String = "",
        knobListenerService: KnobListenerService,
        onTextEntered: (entered: String) -> Unit,
        closeWithoutEntry: () -> Unit,
        prompt: String? = null,
        multiline: Boolean = false,
        hardwareKeyboardRepository: HardwareKeyboardRepository? = null,
    ): @Composable () -> Unit = {
        val machineType = hardwareKeyboardRepository?.currentMachineType()
        val hasDetachable = machineType?.hasDetachablePhysicalKeyboard == true

        // Refresh live attachment on open for direct callers; ongoing reactive polling
        // while open is handled off the UI thread by DefaultHardwareKeyboardRepository (#280).
        if (hardwareKeyboardRepository != null && hasDetachable) {
            LaunchedEffect(hardwareKeyboardRepository) {
                hardwareKeyboardRepository.refreshPhysicalKeyboardAttachment()
            }
        }

        val liveConnected = if (hardwareKeyboardRepository != null) {
            val connected by hardwareKeyboardRepository.isPhysicalKeyboardConnected.collectAsState()
            connected
        } else {
            false
        }

        // Thread-safe flows for manual override and draft text/cursor so rapid physical keystrokes
        // (including gRPC TestProbe bursts) switch panes without dropping or racing characters.
        val manualOverrideFlow = remember(type, prefilled) { MutableStateFlow<InputModeOverride?>(null) }
        val manualOverride by manualOverrideFlow.collectAsState()
        val draftStateFlow = remember(type, prefilled) {
            MutableStateFlow(PhysicalKeyboardEditorState(text = prefilled, cursorPosition = prefilled.length))
        }

        var lastObservedLiveConnected by remember(type, prefilled) { mutableStateOf(liveConnected) }
        if (liveConnected != lastObservedLiveConnected) {
            lastObservedLiveConnected = liveConnected
            // Live hardware attach/detach supersedes any prior manual escape-hatch override.
            manualOverrideFlow.value = null
        }

        val usePhysicalPane = when {
            hardwareKeyboardRepository == null -> false
            machineType?.hasBuiltInPhysicalKeyboard == true -> true
            hasDetachable -> when (manualOverride) {
                InputModeOverride.PHYSICAL -> true
                InputModeOverride.ON_SCREEN -> false
                null -> liveConnected
            }
            else -> false
        }

        // Capture draft text/cursor only at pane-switch boundaries so cursor position
        // inside the active pane is preserved across keystrokes and across mode switches.
        val paneInitialDraft = remember(usePhysicalPane, type, prefilled) { draftStateFlow.value }

        if (usePhysicalPane && hardwareKeyboardRepository != null) {
            CardputerPhysicalKeyboardPane(
                type = type,
                prefilled = paneInitialDraft.text,
                initialCursorPosition = paneInitialDraft.cursorPosition,
                prompt = prompt,
                multiline = multiline,
                hardwareKeyboardRepository = hardwareKeyboardRepository,
                knobListenerService = if (hasDetachable) knobListenerService else null,
                onSwitchToOnScreenKeyboard = if (hasDetachable) {
                    { manualOverrideFlow.value = InputModeOverride.ON_SCREEN }
                } else {
                    null
                },
                onDraftChanged = { text, cursor ->
                    draftStateFlow.value = PhysicalKeyboardEditorState(
                        text = text,
                        cursorPosition = cursor.coerceIn(0, text.length),
                    )
                },
                onTextEntered = onTextEntered,
                closeWithoutEntry = closeWithoutEntry,
            )
        } else {
            // While the on-screen keyboard is open on a detachable-keyboard device (Surface RT),
            // any real physical keystroke automatically switches to physical-keyboard entry
            // without losing that first keystroke (#280).
            if (hardwareKeyboardRepository != null && hasDetachable) {
                val coroutineScope = rememberCoroutineScope()
                val effectiveMultiline = multiline && type == KeyboardType.FULL
                DisposableEffect(hardwareKeyboardRepository, type, effectiveMultiline) {
                    val unregister = hardwareKeyboardRepository.registerTextInputHandler { keyEvent ->
                        val currentModifiers = hardwareKeyboardRepository.modifierState.value
                        val action = reducePhysicalKeyEvent(
                            currentState = draftStateFlow.value,
                            event = keyEvent,
                            modifiers = currentModifiers,
                            keyboardType = type,
                            multiline = effectiveMultiline,
                        )
                        when (action) {
                            is PhysicalKeyAction.Updated -> {
                                draftStateFlow.value = action.state
                                manualOverrideFlow.value = InputModeOverride.PHYSICAL
                                true
                            }
                            is PhysicalKeyAction.Submit -> {
                                coroutineScope.launch { onTextEntered(action.text) }
                                true
                            }
                            PhysicalKeyAction.Cancel -> {
                                coroutineScope.launch { closeWithoutEntry() }
                                true
                            }
                            PhysicalKeyAction.Ignored -> false
                        }
                    }
                    onDispose { unregister() }
                }
            }

            val switchToPhysical: (() -> Unit)? = if (hasDetachable) {
                { manualOverrideFlow.value = InputModeOverride.PHYSICAL }
            } else {
                null
            }

            val updateDraft: (String, Int) -> Unit = { text, cursor ->
                draftStateFlow.value = PhysicalKeyboardEditorState(
                    text = text,
                    cursorPosition = cursor.coerceIn(0, text.length),
                )
            }

            KeyboardViews.KeyboardPane(scrollable = false) {
                when (type) {
                    KeyboardType.FULL -> QwertyKeyboard.QwertyKeyboard(
                        preFilled = paneInitialDraft.text,
                        initialCursorPosition = paneInitialDraft.cursorPosition,
                        knobListenerService = knobListenerService,
                        onTextEntered = onTextEntered,
                        closeWithoutEntry = closeWithoutEntry,
                        onDraftChanged = updateDraft,
                        onSwitchToPhysicalKeyboard = switchToPhysical,
                        enableAwtKeyListener = !hasDetachable,
                    )

                    KeyboardType.NUMERIC -> GridKeyboard.NumericKeyboard(
                        prefilled = paneInitialDraft.text,
                        initialCursorPosition = paneInitialDraft.cursorPosition,
                        knobListenerService = knobListenerService,
                        onTextEntered = onTextEntered,
                        closeWithoutEntry = closeWithoutEntry,
                        onDraftChanged = updateDraft,
                        onSwitchToPhysicalKeyboard = switchToPhysical,
                        enableAwtKeyListener = !hasDetachable,
                    )

                    KeyboardType.TELEPHONE -> GridKeyboard.TelephoneKeyboard(
                        prefilled = paneInitialDraft.text,
                        initialCursorPosition = paneInitialDraft.cursorPosition,
                        knobListenerService = knobListenerService,
                        onTextEntered = onTextEntered,
                        closeWithoutEntry = closeWithoutEntry,
                        onDraftChanged = updateDraft,
                        onSwitchToPhysicalKeyboard = switchToPhysical,
                        enableAwtKeyListener = !hasDetachable,
                    )

                    KeyboardType.TIME_PICKER -> GridKeyboard.TimePickerKeyboard(
                        prefilled = paneInitialDraft.text,
                        initialCursorPosition = paneInitialDraft.cursorPosition,
                        knobListenerService = knobListenerService,
                        onTextEntered = onTextEntered,
                        closeWithoutEntry = closeWithoutEntry,
                        onDraftChanged = updateDraft,
                        onSwitchToPhysicalKeyboard = switchToPhysical,
                        enableAwtKeyListener = !hasDetachable,
                    )
                }
            }
        }
    }
}
