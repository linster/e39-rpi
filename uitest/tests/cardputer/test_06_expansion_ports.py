"""CardputerZero Grove & 14-pin EXT Expansion Port Toggles (#148):
- SettingsRootMenu shows 'Expansion Ports' ONLY on MachineType.hasExpansionPortPower
  (visible on CARDPUTER_ZERO, hidden on E39).
- ExpansionPortsSettingsScreen toggles Grove 5V, EXT 5V, and function-mux switches
  via CheckBoxMenuItem and handles unavailable hardware gracefully.
- ExpansionPortsDebugWindow ('Expansion Ports') controls switch states & availability live.
"""

import pytest

PORTS_WINDOW = "Expansion Ports"


def test_cardputer_expansion_ports_toggles_and_debug_window(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    assert hmi.state().fake_expansion_ports, "local uitest should run with useFakeExpansionPorts=true"
    hmi.reset_fake_expansion_ports()
    try:
        # 1. Navigate SettingsRootMenu -> Expansion Ports at 320x170 (all switches start off).
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Expansion Ports$")
        hmi.wait_for(lambda state: state.screen == "ExpansionPortsSettingsScreen", "ExpansionPortsSettingsScreen open")
        hmi.wait_idle(from_now=True)
        ports = dict(hmi.state().expansion_ports)
        assert ports["grove_5v_out"] is False
        assert ports["ext_5v_out"] is False
        hmi.shot("expansion-ports-all-off-320x170")

        # 2. Enable Grove 5V Power -> state updates to True.
        hmi.select(r"Grove 5V Power")
        hmi.wait_for(lambda state: state.expansion_ports.get("grove_5v_out") is True, "Grove 5V enabled")
        hmi.wait_idle(from_now=True)
        hmi.shot("expansion-ports-grove-on-320x170")

        # 3. ExpansionPortsDebugWindow shows live state & Simulate Missing works cleanly.
        hmi.open_debug_window(PORTS_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.shot("expansion-ports-debug-window", window=PORTS_WINDOW)
        hmi.click(PORTS_WINDOW, "Simulate Missing")
        hmi.wait_for(lambda state: len(state.expansion_ports) == 0, "all switches marked missing")
        hmi.close_debug_window(PORTS_WINDOW)
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert any("Unavailable on this system" in text for text in texts), texts
    finally:
        hmi.reset_fake_expansion_ports()


def test_e39_hides_expansion_ports_in_settings(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.go("SettingsRootMenu")
    hmi.wait_idle(from_now=True)
    texts = [node.text for node in hmi.texts()]
    assert "Expansion Ports" not in texts, texts
    hmi.shot("e39-settings-no-expansion-ports-400x234")
