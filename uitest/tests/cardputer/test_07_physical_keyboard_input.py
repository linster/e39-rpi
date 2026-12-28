"""CardputerZero dedicated physical-keyboard text input composable (#156):
- FULL (including thumb-key digits 1/2/3/9/0, cursor movement, Backspace, Enter submit, Esc cancel)
- NUMERIC (rejects letters, accepts digits)
- TELEPHONE
- TIME_PICKER (tolerant 12h/24h live parsed preview + keyboard-navigable quarter-hour & AM/PM presets)
- FULL Multiline (Shift+Enter inserts newline, Enter submits)
- E39 regression confirming rotary OSK is unchanged when MachineType.hasPhysicalKeyboard is false.
"""

import pytest


def _texts(hmi):
    return [node.text for node in hmi.texts()]


def test_cardputer_physical_keyboard_modes_and_smart_time_picker(hmi, request):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero")

    display_opt = request.config.getoption("--display")
    tag = "1920x1080" if display_opt == "hdmi-1080p" else "320x170"

    hmi.go("DebugHmiKeyboard")
    hmi.wait_for(lambda state: state.screen == "DebugHmiKeyboard", "DebugHmiKeyboard open")
    hmi.wait_idle(from_now=True)

    # 1. FULL mode: type letters + thumb-key digits 1/2/3/9/0, verify submission
    hmi.select(r"^Open Keyboard Type FULL$")
    hmi.wait_for(lambda state: state.keyboard_open, "FULL physical keyboard open")
    hmi.wait_idle(from_now=True)

    for key in ("H", "I", "SPACE", "1", "2", "3", "9", "0"):
        res = hmi.send_hardware_key(key, wait_for_idle=False)
        assert res.mapped_input_event == "", f"key {key} unexpectedly mapped to {res.mapped_input_event}"
    hmi.wait_idle(from_now=True)
    visible = _texts(hmi)
    assert any(text == "hi 12390" for text in visible), visible
    hmi.shot(f"physical-kbd-full-{tag}")

    # Test Backspace + Enter submit
    hmi.send_hardware_key("BACKSPACE")
    hmi.wait_idle(from_now=True)
    assert any(text == "hi 1239" for text in _texts(hmi)), _texts(hmi)
    hmi.send_hardware_key("ENTER")
    hmi.wait_for(lambda state: not state.keyboard_open, "FULL submitted")
    hmi.wait_idle(from_now=True)
    assert any("Entered: hi 1239" in text for text in _texts(hmi)), _texts(hmi)

    # 2. NUMERIC mode: rejects letters, accepts digits, Esc cancels without overwriting
    hmi.select(r"^Open Keyboard Type NUMERIC$")
    hmi.wait_for(lambda state: state.keyboard_open, "NUMERIC open")
    hmi.wait_idle(from_now=True)
    for key in ("4", "A", "2", "Z", "0"):
        hmi.send_hardware_key(key, wait_for_idle=False)
    hmi.wait_idle(from_now=True)
    assert any(text == "420" for text in _texts(hmi)), _texts(hmi)
    hmi.shot(f"physical-kbd-numeric-{tag}")
    hmi.send_hardware_key("ESCAPE")
    hmi.wait_for(lambda state: not state.keyboard_open, "NUMERIC cancelled")
    hmi.wait_idle(from_now=True)
    assert any("Entered: hi 1239" in text for text in _texts(hmi)), _texts(hmi)

    # 3. TELEPHONE mode
    hmi.select(r"^Open Keyboard Type TELEPHONE$")
    hmi.wait_for(lambda state: state.keyboard_open, "TELEPHONE open")
    hmi.wait_idle(from_now=True)
    for key in ("PLUS", "1", "MINUS", "5", "5", "5", "A"):
        hmi.send_hardware_key(key, wait_for_idle=False)
    hmi.wait_idle(from_now=True)
    assert any(text == "+1-555" for text in _texts(hmi)), _texts(hmi)
    hmi.shot(f"physical-kbd-telephone-{tag}")
    hmi.send_hardware_key("ESCAPE")
    hmi.wait_for(lambda state: not state.keyboard_open, "TELEPHONE cancelled")
    hmi.wait_idle(from_now=True)

    # 4. Smart TIME_PICKER: type '9', use DOWN/RIGHT/ENTER to pick :30 and PM, verify live preview!
    hmi.select(r"^Open Keyboard Type TIME_PICKER$")
    hmi.wait_for(lambda state: state.keyboard_open, "TIME_PICKER open")
    hmi.wait_idle(from_now=True)
    hmi.send_hardware_key("9", wait_for_idle=False)
    # Focus preset bar, move right twice (:00 -> :15 -> :30), press Enter
    hmi.send_hardware_key("DOWN", wait_for_idle=False)
    hmi.send_hardware_key("RIGHT", wait_for_idle=False)
    hmi.send_hardware_key("RIGHT", wait_for_idle=False)
    hmi.send_hardware_key("ENTER", wait_for_idle=False)
    # Focus preset bar again, move to PM (index 5: +3 steps), press Enter
    hmi.send_hardware_key("DOWN", wait_for_idle=False)
    hmi.send_hardware_key("RIGHT", wait_for_idle=False)
    hmi.send_hardware_key("RIGHT", wait_for_idle=False)
    hmi.send_hardware_key("RIGHT", wait_for_idle=False)
    hmi.send_hardware_key("ENTER")
    hmi.wait_idle(from_now=True)
    time_texts = _texts(hmi)
    assert any(text == "9:30 PM" for text in time_texts), time_texts
    assert any("21:30 (9:30 PM)" in text for text in time_texts), time_texts
    hmi.shot(f"physical-kbd-time-picker-{tag}")
    hmi.send_hardware_key("ENTER")
    hmi.wait_for(lambda state: not state.keyboard_open, "TIME_PICKER submitted")
    hmi.wait_idle(from_now=True)
    assert any("Entered: 9:30 PM" in text for text in _texts(hmi)), _texts(hmi)

    # 5. Multiline FULL mode: Shift+Enter inserts newlines, UP/DOWN navigate lines (#81), Enter submits
    hmi.select(r"^Open Keyboard Type FULL \(Multiline\)$")
    hmi.wait_for(lambda state: state.keyboard_open, "MULTILINE open")
    hmi.wait_idle(from_now=True)
    for line_num in ("1", "2", "3", "4", "5", "6"):
        hmi.send_hardware_key("L", wait_for_idle=False)
        hmi.send_hardware_key(line_num, wait_for_idle=False)
        if line_num != "6":
            hmi.set_fake_keyboard_modifiers(shift_active=True)
            hmi.send_hardware_key("ENTER", wait_for_idle=False)
            hmi.set_fake_keyboard_modifiers(shift_active=False)
    hmi.wait_idle(from_now=True)
    expected_six_lines = "l1\nl2\nl3\nl4\nl5\nl6"
    multi_texts = _texts(hmi)
    assert any(text == expected_six_lines for text in multi_texts), multi_texts
    hmi.shot(f"physical-kbd-multiline-bottom-{tag}")

    # Press UP 5 times to return to line 1 (end of "l1"), insert 'x', verify edit & top scroll
    for _ in range(5):
        hmi.send_hardware_key("UP", wait_for_idle=False)
    hmi.send_hardware_key("X")
    hmi.wait_idle(from_now=True)
    expected_edited = "l1x\nl2\nl3\nl4\nl5\nl6"
    assert any(text == expected_edited for text in _texts(hmi)), _texts(hmi)
    hmi.shot(f"physical-kbd-multiline-top-{tag}")

    hmi.send_hardware_key("ENTER")
    hmi.wait_for(lambda state: not state.keyboard_open, "MULTILINE submitted")
    hmi.wait_idle(from_now=True)
    assert any(f"Entered: {expected_edited}" in text for text in _texts(hmi)), _texts(hmi)


def test_e39_keeps_rotary_on_screen_keyboard(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("E39 regression test")

    hmi.go("DebugHmiKeyboard")
    hmi.wait_for(lambda state: state.screen == "DebugHmiKeyboard", "DebugHmiKeyboard open")
    hmi.wait_idle(from_now=True)

    hmi.select(r"^Open Keyboard Type FULL$")
    hmi.wait_for(lambda state: state.keyboard_open, "E39 rotary OSK open")
    hmi.wait_idle(from_now=True)
    texts = _texts(hmi)
    assert any(text == "Cancel" for text in texts), texts
    assert any(text == "q" for text in texts), texts
    hmi.shot("e39-rotary-osk-regression-400x234")
    hmi.select(r"^Cancel$")
    hmi.wait_for(lambda state: not state.keyboard_open, "E39 rotary OSK closed")
