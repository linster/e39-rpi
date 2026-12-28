package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyMapper
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState
import java.awt.Component
import java.awt.event.KeyEvent
import kotlinx.datetime.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class PhysicalKeyboardInputTest {

    // --- TimePickerParser ----------------------------------------------------

    @Test
    fun parseFlexibleTimeParses24HourAnd12HourVariants() {
        assertEquals(LocalTime(14, 30), parseFlexibleTime("14:30"))
        assertEquals(LocalTime(9, 5), parseFlexibleTime("9:05"))
        assertEquals(LocalTime(0, 0), parseFlexibleTime("0:00"))
        assertEquals(LocalTime(23, 59), parseFlexibleTime("23:59"))

        assertEquals(LocalTime(9, 30), parseFlexibleTime("9:30 AM"))
        assertEquals(LocalTime(21, 30), parseFlexibleTime("9:30pm"))
        assertEquals(LocalTime(21, 30), parseFlexibleTime("  9 : 30  PM "))
        assertEquals(LocalTime(0, 0), parseFlexibleTime("12:00 AM"))
        assertEquals(LocalTime(12, 0), parseFlexibleTime("12:00 PM"))
        assertEquals(LocalTime(0, 15), parseFlexibleTime("12:15am"))
        assertEquals(LocalTime(12, 45), parseFlexibleTime("12:45pm"))

        assertEquals(LocalTime(21, 0), parseFlexibleTime("9pm"))
        assertEquals(LocalTime(0, 0), parseFlexibleTime("12am"))
        assertEquals(LocalTime(12, 0), parseFlexibleTime("12pm"))

        assertEquals(LocalTime(9, 30), parseFlexibleTime("930"))
        assertEquals(LocalTime(14, 30), parseFlexibleTime("1430"))
        assertEquals(LocalTime(21, 30), parseFlexibleTime("930pm"))
    }

    @Test
    fun parseFlexibleTimeRejectsInvalidOrOutOfRangeStrings() {
        assertNull(parseFlexibleTime(""))
        assertNull(parseFlexibleTime("   "))
        assertNull(parseFlexibleTime("9"))
        assertNull(parseFlexibleTime("24:00"))
        assertNull(parseFlexibleTime("25:10"))
        assertNull(parseFlexibleTime("12:60"))
        assertNull(parseFlexibleTime("13:00 PM"))
        assertNull(parseFlexibleTime("0:30 AM"))
        assertNull(parseFlexibleTime("hello"))
    }

    @Test
    fun formatTimePreviewShowsBoth24hAnd12h() {
        assertEquals("00:00 (12:00 AM)", formatTimePreview(LocalTime(0, 0)))
        assertEquals("09:15 (9:15 AM)", formatTimePreview(LocalTime(9, 15)))
        assertEquals("12:00 (12:00 PM)", formatTimePreview(LocalTime(12, 0)))
        assertEquals("14:30 (2:30 PM)", formatTimePreview(LocalTime(14, 30)))
        assertEquals("23:45 (11:45 PM)", formatTimePreview(LocalTime(23, 45)))
    }

    @Test
    fun applyTimePresetHandlesQuarterHoursMeridiemAndClear() {
        assertEquals("9:15", applyTimePreset("9", TimePickerPreset.MINUTE_15))
        assertEquals("9:30", applyTimePreset("9:15", TimePickerPreset.MINUTE_30))
        assertEquals("9:45 AM", applyTimePreset("9:15 AM", TimePickerPreset.MINUTE_45))
        assertEquals("9:00 PM", applyTimePreset("9 PM", TimePickerPreset.MINUTE_00))
        assertEquals(":15", applyTimePreset("", TimePickerPreset.MINUTE_15))

        assertEquals("9:30 AM", applyTimePreset("9:30", TimePickerPreset.MERIDIEM_AM))
        assertEquals("9:30 PM", applyTimePreset("9:30 AM", TimePickerPreset.MERIDIEM_PM))
        assertEquals("", applyTimePreset("", TimePickerPreset.MERIDIEM_PM))
        assertEquals("", applyTimePreset("14:30", TimePickerPreset.CLEAR))
    }

    // --- Character filtering & key resolution --------------------------------

    @Test
    fun isCharacterAllowedEnforcesKeyboardTypeRules() {
        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.FULL, 'A'))
        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.FULL, '@'))
        assertFalse(isCharacterAllowed(Keyboard.KeyboardType.FULL, '\u0007'))

        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.NUMERIC, '5'))
        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.NUMERIC, '.'))
        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.NUMERIC, '-'))
        assertFalse(isCharacterAllowed(Keyboard.KeyboardType.NUMERIC, 'a'))

        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.TELEPHONE, '+'))
        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.TELEPHONE, '#'))
        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.TELEPHONE, '*'))
        assertFalse(isCharacterAllowed(Keyboard.KeyboardType.TELEPHONE, 'z'))

        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.TIME_PICKER, ':'))
        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.TIME_PICKER, 'p'))
        assertTrue(isCharacterAllowed(Keyboard.KeyboardType.TIME_PICKER, 'M'))
        assertFalse(isCharacterAllowed(Keyboard.KeyboardType.TIME_PICKER, 'q'))
    }

    @Test
    fun resolvePrintableCharRespectsShiftCapsAndDirectKeyChar() {
        val noMods = KeyboardModifierState()
        assertEquals('a', resolvePrintableChar(HardwareKeyEvent("A"), noMods))
        assertEquals('A', resolvePrintableChar(HardwareKeyEvent("A", isShiftDown = true), noMods))
        assertEquals('A', resolvePrintableChar(HardwareKeyEvent("A"), KeyboardModifierState(capsLock = true)))
        assertEquals('a', resolvePrintableChar(HardwareKeyEvent("A", isShiftDown = true), KeyboardModifierState(capsLock = true)))
        assertEquals('@', resolvePrintableChar(HardwareKeyEvent("2", isShiftDown = true), noMods))
        assertEquals(' ', resolvePrintableChar(HardwareKeyEvent("SPACE"), noMods))
        assertEquals(':', resolvePrintableChar(HardwareKeyEvent("COLON"), noMods))
        assertEquals('!', resolvePrintableChar(HardwareKeyEvent("1", keyChar = '!'), noMods))
    }

    // --- Editor reducer ------------------------------------------------------

    private fun applyKey(
        state: PhysicalKeyboardEditorState,
        token: String,
        keyboardType: Keyboard.KeyboardType = Keyboard.KeyboardType.FULL,
        multiline: Boolean = false,
        shift: Boolean = false,
        modifiers: KeyboardModifierState = KeyboardModifierState(),
    ): PhysicalKeyAction = reducePhysicalKeyEvent(
        currentState = state,
        event = HardwareKeyEvent(keyToken = token, pressed = true, isShiftDown = shift),
        modifiers = modifiers,
        keyboardType = keyboardType,
        multiline = multiline,
    )

    @Test
    fun editorSupportsCursorMovementInsertionBackspaceDeleteHomeEnd() {
        var state = PhysicalKeyboardEditorState("")
        for (token in listOf("H", "I", "1", "2", "3", "9", "0")) {
            val action = applyKey(state, token) as PhysicalKeyAction.Updated
            state = action.state
        }
        assertEquals("hi12390", state.text)
        assertEquals(7, state.cursorPosition)

        // Move home, right once, delete 'i', insert 'e'
        state = (applyKey(state, "HOME") as PhysicalKeyAction.Updated).state
        assertEquals(0, state.cursorPosition)
        state = (applyKey(state, "RIGHT") as PhysicalKeyAction.Updated).state
        state = (applyKey(state, "DELETE") as PhysicalKeyAction.Updated).state
        assertEquals("h12390", state.text)
        state = (applyKey(state, "E") as PhysicalKeyAction.Updated).state
        assertEquals("he12390", state.text)
        assertEquals(2, state.cursorPosition)

        // Jump to end, backspace once
        state = (applyKey(state, "END") as PhysicalKeyAction.Updated).state
        assertEquals(7, state.cursorPosition)
        state = (applyKey(state, "BACKSPACE") as PhysicalKeyAction.Updated).state
        assertEquals("he1239", state.text)
    }

    @Test
    fun editorFiltersDisallowedCharsAndHandlesSubmitCancelAndMultiline() {
        var numericState = PhysicalKeyboardEditorState("")
        numericState = (applyKey(numericState, "4", Keyboard.KeyboardType.NUMERIC) as PhysicalKeyAction.Updated).state
        numericState = (applyKey(numericState, "A", Keyboard.KeyboardType.NUMERIC) as PhysicalKeyAction.Updated).state
        numericState = (applyKey(numericState, "2", Keyboard.KeyboardType.NUMERIC) as PhysicalKeyAction.Updated).state
        assertEquals("42", numericState.text)

        val submit = applyKey(numericState, "ENTER", Keyboard.KeyboardType.NUMERIC)
        assertEquals(PhysicalKeyAction.Submit("42"), submit)

        val cancel = applyKey(numericState, "ESCAPE", Keyboard.KeyboardType.NUMERIC)
        assertEquals(PhysicalKeyAction.Cancel, cancel)

        // Multiline: Shift+Enter inserts newline, UP/DOWN moves between lines, plain Enter submits
        var multiState = PhysicalKeyboardEditorState("line1")
        multiState = (applyKey(multiState, "ENTER", multiline = true, shift = true) as PhysicalKeyAction.Updated).state
        multiState = (applyKey(multiState, "B", multiline = true) as PhysicalKeyAction.Updated).state
        assertEquals("line1\nb", multiState.text)
        assertEquals(7, multiState.cursorPosition)

        val movedUp = (applyKey(multiState, "UP", multiline = true) as PhysicalKeyAction.Updated).state
        assertEquals(1, movedUp.cursorPosition)
        val movedDown = (applyKey(movedUp, "DOWN", multiline = true) as PhysicalKeyAction.Updated).state
        assertEquals(7, movedDown.cursorPosition)

        // Single-line UP/DOWN remain ignored
        assertEquals(PhysicalKeyAction.Ignored, applyKey(PhysicalKeyboardEditorState("abc"), "UP", multiline = false))
        assertEquals(PhysicalKeyAction.Ignored, applyKey(PhysicalKeyboardEditorState("abc"), "DOWN", multiline = false))

        assertEquals(PhysicalKeyAction.Submit("line1\nb"), applyKey(multiState, "ENTER", multiline = true))

        // Key release is ignored
        val released = reducePhysicalKeyEvent(
            currentState = multiState,
            event = HardwareKeyEvent("A", pressed = false),
            modifiers = KeyboardModifierState(),
            keyboardType = Keyboard.KeyboardType.FULL,
            multiline = false,
        )
        assertEquals(PhysicalKeyAction.Ignored, released)
    }

    @Test
    fun timePickerPresetNavigationAndInsertionWorksViaKeyboardOnly() {
        var state = PhysicalKeyboardEditorState("9")
        // Down focuses preset bar (starts at :00 -> index 0)
        state = (applyKey(state, "DOWN", Keyboard.KeyboardType.TIME_PICKER) as PhysicalKeyAction.Updated).state
        assertEquals(PhysicalInputFocus.TIME_PRESETS, state.focus)
        assertEquals(0, state.selectedPresetIndex)

        // Right twice -> :30 (index 2)
        state = (applyKey(state, "RIGHT", Keyboard.KeyboardType.TIME_PICKER) as PhysicalKeyAction.Updated).state
        state = (applyKey(state, "RIGHT", Keyboard.KeyboardType.TIME_PICKER) as PhysicalKeyAction.Updated).state
        assertEquals(2, state.selectedPresetIndex)

        // Enter applies :30 and returns focus to text box
        state = (applyKey(state, "ENTER", Keyboard.KeyboardType.TIME_PICKER) as PhysicalKeyAction.Updated).state
        assertEquals("9:30", state.text)
        assertEquals(PhysicalInputFocus.TEXT_BOX, state.focus)

        // Down again, move to PM (index 5), Enter -> "9:30 PM"
        state = (applyKey(state, "DOWN", Keyboard.KeyboardType.TIME_PICKER) as PhysicalKeyAction.Updated).state
        repeat(3) {
            state = (applyKey(state, "RIGHT", Keyboard.KeyboardType.TIME_PICKER) as PhysicalKeyAction.Updated).state
        }
        state = (applyKey(state, "ENTER", Keyboard.KeyboardType.TIME_PICKER) as PhysicalKeyAction.Updated).state
        assertEquals("9:30 PM", state.text)
        assertEquals(LocalTime(21, 30), parseFlexibleTime(state.text))

        // Now Enter submits
        assertEquals(PhysicalKeyAction.Submit("9:30 PM"), applyKey(state, "ENTER", Keyboard.KeyboardType.TIME_PICKER))
    }

    @Test
    fun allCardputerSymPunctuationCharactersResolveFromAwtEvents() {
        val dummyComponent = object : Component() {}
        // All 32 SYM-layer symbols mapped by CardputerZero's XKB cardputer layout.
        val symChars = "!@#\$%^&*()~`_-+=[]{};:'\"<>\\|,./?"
        var state = PhysicalKeyboardEditorState("")
        for (ch in symChars) {
            val awtEvent = KeyEvent(
                dummyComponent,
                KeyEvent.KEY_PRESSED,
                0L,
                0,
                KeyEvent.VK_UNDEFINED,
                ch,
            )
            val normalized = CardputerKeyMapper.fromAwtKeyEvent(awtEvent, pressed = true)
            requireNotNull(normalized) { "Expected AWT event for SYM char '$ch' to normalize" }
            val action = reducePhysicalKeyEvent(
                currentState = state,
                event = normalized,
                modifiers = KeyboardModifierState(),
                keyboardType = Keyboard.KeyboardType.FULL,
                multiline = false,
            )
            assertEquals("Expected Updated for SYM char '$ch'", PhysicalKeyAction.Updated::class, action::class)
            state = (action as PhysicalKeyAction.Updated).state
        }
        assertEquals(symChars, state.text)
    }
}
