package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyBindings
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState

internal enum class PhysicalInputFocus {
    TEXT_BOX,
    TIME_PRESETS,
}

internal data class PhysicalKeyboardEditorState(
    val text: String,
    val cursorPosition: Int = text.length,
    val focus: PhysicalInputFocus = PhysicalInputFocus.TEXT_BOX,
    val selectedPresetIndex: Int = 0,
) {
    fun clamped(): PhysicalKeyboardEditorState = copy(
        cursorPosition = cursorPosition.coerceIn(0, text.length),
        selectedPresetIndex = selectedPresetIndex.coerceIn(0, TimePickerPreset.entries.lastIndex),
    )
}

internal sealed interface PhysicalKeyAction {
    data class Updated(val state: PhysicalKeyboardEditorState) : PhysicalKeyAction
    data class Submit(val text: String) : PhysicalKeyAction
    data object Cancel : PhysicalKeyAction
    data object Ignored : PhysicalKeyAction
}

private val SHIFTED_DIGITS = mapOf(
    '1' to '!',
    '2' to '@',
    '3' to '#',
    '4' to '$',
    '5' to '%',
    '6' to '^',
    '7' to '&',
    '8' to '*',
    '9' to '(',
    '0' to ')',
)

private val NAMED_PUNCTUATION_TOKENS = mapOf(
    "SPACE" to ' ',
    "COLON" to ':',
    "SEMICOLON" to ';',
    "PERIOD" to '.',
    "DOT" to '.',
    "COMMA" to ',',
    "MINUS" to '-',
    "DASH" to '-',
    "UNDERSCORE" to '_',
    "PLUS" to '+',
    "EQUALS" to '=',
    "SLASH" to '/',
    "BACKSLASH" to '\\',
    "AT" to '@',
    "HASH" to '#',
    "STAR" to '*',
    "ASTERISK" to '*',
    "QUESTION" to '?',
    "EXCLAMATION" to '!',
)

/**
 * Character-type filter matching each [Keyboard.KeyboardType].
 */
internal fun isCharacterAllowed(keyboardType: Keyboard.KeyboardType, character: Char): Boolean {
    if (character.isISOControl()) return false
    return when (keyboardType) {
        Keyboard.KeyboardType.FULL -> true
        Keyboard.KeyboardType.NUMERIC -> character in '0'..'9' || character == '.' || character == '-'
        Keyboard.KeyboardType.TELEPHONE -> character in '0'..'9' || character in "+- ()*#"
        Keyboard.KeyboardType.TIME_PICKER -> character in '0'..'9' || character in ": aApPmM"
    }
}

/**
 * Resolves a printable character from a [HardwareKeyEvent] and active [KeyboardModifierState].
 * Prefers [HardwareKeyEvent.keyChar] when populated by AWT/evdev; otherwise falls back to
 * [HardwareKeyEvent.keyToken] (used by `TestProbe.SendHardwareKey` and `HardwareKeyboardDebugWindow`).
 */
internal fun resolvePrintableChar(
    event: HardwareKeyEvent,
    modifiers: KeyboardModifierState,
): Char? {
    val directChar = event.keyChar
    if (directChar != null && !directChar.isISOControl()) {
        return directChar
    }

    val normalizedToken = CardputerKeyBindings.normalizeKeyToken(event.keyToken)
    val shiftActive = event.isShiftDown || modifiers.shiftActive
    val capsActive = modifiers.capsLock || event.isCapsLockOn

    NAMED_PUNCTUATION_TOKENS[normalizedToken]?.let { return it }

    if (event.keyToken.length == 1) {
        val rawChar = event.keyToken[0]
        return when {
            rawChar.isLetter() -> {
                val upperCase = shiftActive xor capsActive
                if (upperCase) rawChar.uppercaseChar() else rawChar.lowercaseChar()
            }
            rawChar in '0'..'9' -> {
                if (shiftActive) SHIFTED_DIGITS[rawChar] ?: rawChar else rawChar
            }
            !rawChar.isISOControl() -> rawChar
            else -> null
        }
    }

    return null
}

/**
 * Pure key-event reducer for [CardputerPhysicalKeyboardPane] (#156).
 */
