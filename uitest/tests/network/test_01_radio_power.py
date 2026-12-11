"""CardputerZero Wi-Fi / Bluetooth Radio Power & Airplane Mode (#149):
- NetworkSetupMenu shows 'Radio Power / Airplane' ONLY on MachineType.hasRadioPowerControls
  (visible on CARDPUTER_ZERO, hidden on E39).
- RadioPowerScreen toggles Wi-Fi, Bluetooth, and Airplane Mode (remembering/restoring
  prior radio states) and toggles the BottomBar 'AIR' status chip (#142).
- RadioPowerDebugWindow ('Radio Power') inspects & simulates radio/permission states live.
"""

import pytest

RADIO_WINDOW = "Radio Power"


def air_chip(hmi):
    return next((chip for chip in hmi.state().bottom_bar_chips if chip.id == "radio_airplane"), None)


def test_cardputer_radio_power_screen_and_airplane_chip(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    assert hmi.state().fake_radio_power, "local uitest should run with useFakeRadioPower=true"
    hmi.reset_fake_radio_power()
    try:
        # 1. NetworkSetupMenu shows 'Radio Power / Airplane' on CardputerZero (320x170).
        hmi.go("NetworkSetupMenu")
        hmi.wait_idle(from_now=True)
        setup_texts = [node.text for node in hmi.texts()]
        assert "Radio Power / Airplane" in setup_texts, setup_texts
        hmi.shot("network-setup-cardputer-320x170")

        # 2. Navigate to RadioPowerScreen -> radios on, AIR chip hidden.
        hmi.select(r"^Radio Power / Airplane$")
        hmi.wait_for(lambda state: state.screen == "RadioPowerScreen", "RadioPowerScreen open")
        hmi.wait_idle(from_now=True)
        assert air_chip(hmi) is None
        assert hmi.state().radio_power.wifi_enabled and hmi.state().radio_power.bt_enabled
        hmi.shot("radio-power-on-320x170")

        # 3. Turn Bluetooth OFF (leaving Wi-Fi ON).
        hmi.select(r"Bluetooth Radio")
        hmi.wait_for(lambda state: not state.radio_power.bt_enabled and state.radio_power.wifi_enabled, "BT off, Wi-Fi on")
        assert not hmi.state().radio_power.airplane_mode
        assert air_chip(hmi) is None

        # 4. Enable Airplane Mode -> both radios OFF and 'AIR' chip appears in BottomBar!
        hmi.select(r"Airplane Mode")
        hmi.wait_for(lambda state: state.radio_power.airplane_mode and air_chip(hmi) is not None, "Airplane Mode ON + AIR chip")
        hmi.wait_idle(from_now=True)
        chip = air_chip(hmi)
        assert chip is not None and chip.label == "AIR" and chip.tone == "ACCENT" and chip.icon == "AIRPLANE"
        hmi.shot("radio-power-airplane-320x170")

        # 5. Disable Airplane Mode -> restores Wi-Fi ON while keeping Bluetooth OFF!
        hmi.select(r"Airplane Mode")
        hmi.wait_for(
            lambda state: not state.radio_power.airplane_mode and state.radio_power.wifi_enabled and not state.radio_power.bt_enabled,
            "Airplane Mode OFF restored Wi-Fi only",
        )
        assert air_chip(hmi) is None

        # 6. RadioPowerDebugWindow toggles Airplane Mode live.
        hmi.open_debug_window(RADIO_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.click(RADIO_WINDOW, "Airplane On")
        hmi.wait_for(lambda state: state.radio_power.airplane_mode, "RadioPowerDebugWindow Airplane On")
        hmi.shot("radio-power-debug-window", window=RADIO_WINDOW)
        hmi.close_debug_window(RADIO_WINDOW)
    finally:
        hmi.reset_fake_radio_power()


def test_e39_hides_radio_power_entry_on_network_setup(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.go("NetworkSetupMenu")
    hmi.wait_idle(from_now=True)
    texts = [node.text for node in hmi.texts()]
    assert "Radio Power / Airplane" not in texts, texts
    assert air_chip(hmi) is None
    hmi.shot("network-setup-e39-400x234")
