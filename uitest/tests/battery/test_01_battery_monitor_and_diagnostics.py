"""CardputerZero Battery Monitor, BottomBar Chip & Diagnostics (#128, #151):
- BatteryStatusChipProvider displays '82%' (NORMAL), '60%' (ACCENT + charging icon),
  '15%' (WARNING), and '3%' (CRITICAL) in BottomBar on CARDPUTER_ZERO, and stays hidden on E39.
- BatteryMonitorService posts low-battery notifications at <= 20% and <= 3% discharging.
- BatteryDiagnosticsScreen displays live telemetry (discharging, charging, and graceful '—'
  when optional sysfs attributes are absent) and is gated by MachineType.hasBattery.
- BatteryDebugWindow simulates battery presets live.
"""

import pytest

BATTERY_WINDOW = "Battery Simulator"


def battery_chip(hmi):
    return next((chip for chip in hmi.state().bottom_bar_chips if chip.id == "battery"), None)


def test_cardputer_battery_chip_warnings_and_diagnostics(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    assert hmi.state().fake_battery, "local uitest should run with useFakeBattery=true"
    hmi.reset_fake_battery()
    hmi.clear_notification()
    try:
        # 1. Main menu on 320x170 LCD shows default 82% NORMAL battery chip.
        hmi.go_root()
        hmi.wait_idle(from_now=True)
        chip = battery_chip(hmi)
        assert chip is not None, f"Expected battery chip, got {hmi.state().bottom_bar_chips}"
        assert chip.label == "82%"
        assert chip.tone == "NORMAL"
        assert chip.icon == "BATTERY"
        hmi.shot("battery-chip-normal-82")

        # 2. Navigate SettingsRootMenu -> Battery -> live discharging telemetry.
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Battery$")
        hmi.wait_for(lambda state: state.screen == "BatteryDiagnosticsScreen", "BatteryDiagnosticsScreen open")
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert any("82% — Discharging" in text for text in texts), texts
        assert any("3.85 V" in text and "-450 mA" in text for text in texts), texts
        assert any("26.0 °C" in text and "Good" in text for text in texts), texts
        hmi.shot("battery-diagnostics-discharging-82")

        # 3. Switch to Charging 60% -> ACCENT chip + BATTERY_CHARGING icon + live diagnostics update.
        hmi.set_fake_battery(
            present=True, capacity_percent=60, charge_state="CHARGING",
            voltage_mv=4050, current_ma=800, temp_decic=295,
        )
        hmi.wait_idle(from_now=True)
        chip = battery_chip(hmi)
        assert chip is not None and chip.label == "60%" and chip.tone == "ACCENT" and chip.icon == "BATTERY_CHARGING"
        texts = [node.text for node in hmi.texts()]
        assert any("60% — Charging" in text for text in texts), texts
        assert any("4.05 V" in text and "+800 mA" in text for text in texts), texts
        hmi.shot("battery-diagnostics-charging-60")

        # 4. Partial attributes (e.g. test_power) -> graceful '—' rows.
        hmi.set_fake_battery(
            present=True, capacity_percent=75, charge_state="DISCHARGING",
            device_name="test_battery", omit_optional_telemetry=True,
        )
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert any("75% — Discharging" in text for text in texts), texts
        assert any("Power: —" in text for text in texts), texts
        assert any("Temp / Health: —" in text for text in texts), texts
        hmi.shot("battery-diagnostics-partial")

        # 5. Low battery reminder <= 20% -> WARNING chip + Battery Low notification.
        hmi.go_root()
        hmi.wait_idle(from_now=True)
        hmi.set_fake_battery(
            present=True, capacity_percent=15, charge_state="DISCHARGING",
            voltage_mv=3550, current_ma=-520, temp_decic=270,
        )
        hmi.wait_for(
            lambda state: state.notification.visible and "Battery Low (15%)" in state.notification.top_text,
            "Battery Low (15%) notification",
        )
        hmi.wait_idle(from_now=True)
        chip = battery_chip(hmi)
        assert chip is not None and chip.label == "15%" and chip.tone == "WARNING"
        hmi.shot("battery-warning-15")
        hmi.clear_notification()

        # 6. Critical battery <= 3% -> CRITICAL chip + Battery Critical notification.
        hmi.set_fake_battery(
            present=True, capacity_percent=3, charge_state="DISCHARGING",
            voltage_mv=3320, current_ma=-560, temp_decic=280,
        )
        hmi.wait_for(
            lambda state: state.notification.visible and "Battery Critical (3%)" in state.notification.top_text,
            "Battery Critical (3%) notification",
        )
        hmi.wait_idle(from_now=True)
        chip = battery_chip(hmi)
        assert chip is not None and chip.label == "3%" and chip.tone == "CRITICAL"
        hmi.shot("battery-critical-3")
        hmi.clear_notification()

        # 7. BatteryDebugWindow presets update live state.
        hmi.open_debug_window(BATTERY_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.click(BATTERY_WINDOW, "Charging 60%")
        hmi.wait_for(
            lambda state: state.battery.capacity_percent == 60 and state.battery.charge_state == "CHARGING",
            "BatteryDebugWindow preset applied",
        )
        hmi.shot("battery-debug-window", window=BATTERY_WINDOW)
        hmi.close_debug_window(BATTERY_WINDOW)
    finally:
        hmi.clear_notification()
        hmi.reset_fake_battery()


def test_e39_hides_battery_chip_and_diagnostics_setting(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.go_root()
    hmi.wait_idle(from_now=True)
    # BatteryStatusChipProvider.supportedOn(E39) == false -> chip stays hidden on E39.
    assert not any(chip.id == "battery" for chip in hmi.state().bottom_bar_chips)
    hmi.shot("e39-no-battery-chip")

    hmi.go("SettingsRootMenu")
    hmi.wait_idle(from_now=True)
    texts = [node.text for node in hmi.texts()]
    assert not any(text == "Battery" for text in texts), texts