internal fun reducePhysicalKeyEvent(
    currentState: PhysicalKeyboardEditorState,
    event: HardwareKeyEvent,
    modifiers: KeyboardModifierState,
    keyboardType: Keyboard.KeyboardType,
    multiline: Boolean,
): PhysicalKeyAction {
    if (!event.pressed) return PhysicalKeyAction.Ignored

    val state = currentState.clamped()
    val token = CardputerKeyBindings.normalizeKeyToken(event.keyToken)
    val shiftActive = event.isShiftDown || modifiers.shiftActive
    val hasPresets = keyboardType == Keyboard.KeyboardType.TIME_PICKER

    if (token == "ESCAPE") {
        return PhysicalKeyAction.Cancel
    }

    // Toggle focus between the text box and the quarter-hour / AM-PM preset row in TIME_PICKER mode.
    if (hasPresets && (token == "DOWN" || token == "UP" || token == "TAB")) {
        val nextFocus = if (state.focus == PhysicalInputFocus.TEXT_BOX) {
            PhysicalInputFocus.TIME_PRESETS
        } else {
            PhysicalInputFocus.TEXT_BOX
        }
        return PhysicalKeyAction.Updated(state.copy(focus = nextFocus))
    }

    // Handle navigation & selection while the TIME_PICKER preset bar has focus.
    if (hasPresets && state.focus == PhysicalInputFocus.TIME_PRESETS) {
        val presetCount = TimePickerPreset.entries.size
        when (token) {
            "LEFT" -> {
                val previousIndex = (state.selectedPresetIndex - 1 + presetCount) % presetCount
                return PhysicalKeyAction.Updated(state.copy(selectedPresetIndex = previousIndex))
            }
            "RIGHT" -> {
                val nextIndex = (state.selectedPresetIndex + 1) % presetCount
                return PhysicalKeyAction.Updated(state.copy(selectedPresetIndex = nextIndex))
            }
            "ENTER", "SPACE" -> {
                val preset = TimePickerPreset.entries[state.selectedPresetIndex]
                val updatedText = applyTimePreset(state.text, preset)
                return PhysicalKeyAction.Updated(
                    state.copy(
                        text = updatedText,
                        cursorPosition = updatedText.length,
                        focus = PhysicalInputFocus.TEXT_BOX,
                    )
                )
            }
        }
    }

    // Any normal text-editing key returns focus to the text box.
    val textState = if (state.focus != PhysicalInputFocus.TEXT_BOX) {
        state.copy(focus = PhysicalInputFocus.TEXT_BOX)
    } else {
        state
    }

    return when (token) {
        "ENTER" -> {
            if (multiline && shiftActive) {
                PhysicalKeyAction.Updated(insertAtCursor(textState, "\n"))
            } else {
                PhysicalKeyAction.Submit(textState.text)
            }
        }
        "BACKSPACE" -> {
            if (textState.cursorPosition > 0) {
                val newText = textState.text.removeRange(textState.cursorPosition - 1, textState.cursorPosition)
                PhysicalKeyAction.Updated(
                    textState.copy(text = newText, cursorPosition = textState.cursorPosition - 1)
                )
            } else {
                PhysicalKeyAction.Updated(textState)
            }
        }
        "DELETE" -> {
            if (textState.cursorPosition < textState.text.length) {
                val newText = textState.text.removeRange(textState.cursorPosition, textState.cursorPosition + 1)
                PhysicalKeyAction.Updated(textState.copy(text = newText))
            } else {
                PhysicalKeyAction.Updated(textState)
            }
        }
        "LEFT" -> {
            PhysicalKeyAction.Updated(
                textState.copy(cursorPosition = (textState.cursorPosition - 1).coerceAtLeast(0))
            )
        }
        "RIGHT" -> {
            PhysicalKeyAction.Updated(
                textState.copy(cursorPosition = (textState.cursorPosition + 1).coerceAtMost(textState.text.length))
            )
        }
        "UP" -> {
            if (multiline) {
                PhysicalKeyAction.Updated(
                    textState.copy(cursorPosition = moveCursorVertically(textState.text, textState.cursorPosition, -1))
                )
            } else {
                PhysicalKeyAction.Ignored
            }
        }
        "DOWN" -> {
            if (multiline) {
                PhysicalKeyAction.Updated(
                    textState.copy(cursorPosition = moveCursorVertically(textState.text, textState.cursorPosition, +1))
                )
            } else {
                PhysicalKeyAction.Ignored
            }
        }
        "HOME" -> {
            PhysicalKeyAction.Updated(textState.copy(cursorPosition = 0))
        }
        "END" -> {
            PhysicalKeyAction.Updated(textState.copy(cursorPosition = textState.text.length))
        }
        else -> {
            val resolvedChar = resolvePrintableChar(event, modifiers) ?: return PhysicalKeyAction.Ignored
            if (!isCharacterAllowed(keyboardType, resolvedChar)) {
                return PhysicalKeyAction.Updated(textState)
            }
            PhysicalKeyAction.Updated(insertAtCursor(textState, resolvedChar.toString()))
        }
    }
}

private fun insertAtCursor(
    state: PhysicalKeyboardEditorState,
    inserted: String,
): PhysicalKeyboardEditorState {
    val before = state.text.substring(0, state.cursorPosition)
    val after = state.text.substring(state.cursorPosition)
    return state.copy(
        text = before + inserted + after,
        cursorPosition = state.cursorPosition + inserted.length,
    )
}
