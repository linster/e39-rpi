"""CardputerZero Power Menu (#143):
- PowerMenuScreen visibility gated by MachineType.hasPowerMenu (visible in SettingsRootMenu
  on CARDPUTER_ZERO, hidden on E39).
- Confirmation side pane defaults focus to 'Cancel' so an accidental knob press never
  powers off or reboots the handheld.
- Confirming Power Off, Reboot, and Restart HMI records actions against
  FakeSystemPowerController and reports them via TestProbe and PowerDebugWindow.
- Unavailable capabilities render clear unavailable hints on desktop/dev systems.
"""

import pytest

POWER_WINDOW = "Power Control"


def test_cardputer_power_menu_and_confirmation(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    assert hmi.state().fake_power, "local uitest should run with useFakePower=true"
    hmi.reset_fake_power()
    try:
        # 1. Navigate to PowerMenuScreen via SettingsRootMenu on 320x170 LCD.
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Power$")
        hmi.wait_for(lambda s: s.screen == "PowerMenuScreen", "PowerMenuScreen open")
        hmi.wait_idle(from_now=True)
        texts = [t.text for t in hmi.texts()]
        for expected in ("Power Off", "Reboot", "Restart HMI"):
            assert expected in texts, f"Missing {expected!r} in {texts}"
        hmi.shot("power-menu-320x170")

        # 2. Power Off confirmation pane MUST default focus to Cancel so a single knob press cancels!
        hmi.select(r"^Power Off$")
        hmi.wait_for(lambda s: s.side_pane_open, "Power Off confirmation pane open")
        hmi.wait_idle(from_now=True)
        pane_texts = hmi.texts()
        cancel_items = [t for t in pane_texts if t.text == "Cancel"]
        assert cancel_items, f"Cancel missing from {[t.text for t in pane_texts]}"
        assert any(t.selected for t in cancel_items), (
            f"Cancel must be selected by default; got {[(t.text, t.selected) for t in pane_texts]}"
        )
        hmi.shot("power-off-confirm-cancel-default")

        # Single press cancels without invoking poweroff!
        hmi.press()
        hmi.wait_for(lambda s: not s.side_pane_open, "confirmation pane closed by Cancel")
        hmi.wait_idle(from_now=True)
        assert hmi.state().last_power_action == ""

        # 3. Confirm Power Off -> records "poweroff".
        hmi.select(r"^Power Off$")
        hmi.wait_for(lambda s: s.side_pane_open, "Power Off confirmation reopened")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Confirm Power Off$")
        hmi.wait_for(lambda s: s.last_power_action == "poweroff", "poweroff recorded")
        hmi.clear_notification()
        hmi.wait_idle(from_now=True)

        # 4. Confirm Reboot -> records "reboot".
        hmi.select(r"^Reboot$")
        hmi.wait_for(lambda s: s.side_pane_open, "Reboot confirmation open")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Confirm Reboot$")
        hmi.wait_for(lambda s: s.last_power_action == "reboot", "reboot recorded")
        hmi.clear_notification()
        hmi.wait_idle(from_now=True)

        # 5. Confirm Restart HMI -> records "restart_hmi".
        hmi.select(r"^Restart HMI$")
        hmi.wait_for(lambda s: s.side_pane_open, "Restart HMI confirmation open")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Confirm Restart HMI$")
        hmi.wait_for(lambda s: s.last_power_action == "restart_hmi", "restart_hmi recorded")
        hmi.clear_notification()
        hmi.wait_idle(from_now=True)

        st = hmi.state()
        assert list(st.power.action_history) == ["poweroff", "reboot", "restart_hmi"]

        # 6. PowerDebugWindow shows recorded history and capability toggles.
        hmi.open_debug_window(POWER_WINDOW)
        hmi.wait_idle(from_now=True)
        dbg_texts = [t.text for t in hmi.texts(window=POWER_WINDOW)]
        assert any("Mode: Fake" in t for t in dbg_texts), dbg_texts
        assert any("Last action: restart_hmi" in t for t in dbg_texts), dbg_texts
        hmi.shot("power-debug-window", window=POWER_WINDOW)
        hmi.close_debug_window(POWER_WINDOW)

        # 7. Unavailable system capabilities show clear unavailable hints.
        hmi.set_fake_power_capabilities(can_power_control=False, can_restart_hmi=False)
        hmi.wait_idle(from_now=True)
        unavail_texts = [t.text for t in hmi.texts()]
        assert any("Power Off (Unavailable)" in t for t in unavail_texts), unavail_texts
        assert any("Unavailable on this system" in t for t in unavail_texts), unavail_texts
        hmi.shot("power-menu-unavailable-320x170")
    finally:
        hmi.close_overlays()
        hmi.reset_fake_power()


def test_e39_hides_power_menu_in_settings(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.go("SettingsRootMenu")
    hmi.wait_idle(from_now=True)
    texts = [t.text for t in hmi.texts()]
    assert not any(t == "Power" for t in texts), texts
