"""Surface RT detachable Type Cover keyboard attachment & fallback (#280):
- Defaults to detached (physical_keyboard_connected=False) -> opens on-screen knob/touch
  keyboard (FULL / NUMERIC / TELEPHONE / TIME_PICKER) with manual "Phys Kbd" escape hatch.
- Live attach via SetPhysicalKeyboardAttached RPC and via the bridge state file
  (E39_KEYBOARD_ATTACHED_FILE) reactively switches open keyboard panes while preserving draft text.
- Manual escape hatch ("On-Screen Kbd" / "Phys Kbd") works with knob and touch in both directions.
- Auto-switches from on-screen keyboard to physical entry when a real keystroke arrives.
- Hides keyboard modifier chips when detached; shows them when attached.
- OOBE Welcome screen shows knob hint when detached, keyboard hint when attached.
"""

import os
import pytest


def _texts(hmi):
    return [node.text for node in hmi.texts()]


def test_surface_rt_detachable_keyboard_live_attach_fallback_and_escape_hatch(hmi, target):
    if hmi.state().machine_type != "SURFACE_RT":
        pytest.skip("run with --machine-type surface-rt --display surface-rt")

    try:
        # 0. Starts safely detached when Type Cover attachment is unknown.
        st = hmi.state()
        assert not st.physical_keyboard_connected, st

        # 1. OOBE Welcome screen avoids assuming a Type Cover is attached.
        hmi.go("OobeWelcomeScreen")
        hmi.wait_for(lambda s: s.screen == "OobeWelcomeScreen", "OobeWelcomeScreen open")
        hmi.wait_idle(from_now=True)
        oobe_detached = _texts(hmi)
        assert any("Turn the knob to highlight, press to select." in t for t in oobe_detached), oobe_detached
        hmi.shot("surface-rt-oobe-detached")

        # 2. Modifier chip stays hidden while detached even if CAPS is set.
        hmi.set_fake_keyboard_modifiers(caps_lock=True)
        hmi.wait_idle(from_now=True)
        assert not any(c.id == "keyboard_modifiers" for c in hmi.state().bottom_bar_chips), hmi.state().bottom_bar_chips

        # 3. Open FULL keyboard while detached -> on-screen QWERTY keyboard with "Phys Kbd" escape hatch.
        hmi.go("DebugHmiKeyboard")
        hmi.wait_for(lambda s: s.screen == "DebugHmiKeyboard", "DebugHmiKeyboard open")
        hmi.wait_idle(from_now=True)

        hmi.select(r"^Open Keyboard Type FULL$")
        hmi.wait_for(lambda s: s.keyboard_open, "Surface RT detached OSK open")
        hmi.wait_idle(from_now=True)
        osk_texts = _texts(hmi)
        assert any(t == "q" for t in osk_texts), osk_texts
        assert any(t == "Phys Kbd" for t in osk_texts), osk_texts
        hmi.shot("surface-rt-osk-full-detached")

        # 4. Snap Type Cover on via RPC while keyboard is open -> reactively switches to physical pane!
        st = hmi.set_physical_keyboard_attached(True)
        assert st.physical_keyboard_connected
        hmi.wait_idle(from_now=True)
        phys_texts = _texts(hmi)
        assert any(t == "On-Screen Kbd" for t in phys_texts), phys_texts
        assert not any(t == "q" for t in phys_texts), phys_texts
        # Modifier chip (CAPS set earlier) now appears while attached.
        assert any(c.id == "keyboard_modifiers" and c.label == "CAPS" for c in hmi.state().bottom_bar_chips), hmi.state().bottom_bar_chips
        hmi.set_fake_keyboard_modifiers(caps_lock=False)
        hmi.wait_idle(from_now=True)

        # Type text on physical keyboard and take screenshot.
        for key in ("H", "I"):
            hmi.send_hardware_key(key, wait_for_idle=False)
        hmi.wait_idle(from_now=True)
        assert any(t == "hi" for t in _texts(hmi)), _texts(hmi)
        hmi.shot("surface-rt-physical-kbd-attached")

        # 5. Manual knob escape hatch: "On-Screen Kbd" switches back to OSK preserving "hi"!
        hmi.select(r"^On-Screen Kbd$")
        hmi.wait_idle(from_now=True)
        back_osk = _texts(hmi)
        assert any(t == "q" for t in back_osk), back_osk
        assert any(t == "hi" for t in back_osk), back_osk

        # 6. Manual switch back to physical pane via "Phys Kbd" key preserving "hi"!
        hmi.select(r"^Phys Kbd$")
        hmi.wait_idle(from_now=True)
        assert any(t == "On-Screen Kbd" for t in _texts(hmi)), _texts(hmi)
        assert any(t == "hi" for t in _texts(hmi)), _texts(hmi)

        # Detach via RPC while open -> reactively switches back to OSK and hides modifier chip.
        hmi.set_physical_keyboard_attached(False)
        hmi.wait_idle(from_now=True)
        assert any(t == "q" for t in _texts(hmi)), _texts(hmi)
        assert any(t == "hi" for t in _texts(hmi)), _texts(hmi)

        # 7. Auto-switch when a real keystroke arrives while OSK is open (no dropped keystrokes).
        hmi.send_hardware_key("3", wait_for_idle=False)
        hmi.send_hardware_key("9")
        hmi.wait_idle(from_now=True)
        auto_texts = _texts(hmi)
        assert any(t == "On-Screen Kbd" for t in auto_texts), auto_texts
        assert any(t == "hi39" for t in auto_texts), auto_texts
        hmi.send_hardware_key("ENTER")
        hmi.wait_for(lambda s: not s.keyboard_open, "FULL submitted after auto-switch")
        hmi.wait_idle(from_now=True)
        assert any("Entered: hi39" in t for t in _texts(hmi)), _texts(hmi)

        # 8. Bridge state file (/run/e39rpi-keyboard/attached -> E39_KEYBOARD_ATTACHED_FILE) reactive polling.
        attached_file = getattr(target, "keyboard_attached_file", None)
        if attached_file:
            hmi.set_physical_keyboard_attached(clear_override=True)
            hmi.wait_for(lambda s: not s.physical_keyboard_connected, "back to file detection (detached)")

            with open(attached_file, "w") as f:
                f.write("1\n")
            hmi.wait_for(lambda s: s.physical_keyboard_connected, "bridge file '1' detected", timeout_s=5)

            # Verify OOBE Welcome screen now reflects attached physical keyboard!
            hmi.go("OobeWelcomeScreen")
            hmi.wait_for(lambda s: s.screen == "OobeWelcomeScreen", "OobeWelcomeScreen attached")
            hmi.wait_idle(from_now=True)
            assert any("Left [1]" in t for t in _texts(hmi)), _texts(hmi)
            hmi.shot("surface-rt-oobe-attached")

            with open(attached_file, "w") as f:
                f.write("0\n")
            hmi.wait_for(lambda s: not s.physical_keyboard_connected, "bridge file '0' detected", timeout_s=5)
            os.remove(attached_file)
    finally:
        hmi.reset_cardputer_keyboard()
