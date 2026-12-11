"""CardputerZero Hardware Backlight Brightness, Hotkeys & Idle Screen Timeout (#145):
- BacklightSettingsScreen (gated by MachineType.hasHardwareBacklight on CARDPUTER_ZERO)
  provides hardware brightness slider (5..100 step 5), idle screen timeout picker, and
  keep-screen-on-during-media toggle.
- Hardware brightness hotkeys adjust brightness by +/-10% and show the transient
  BrightnessOsdBanner overlay over BMWMainMenu.
- Idle blank disables knob listeners and renders a black scrim; the first wake press
  restores the screen and is consumed without clicking the underlying menu item.
- BacklightDebugWindow ('Backlight & Timeout') inspects & simulates dim/blank/wake live.
- E39 (400x234) keeps software BrightnessCompensationScreen untouched in SettingsRootMenu.
"""

import pytest

BACKLIGHT_WINDOW = "Backlight & Timeout"


def test_cardputer_backlight_settings_hotkeys_blank_and_wake(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    assert hmi.state().fake_backlight, "local uitest should run with backlightConfig.useFakeData=true"
    hmi.reset_fake_backlight()
    try:
        # 1. SettingsRootMenu shows 'Backlight & Timeout' (not E39 'Brightness') on CardputerZero.
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        root_texts = [node.text for node in hmi.texts()]
        assert "Backlight & Timeout" in root_texts, root_texts
        assert "Brightness" not in root_texts, root_texts

        hmi.select(r"^Backlight & Timeout$")
        hmi.wait_for(lambda state: state.screen == "BacklightSettingsScreen", "BacklightSettingsScreen open")
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert any("Brightness: 75%" in text for text in texts), texts
        assert any("Screen Timeout: 1 min" in text for text in texts), texts
        hmi.shot("backlight-settings-320x170")

        # 2. Open hardware brightness slider (5..100 step 5) and verify overlay at 320x170.
        hmi.select(r"^Brightness: 75%$")
        hmi.wait_for(lambda state: state.modal_menu_open, "brightness slider open")
        hmi.wait_idle(from_now=True)
        hmi.shot("backlight-slider-320x170")
        hmi.close_overlays()
        hmi.wait_idle(from_now=True)

        # 3. Pick Screen Timeout -> 30 sec.
        hmi.select(r"^Screen Timeout:")
        hmi.wait_for(lambda state: state.side_pane_open, "timeout picker open")
        hmi.wait_idle(from_now=True)
        hmi.select(r"30 sec")
        hmi.wait_for(lambda state: not state.side_pane_open and state.backlight.timeout_seconds == 30, "timeout updated to 30s")

        # 4. Brightness hotkey over BMWMainMenu adjusts +10% (75 -> 85%) and shows transient OSD!
        hmi.go_root()
        hmi.wait_idle(from_now=True)
        hmi.trigger_idle_blank("BRIGHTNESS_UP")
        hmi.wait_for(lambda state: state.backlight.percent == 85 and state.backlight.osd_visible, "Brightness+ OSD visible")
        hmi.wait_idle(from_now=True)
        osd_texts = [node.text for node in hmi.texts()]
        assert any("Backlight" in text for text in osd_texts), osd_texts
        assert any("85%" in text for text in osd_texts), osd_texts
        hmi.shot("backlight-hotkey-osd-320x170")

        # 5. Idle blank -> disables knob listeners; first knob press wakes & is consumed (stays on BMWMainMenu!).
        hmi.trigger_idle_blank("BLANK")
        hmi.wait_for(lambda state: not state.backlight.screen_on and not state.main_knob_listener, "screen blanked & knob disabled")
        hmi.press()
        hmi.wait_for(lambda state: state.backlight.screen_on and state.main_knob_listener, "screen woke on first press")
        hmi.wait_idle(from_now=True)
        st = hmi.state()
        assert st.screen == "BMWMainMenu", f"Waking press should be consumed, not navigate to {st.screen}"
        assert st.backlight.wake_consumed_count >= 1

        # 6. BacklightDebugWindow simulates Force Dim cleanly.
        hmi.open_debug_window(BACKLIGHT_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.click(BACKLIGHT_WINDOW, "Force Dim")
        hmi.wait_for(lambda state: state.backlight.dimmed, "Force Dim applied")
        hmi.shot("backlight-debug-window", window=BACKLIGHT_WINDOW)
        hmi.close_debug_window(BACKLIGHT_WINDOW)
    finally:
        hmi.close_overlays()
        hmi.reset_fake_backlight()


def test_e39_keeps_brightness_compensation_unchanged(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.go("SettingsRootMenu")
    hmi.wait_idle(from_now=True)
    texts = [node.text for node in hmi.texts()]
    assert "Brightness" in texts, texts
    assert "Backlight & Timeout" not in texts, texts

    hmi.select(r"^Brightness$")
    hmi.wait_for(lambda state: state.screen == "BrightnessCompensationScreen", "E39 BrightnessCompensationScreen")
    hmi.wait_idle(from_now=True)
    hmi.shot("e39-brightness-compensation-400x234")
