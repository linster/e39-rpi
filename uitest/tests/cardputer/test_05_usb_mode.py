"""CardputerZero USB Host / USB Ethernet (SSH & SFTP) Mode (#144):
- SettingsRootMenu shows 'USB Mode' ONLY on MachineType.hasUsbModeSwitch
  (visible on CARDPUTER_ZERO, hidden on E39).
- UsbModeSettingsScreen shows current mode, VBUS 5V status, confirmation side pane
  (Cancel selected by default) when switching between USB Host and USB Ethernet,
  live usb0 IP & SSH/SFTP address, and updates the BottomBar 'ETH' status chip (#142).
- UsbModeDebugWindow ('USB Mode') switches modes live.
"""

import pytest

USB_WINDOW = "USB Mode"


def usb_chip(hmi):
    return next((chip for chip in hmi.state().bottom_bar_chips if chip.id == "usb_mode"), None)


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
        hmi.wait_for(lambda state: state.screen == "UsbModeSettingsScreen", "UsbModeSettingsScreen open")
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert any("Active: USB Host" in text for text in texts), texts
        assert any("VBUS 5V Power: On" in text for text in texts), texts
        assert usb_chip(hmi) is None
        hmi.shot("usb-mode-host-320x170")

        # 2. Switch to USB Ethernet (SSH / SFTP) -> Cancel-default confirmation pane!
        hmi.select(r"USB Ethernet \(SSH / SFTP\)")
        hmi.wait_for(lambda state: state.side_pane_open, "USB switch confirmation pane open")
        hmi.wait_idle(from_now=True)
        pane_texts = hmi.texts()
        assert any(node.text == "Cancel" and node.selected for node in pane_texts), (
            f"Cancel must be selected by default: {[(node.text, node.selected) for node in pane_texts]}"
        )
        hmi.shot("usb-mode-confirm-ethernet-320x170")

        # Confirm switch -> GADGET_ETHERNET active, usb0 IP + SSH/SFTP hint shown, ETH chip in BottomBar!
        hmi.select(r"^Confirm Switch$")
        hmi.wait_for(lambda state: state.usb_mode.mode == "GADGET_ETHERNET" and usb_chip(hmi) is not None,
                     "GADGET_ETHERNET active with ETH chip")
        hmi.clear_notification()
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert any("USB Ethernet IP: 10.42.0.1" in text for text in texts), texts
        assert any("SSH / SFTP: hmi@10.42.0.1" in text for text in texts), texts
        assert any("VBUS 5V Power: Off" in text for text in texts), texts
        chip = usb_chip(hmi)
        assert chip is not None and chip.label == "ETH" and chip.tone == "ACCENT" and chip.icon == "USB"
        hmi.shot("usb-mode-ethernet-active-320x170")

        # 3. UsbModeDebugWindow switches back to Host live -> ETH chip disappears.
        hmi.open_debug_window(USB_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.shot("usb-mode-debug-window", window=USB_WINDOW)
        hmi.click(USB_WINDOW, "Host")
        hmi.wait_for(lambda state: state.usb_mode.mode == "HOST" and usb_chip(hmi) is None, "Host restored")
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
        texts = [node.text for node in hmi.texts()]
        assert "USB Mode" not in texts, texts
        assert usb_chip(hmi) is None
        hmi.shot("e39-settings-no-usb-mode-400x234")
    finally:
        hmi.reset_fake_usb_mode()
