"""CardputerZero physical keyboard navigation, configurable thumb-key bindings
(1=Left, 2=Prev, 3=Next, 9=Click, 0=Right), keyboard-open suppression,
CardputerKeyboardSettingsScreen, HardwareKeyboardDebugWindow, and the real
Dagger-bound KeyboardModifierStatusChipProvider (#147).
"""

import re
import pytest

KBD_DEBUG_WINDOW = "Cardputer Keyboard"


def modifier_chip_label(state):
    chip = next((chip for chip in state.bottom_bar_chips if chip.id == "keyboard_modifiers"), None)
    return chip.label if chip is not None else None


def test_cardputer_thumb_keys_settings_suppression_and_modifier_chip(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    hmi.go_root()
    hmi.wait_idle(from_now=True)

    # 1. Navigate BMWMainMenu using thumb keys: '0' = Knob Right, '1' = Knob Left, '9' = Knob Click.
    start_sel = hmi.selected()
    r_right = hmi.send_hardware_key("0")
    assert r_right.consumed and "RIGHT" in r_right.mapped_input_event, r_right
    after_right = hmi.selected()
    assert after_right != start_sel, (start_sel, after_right)

    r_left = hmi.send_hardware_key("1")
    assert r_left.consumed and "LEFT" in r_left.mapped_input_event, r_left
    assert hmi.selected() == start_sel

    # Media thumb keys: '2' = PrevTrack, '3' = NextTrack.
    r_prev = hmi.send_hardware_key("2")
    assert r_prev.consumed and "PrevTrack" in r_prev.mapped_input_event, r_prev
    r_next = hmi.send_hardware_key("3")
    assert r_next.consumed and "NextTrack" in r_next.mapped_input_event, r_next

    # Navigate to Settings using '0' (Knob Right) and open it using '9' (Knob Click).
    for _ in range(20):
        if hmi.selected() == "Settings":
            break
        hmi.send_hardware_key("0")
    assert hmi.selected() == "Settings"
    r_click = hmi.send_hardware_key("9")
    assert r_click.consumed and "NavKnobPressed" in r_click.mapped_input_event
    hmi.wait_for(lambda state: state.screen == "SettingsRootMenu", "SettingsRootMenu via thumb key 9")
    hmi.wait_idle(from_now=True)

    # 2. Cardputer Keyboard entry is visible in SettingsRootMenu on CARDPUTER_ZERO.
    hmi.select(r"^Cardputer Keyboard$")
    hmi.wait_for(lambda state: state.screen == "CardputerKeyboardSettingsScreen", "CardputerKeyboardSettingsScreen")
    hmi.wait_idle(from_now=True)
    texts = [node.text for node in hmi.texts()]
    assert any("Knob Left: [1]" in text for text in texts), texts
    assert any("Prev Track: [2]" in text for text in texts), texts
    assert any("Next Track: [3]" in text for text in texts), texts
    assert any("Knob Click: [9]" in text for text in texts), texts
    assert any("Knob Right: [0]" in text for text in texts), texts
    hmi.shot("cardputer-kbd-settings-default")

    # 3. Rebind Knob Left from '1' to 'Q' via the settings screen side pane.
    hmi.select(r"^Knob Left: \[1\]$")
    hmi.wait_for(lambda state: state.side_pane_open, "key picker side pane")
    hmi.wait_idle(from_now=True)
    hmi.shot("cardputer-kbd-key-picker")
    hmi.select(r"^Q$")
    hmi.wait_for(lambda state: not state.side_pane_open, "key picker closed")
    hmi.wait_idle(from_now=True)
    assert any("Knob Left: [Q]" in node.text for node in hmi.texts())
    hmi.shot("cardputer-kbd-settings-rebound-q")

    # Verify '1' is no longer mapped and 'Q' now triggers Knob Left!
    r_old = hmi.send_hardware_key("1")
    assert not r_old.consumed, r_old
    r_new = hmi.send_hardware_key("Q")
    assert r_new.consumed and "LEFT" in r_new.mapped_input_event, r_new

    # Reset back to defaults via the UI.
    hmi.select(r"^Reset to Defaults$")
    hmi.wait_for(lambda state: state.side_pane_open, "reset confirm pane")
    hmi.select(r"^Reset Defaults$")
    hmi.wait_for(lambda state: not state.side_pane_open, "reset confirmed")
    hmi.wait_idle(from_now=True)
    assert any("Knob Left: [1]" in node.text for node in hmi.texts())

    # 4. When a text prompt IS open on CARDPUTER_ZERO, thumb keys 1/2/3/9/0 type
    #    digits into CardputerPhysicalKeyboardPane instead of triggering nav events (#147, #156).
    hmi.go("DebugHmiKeyboard")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Open Keyboard Type FULL$")
    hmi.wait_for(lambda state: state.keyboard_open, "keyboard open")
    hmi.wait_idle(from_now=True)
    for key in ("1", "2", "3", "9", "0"):
        res = hmi.send_hardware_key(key, wait_for_idle=False)
        assert res.mapped_input_event == "", f"thumb key {key} must not map to InputEvent while keyboard is open"
    hmi.wait_idle(from_now=True)
    assert any(node.text == "12390" for node in hmi.texts()), [node.text for node in hmi.texts()]
    hmi.send_hardware_key("ESCAPE")
    hmi.wait_for(lambda state: not state.keyboard_open, "keyboard closed")

    # 5. Real Dagger-bound KeyboardModifierStatusChipProvider renders FN / FN+CAPS in BottomBar!
    hmi.go_root()
    hmi.wait_idle(from_now=True)
    assert modifier_chip_label(hmi.state()) is None

    hmi.send_hardware_key("FN")
    hmi.wait_for(lambda state: modifier_chip_label(state) == "FN", "FN chip in BottomBar")
    hmi.wait_idle(from_now=True)
    assert any(node.text == "FN" for node in hmi.texts())
    hmi.shot("cardputer-bottombar-chip-fn")

    hmi.send_hardware_key("CAPS_LOCK")
    hmi.wait_for(lambda state: modifier_chip_label(state) == "FN+CAPS", "FN+CAPS chip in BottomBar")
    hmi.wait_idle(from_now=True)
    hmi.shot("cardputer-bottombar-chip-fn-caps")

    # 6. HardwareKeyboardDebugWindow live toggle & inspection.
    hmi.open_debug_window(KBD_DEBUG_WINDOW)
    hmi.wait_idle(from_now=True)
    hmi.click(KBD_DEBUG_WINDOW, "Toggle SYM")
    hmi.wait_for(lambda state: modifier_chip_label(state) == "SYM+CAPS", "SYM+CAPS chip via debug window")
    hmi.shot("cardputer-kbd-debug-window", window=KBD_DEBUG_WINDOW)
    hmi.click(KBD_DEBUG_WINDOW, "Clear Modifiers")
    hmi.wait_for(lambda state: modifier_chip_label(state) is None, "modifiers cleared via debug window")
    hmi.close_debug_window(KBD_DEBUG_WINDOW)


def test_e39_hides_cardputer_keyboard_settings_and_ignores_thumb_keys(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.go_root()
    hmi.wait_idle(from_now=True)
    for key in ("1", "2", "3", "9", "0"):
        res = hmi.send_hardware_key(key, wait_for_idle=False)
        assert not res.consumed, f"E39 must not consume Cardputer thumb key {key}"

    # Modifier chip stays hidden on E39 (supportedOn(E39) == false).
    hmi.set_fake_keyboard_modifiers(fn_active=True, caps_lock=True)
    hmi.wait_idle(from_now=True)
    assert modifier_chip_label(hmi.state()) is None

    # Cardputer Keyboard settings entry is absent on E39.
    hmi.go("SettingsRootMenu")
    hmi.wait_idle(from_now=True)
    all_texts = [node.text for node in hmi.texts()]
    assert not any("Cardputer Keyboard" in text for text in all_texts), all_texts
    hmi.shot("e39-settings-no-cardputer-kbd")
