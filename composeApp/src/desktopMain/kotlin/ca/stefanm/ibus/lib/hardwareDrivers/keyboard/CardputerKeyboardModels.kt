package ca.stefanm.ibus.lib.hardwareDrivers.keyboard

import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import java.awt.event.KeyEvent

/** Navigation / media actions bindable to CardputerZero physical keys when no keyboard overlay is open (#147). */
enum class CardputerKeyAction(val label: String, val description: String) {
    KNOB_LEFT("Knob Left", "Turn knob left (previous item)"),
    PREV_TRACK("Prev Track", "Previous track / media back"),
    NEXT_TRACK("Next Track", "Next track / media forward"),
    KNOB_PRESS("Knob Click", "Press knob (select / confirm)"),
    KNOB_RIGHT("Knob Right", "Turn knob right (next item)"),
    MENU("Menu / Back", "BMBT Menu / back button"),
}

/**
 * Configurable key bindings for CardputerZero thumb-key navigation (#147).
 *
 * Defaults place left-hand thumb controls on `1`/`2`/`3` and right-hand thumb
 * controls on `9`/`0` so the handheld needs no physical rotary knob or shoulder
 * buttons:
 * - `1` -> Knob Left
 * - `2` -> Previous Track
 * - `3` -> Next Track
 * - `9` -> Knob Click
 * - `0` -> Knob Right
 * - `ESCAPE` -> Menu / Back
 */
data class CardputerKeyBindings(
    val knobLeftKey: String = DEFAULT_KNOB_LEFT,
    val prevTrackKey: String = DEFAULT_PREV_TRACK,
    val nextTrackKey: String = DEFAULT_NEXT_TRACK,
    val knobPressKey: String = DEFAULT_KNOB_PRESS,
    val knobRightKey: String = DEFAULT_KNOB_RIGHT,
    val menuKey: String = DEFAULT_MENU,
    val arrowNavigationEnabled: Boolean = true,
) {
    fun keyFor(action: CardputerKeyAction): String = when (action) {
        CardputerKeyAction.KNOB_LEFT -> knobLeftKey
        CardputerKeyAction.PREV_TRACK -> prevTrackKey
        CardputerKeyAction.NEXT_TRACK -> nextTrackKey
        CardputerKeyAction.KNOB_PRESS -> knobPressKey
        CardputerKeyAction.KNOB_RIGHT -> knobRightKey
        CardputerKeyAction.MENU -> menuKey
    }

    fun withKey(action: CardputerKeyAction, rawKey: String): CardputerKeyBindings {
        val norm = normalizeKeyToken(rawKey)
        return when (action) {
            CardputerKeyAction.KNOB_LEFT -> copy(knobLeftKey = norm)
            CardputerKeyAction.PREV_TRACK -> copy(prevTrackKey = norm)
            CardputerKeyAction.NEXT_TRACK -> copy(nextTrackKey = norm)
            CardputerKeyAction.KNOB_PRESS -> copy(knobPressKey = norm)
            CardputerKeyAction.KNOB_RIGHT -> copy(knobRightKey = norm)
            CardputerKeyAction.MENU -> copy(menuKey = norm)
        }
    }

    companion object {
        const val NONE = "NONE"
        const val DEFAULT_KNOB_LEFT = "1"
        const val DEFAULT_PREV_TRACK = "2"
        const val DEFAULT_NEXT_TRACK = "3"
        const val DEFAULT_KNOB_PRESS = "9"
        const val DEFAULT_KNOB_RIGHT = "0"
        const val DEFAULT_MENU = "ESCAPE"

        val DEFAULT = CardputerKeyBindings()

        val PRESET_KEYS: List<String> = listOf(
            "1", "2", "3", "4", "5", "6", "7", "8", "9", "0",
            "Q", "W", "E", "O", "P", "A", "S", "L",
            "ESCAPE", "ENTER", "SPACE", "TAB", "BACKSPACE",
            "LEFT", "RIGHT", "UP", "DOWN",
            NONE,
        )

        private val ALIASES = mapOf(
            "ESC" to "ESCAPE",
            "RETURN" to "ENTER",
            "BKSP" to "BACKSPACE",
            "BS" to "BACKSPACE",
            "DEL" to "DELETE",
            "SPC" to "SPACE",
            " " to "SPACE",
            "ARROW_LEFT" to "LEFT",
            "ARROW_RIGHT" to "RIGHT",
            "ARROW_UP" to "UP",
            "ARROW_DOWN" to "DOWN",
            "PREV" to "MEDIA_PREV",
            "PREVIOUSSONG" to "MEDIA_PREV",
            "NEXT" to "MEDIA_NEXT",
            "NEXTSONG" to "MEDIA_NEXT",
            "OFF" to NONE,
            "DISABLED" to NONE,
            "" to NONE,
        )

        /** Canonical uppercase token (e.g. `"1"`, `"Q"`, `"ESCAPE"`, `"NONE"`). */
        fun normalizeKeyToken(raw: String): String {
            if (raw == " ") return "SPACE"
            val trimmed = raw.trim().uppercase()
            return ALIASES[trimmed] ?: trimmed
        }

        fun displayName(token: String): String = when (val norm = normalizeKeyToken(token)) {
            NONE -> "Disabled"
            "ESCAPE" -> "Esc"
            "ENTER" -> "Enter"
            "SPACE" -> "Space"
            "BACKSPACE" -> "Backspace"
            "TAB" -> "Tab"
            "LEFT" -> "Left"
            "RIGHT" -> "Right"
            "UP" -> "Up"
            "DOWN" -> "Down"
            else -> norm
        }
    }
}

