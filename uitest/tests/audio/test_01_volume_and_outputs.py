"""CardputerZero Audio Outputs, Hardware Volume Hotkeys, OSD & MUTE Chip (#146):
- AudioOutputsScreen displays simulated Speaker / Headphones / Bluetooth sinks and
  allows switching default output.
- Global hardware volume keys (UP / DOWN / MUTE) adjust PipeWire volume, show the
  non-blocking transient VolumeOsdOverlay over BMWMainMenu, toggle the BottomBar
  'MUTE' status chip (#142), and auto-unmute on Vol+.
- AudioDebugWindow ('Audio & Volume') controls sinks and volume live.
- E39 (400x234) keeps AudioSettingsScreen / AudioOutputsScreen intact with no mute chip when unmuted.
"""

import pytest

AUDIO_WINDOW = "Audio & Volume"


def mute_chip(hmi):
    return next((chip for chip in hmi.state().bottom_bar_chips if chip.id == "audio_mute"), None)


def test_cardputer_audio_outputs_hotkeys_osd_and_mute_chip(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    assert hmi.state().fake_audio, "local uitest should run with audioConfig.useFakeData=true"
    hmi.reset_fake_audio()
    try:
        # 1. Navigate SettingsRootMenu -> Audio -> Outputs and volume on 320x170 LCD.
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Audio$")
        hmi.wait_for(lambda state: state.screen == "AudioSettingsScreen", "AudioSettingsScreen open")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Outputs and volume$")
        hmi.wait_for(lambda state: state.screen == "AudioOutputsScreen", "AudioOutputsScreen open")
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert any("Cardputer Speaker" in text for text in texts), texts
        assert any("Headphones" in text for text in texts), texts
        assert any("JBL Go Speaker" in text for text in texts), texts
        hmi.shot("audio-outputs-320x170")

        # 2. Switch default output to Bluetooth Speaker via side pane.
        hmi.select(r"JBL Go Speaker")
        hmi.wait_for(lambda state: state.side_pane_open, "BT sink side pane open")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Use as default output$")
        hmi.wait_for(lambda state: state.audio.default_output_kind == "BLUETOOTH", "BT speaker is default")
        hmi.wait_idle(from_now=True)
        assert hmi.state().audio.default_output_name == "JBL Go Speaker"

        # 3. Go to BMWMainMenu and trigger Vol+ -> +5% and transient Volume OSD overlay!
        hmi.go_root()
        hmi.wait_idle(from_now=True)
        assert mute_chip(hmi) is None
        hmi.trigger_volume_key("UP")
        hmi.wait_for(lambda state: state.audio.volume_percent == 65 and state.audio.osd_visible, "Vol+ OSD visible")
        hmi.wait_idle(from_now=True)
        osd_texts = [node.text for node in hmi.texts()]
        assert any("Bluetooth: JBL Go Speaker" in text for text in osd_texts), osd_texts
        assert any("65%" in text for text in osd_texts), osd_texts
        hmi.shot("volume-osd-main-menu-320x170")

        # 4. Trigger MUTE -> MUTE chip appears in BottomBar + OSD shows Muted!
        hmi.trigger_volume_key("MUTE")
        hmi.wait_for(lambda state: state.audio.muted and mute_chip(hmi) is not None, "MUTE chip visible")
        hmi.wait_idle(from_now=True)
        chip = mute_chip(hmi)
        assert chip is not None and chip.label == "MUTE" and chip.tone == "WARNING" and chip.icon == "MUTE"
        hmi.shot("bottombar-mute-chip-320x170")

        # 5. Trigger Vol+ while muted -> auto-unmutes and hides MUTE chip!
        hmi.trigger_volume_key("UP")
        hmi.wait_for(lambda state: not state.audio.muted and state.audio.volume_percent == 70, "auto-unmuted on Vol+")
        assert mute_chip(hmi) is None

        # 6. AudioDebugWindow interactive controls.
        hmi.open_debug_window(AUDIO_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.click(AUDIO_WINDOW, "Toggle HDMI TV")
        hmi.wait_for(lambda state: state.audio.default_output_kind == "HDMI", "HDMI TV sink plugged in")
        hmi.shot("audio-debug-window", window=AUDIO_WINDOW)
        hmi.close_debug_window(AUDIO_WINDOW)
    finally:
        hmi.close_overlays()
        hmi.reset_fake_audio()


def test_e39_audio_settings_and_unmuted_bottom_bar(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.reset_fake_audio()
    hmi.go_root()
    hmi.wait_idle(from_now=True)
    # Unmuted by default -> no MUTE chip clutter on E39.
    assert mute_chip(hmi) is None

    hmi.go("SettingsRootMenu")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Audio$")
    hmi.wait_for(lambda state: state.screen == "AudioSettingsScreen", "E39 AudioSettingsScreen")
    hmi.select(r"^Outputs and volume$")
    hmi.wait_for(lambda state: state.screen == "AudioOutputsScreen", "E39 AudioOutputsScreen")
    hmi.wait_idle(from_now=True)
    hmi.shot("e39-audio-outputs-400x234")
