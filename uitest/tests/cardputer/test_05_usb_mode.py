"""CardputerZero USB Host / Device (Gadget) Mode (#144):
- SettingsRootMenu shows 'USB Mode' ONLY on MachineType.hasUsbModeSwitch
  (visible on CARDPUTER_ZERO, hidden on E39).
- UsbModeSettingsScreen shows current mode, VBUS 5V status, confirmation side pane
  (Cancel selected by default) when switching to/from USB Ethernet, usb0 IP, and
  updates the BottomBar 'ETH'/'USB' status chip (#142).
- UsbModeDebugWindow ('USB Mode') switches modes live.
"""

import pytest

USB_WINDOW = "USB Mode"


def usb_chip(hmi):
    return next((c for c in hmi.state().bottom_bar_chips if c.id == "usb_mode"), None)


def test_cardputer_usb_mode_settings_confirm_and_chip(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    assert hmi.state().fake_usb_mode, "local uitest should run with useFakeUsbMode=true"
    hmi.reset_fake_usb_mode()
    hmi.clear_notification()
    try:
        # 1. Navigate SettingsRootMenu -> USB Mode on 320x170 LCD.
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^USB Mode$")
        hmi.wait_for(lambda s: s.screen == "UsbModeSettingsScreen", "UsbModeSettingsScreen open")
        hmi.wait_idle(from_now=True)
        texts = [t.text for t in hmi.texts()]
        assert any("Active: USB Host" in t for t in texts), texts
        assert any("VBUS 5V Power: On" in t for t in texts), texts
        assert usb_chip(hmi) is None
        hmi.shot("usb-mode-host-320x170")

        # 2. Switch to USB Device (Ethernet / SSH) -> Cancel-default confirmation pane!
        hmi.select(r"USB Device \(Ethernet / SSH\)")
        hmi.wait_for(lambda s: s.side_pane_open, "USB switch confirmation pane open")
        hmi.wait_idle(from_now=True)
        pane_texts = hmi.texts()
        assert any(t.text == "Cancel" and t.selected for t in pane_texts), (
            f"Cancel must be selected by default: {[(t.text, t.selected) for t in pane_texts]}"
        )
        hmi.shot("usb-mode-confirm-ethernet-320x170")

        # Confirm switch -> GADGET_ETHERNET active, usb0 IP shown, ETH chip in BottomBar!
        hmi.select(r"^Confirm Switch$")
        hmi.wait_for(lambda s: s.usb_mode.mode == "GADGET_ETHERNET" and usb_chip(hmi) is not None,
                     "GADGET_ETHERNET active with ETH chip")
        hmi.clear_notification()
        hmi.wait_idle(from_now=True)
        texts = [t.text for t in hmi.texts()]
        assert any("USB Ethernet IP: 10.42.0.1" in t for t in texts), texts
        assert any("VBUS 5V Power: Off" in t for t in texts), texts
        chip = usb_chip(hmi)
        assert chip is not None and chip.label == "ETH" and chip.tone == "ACCENT" and chip.icon == "USB"
        hmi.shot("usb-mode-ethernet-active-320x170")

        # 3. UsbModeDebugWindow switches to Mass Storage live -> chip changes to 'USB'.
        hmi.open_debug_window(USB_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.click(USB_WINDOW, "Mass Storage")
        hmi.wait_for(lambda s: s.usb_mode.mode == "GADGET_STORAGE", "Mass Storage applied")
        assert usb_chip(hmi) is not None and usb_chip(hmi).label == "USB"
        hmi.shot("usb-mode-debug-window", window=USB_WINDOW)
        hmi.close_debug_window(USB_WINDOW)
    finally:
        hmi.close_overlays()
        hmi.clear_notification()
        hmi.reset_fake_usb_mode()


def test_e39_hides_usb_mode_setting_and_chip(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.set_fake_usb_mode(mode="GADGET_ETHERNET")
    try:
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        texts = [t.text for t in hmi.texts()]
        assert "USB Mode" not in texts, texts
        assert usb_chip(hmi) is None
        hmi.shot("e39-settings-no-usb-mode-400x234")
    finally:
        hmi.reset_fake_usb_mode()