/** Active keyboard modifier / layer state for the TCA8418 matrix keyboard (#147). */
data class KeyboardModifierState(
    val fnActive: Boolean = false,
    val symActive: Boolean = false,
    val capsLock: Boolean = false,
    val shiftActive: Boolean = false,
) {
    /** Compact label for the `BottomBar` status chip, or `null` when no layer/lock is active. */
    fun chipLabel(): String? {
        val parts = buildList {
            if (fnActive) add("FN")
            if (symActive) add("SYM")
            if (capsLock) add("CAPS")
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("+")
    }

    val isAnyLayerActive: Boolean get() = fnActive || symActive || capsLock
}

/** Normalized hardware key event decoupled from AWT / evdev for clean testing. */
data class HardwareKeyEvent(
    val keyToken: String,
    val keyChar: Char? = null,
    val pressed: Boolean = true,
    val isShiftDown: Boolean = false,
    val isCapsLockOn: Boolean = false,
)

/** Pure key-to-`InputEvent` mapper (active only when no on-screen keyboard is open). */
object CardputerKeyMapper {

    fun mapToInputEvent(
        event: HardwareKeyEvent,
        bindings: CardputerKeyBindings,
    ): InputEvent? {
        if (!event.pressed) return null
        val token = CardputerKeyBindings.normalizeKeyToken(event.keyToken)
        if (token == CardputerKeyBindings.NONE) return null

        // 1. User-configured thumb / navigation bindings take precedence.
        fun matches(bound: String): Boolean {
            val norm = CardputerKeyBindings.normalizeKeyToken(bound)
            return norm != CardputerKeyBindings.NONE && norm == token
        }

        when {
            matches(bindings.knobLeftKey) -> return InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT)
            matches(bindings.knobRightKey) -> return InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT)
            matches(bindings.knobPressKey) -> return InputEvent.NavKnobPressed
            matches(bindings.prevTrackKey) -> return InputEvent.PrevTrack
            matches(bindings.nextTrackKey) -> return InputEvent.NextTrack
            matches(bindings.menuKey) -> return InputEvent.BMBTMenuPressed
        }

        // 2. Optional Arrow & Enter navigation fallback.
        if (bindings.arrowNavigationEnabled) {
            when (token) {
                "LEFT", "UP" -> return InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT)
                "RIGHT", "DOWN" -> return InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT)
                "ENTER" -> return InputEvent.NavKnobPressed
            }
        }

        // 3. Dedicated hardware media keys (TCA8418 Fn layer).
        return when (token) {
            "MEDIA_PREV" -> InputEvent.PrevTrack
            "MEDIA_NEXT" -> InputEvent.NextTrack
            else -> null
        }
    }

    /** Convert an AWT [KeyEvent] into a normalized key token, or `null` if unrecognized. */
    fun fromAwtKeyEvent(event: KeyEvent, pressed: Boolean): HardwareKeyEvent? {
        val token = when (event.keyCode) {
            KeyEvent.VK_ESCAPE -> "ESCAPE"
            KeyEvent.VK_ENTER -> "ENTER"
            KeyEvent.VK_SPACE -> "SPACE"
            KeyEvent.VK_TAB -> "TAB"
            KeyEvent.VK_BACK_SPACE -> "BACKSPACE"
            KeyEvent.VK_DELETE -> "DELETE"
            KeyEvent.VK_HOME -> "HOME"
            KeyEvent.VK_END -> "END"
            KeyEvent.VK_LEFT -> "LEFT"
            KeyEvent.VK_RIGHT -> "RIGHT"
            KeyEvent.VK_UP -> "UP"
            KeyEvent.VK_DOWN -> "DOWN"
            KeyEvent.VK_CAPS_LOCK -> "CAPS_LOCK"
            KeyEvent.VK_SHIFT -> "SHIFT"
            // On Linux/X11, OpenJDK XKeysym maps X11 XK_F13 -> VK_PROPS and XK_F14 -> VK_UNDO.
            KeyEvent.VK_F13, KeyEvent.VK_PROPS -> "FN"
            KeyEvent.VK_F14, KeyEvent.VK_UNDO -> "SYM"
            in KeyEvent.VK_0..KeyEvent.VK_9 -> ('0' + (event.keyCode - KeyEvent.VK_0)).toString()
            in KeyEvent.VK_A..KeyEvent.VK_Z -> ('A' + (event.keyCode - KeyEvent.VK_A)).toString()
            KeyEvent.VK_EXCLAMATION_MARK -> "!"
            KeyEvent.VK_AT -> "@"
            KeyEvent.VK_NUMBER_SIGN -> "#"
            KeyEvent.VK_DOLLAR -> "$"
            KeyEvent.VK_CIRCUMFLEX -> "^"
            KeyEvent.VK_AMPERSAND -> "&"
            KeyEvent.VK_ASTERISK -> "*"
            KeyEvent.VK_LEFT_PARENTHESIS -> "("
            KeyEvent.VK_RIGHT_PARENTHESIS -> ")"
            KeyEvent.VK_BACK_QUOTE -> "`"
            KeyEvent.VK_UNDERSCORE -> "_"
            KeyEvent.VK_MINUS -> "-"
            KeyEvent.VK_PLUS -> "+"
            KeyEvent.VK_EQUALS -> "="
            KeyEvent.VK_OPEN_BRACKET -> "["
            KeyEvent.VK_CLOSE_BRACKET -> "]"
            KeyEvent.VK_BRACELEFT -> "{"
            KeyEvent.VK_BRACERIGHT -> "}"
            KeyEvent.VK_SEMICOLON -> ";"
            KeyEvent.VK_COLON -> ":"
            KeyEvent.VK_QUOTE -> "'"
            KeyEvent.VK_QUOTEDBL -> "\""
            KeyEvent.VK_LESS -> "<"
            KeyEvent.VK_GREATER -> ">"
            KeyEvent.VK_BACK_SLASH -> "\\"
            KeyEvent.VK_COMMA -> ","
            KeyEvent.VK_PERIOD -> "."
            KeyEvent.VK_SLASH -> "/"
            else -> {
                // Linux/X11 multimedia / TCA8418 Fn/Sym keysyms mapped via raw/extended codes.
                when (event.extendedKeyCode) {
                    0x1008FF16 -> "MEDIA_PREV" // XF86AudioPrev
                    0x1008FF17 -> "MEDIA_NEXT" // XF86AudioNext
                    0x1008FF53 -> "SYM"        // XF86CD (TCA8418 KEY_CD)
                    0x1008FF54 -> "FN"         // XF86DVD (TCA8418 KEY_DVD)
                    else -> {
                        val keyChar = event.keyChar
                        if (keyChar != KeyEvent.CHAR_UNDEFINED && !keyChar.isISOControl()) {
                            CardputerKeyBindings.normalizeKeyToken(keyChar.toString())
                        } else {
                            null
                        }
                    }
                }
            }
        } ?: return null

        val keyChar = event.keyChar.takeUnless { it == KeyEvent.CHAR_UNDEFINED }
        return HardwareKeyEvent(
            keyToken = token,
            keyChar = keyChar,
            pressed = pressed,
            isShiftDown = event.isShiftDown,
        )
    }
}
