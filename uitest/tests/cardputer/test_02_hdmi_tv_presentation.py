"""CardputerZero HDMI TV Presentation Mode (#150):
- HDMI TV hotplug simulation via TestProbe & DisplayDebugWindow -> live switch
  between CARDPUTER_ZERO (320x170) and HDMI_1080P (1920x1080), plus real Dagger-bound
  HdmiStatusChipProvider showing 'HDMI' in BottomBar.
- ExternalDisplaySettingsScreen visibility gated by MachineType.hasExternalHdmiOutput
  (visible on CARDPUTER_ZERO, hidden on E39).
- ImageViewerScreen renders photos cleanly at both 1080p and 320x170 with Coil decode
  bounded to the active viewport (max 1920x1080).
"""

import io
import os
import tempfile

import pytest
from PIL import Image, ImageDraw

DISPLAY_WINDOW = "Display & Screen"


def make_test_photo(folder):
    p = os.path.join(folder, "01_alps.png")
    img = Image.new("RGB", (1280, 720), (30, 80, 160))
    draw = ImageDraw.Draw(img)
    draw.rectangle([80, 80, 1200, 640], outline=(240, 200, 90), width=16)
    draw.ellipse([440, 160, 840, 560], fill=(240, 200, 90))
    draw.text((120, 120), "PHOTO 1 - ALPS", fill=(240, 200, 90))
    img.save(p)
    return p


def screenshot_size(hmi):
    img = Image.open(io.BytesIO(hmi.screenshot_png()))
    return img.width, img.height


def test_cardputer_hdmi_tv_mode_and_photo_presentation(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    initial_size = screenshot_size(hmi)
    photo_dir = tempfile.mkdtemp(prefix="e39-tv-photos-")
    try:
        photo = make_test_photo(photo_dir)

        # 1. Built-in LCD (320x170): HDMI chip hidden, ExternalDisplaySettingsScreen shows LCD.
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^HDMI / Display Output$")
        hmi.wait_for(lambda s: s.screen == "ExternalDisplaySettingsScreen", "ExternalDisplaySettingsScreen")
        hmi.wait_idle(from_now=True)
        texts = [t.text for t in hmi.texts()]
        assert any("Active: Built-in LCD (320×170)" in t for t in texts), texts
        assert any("HDMI Cable: Not connected" in t for t in texts), texts
        assert not any(c.id == "hdmi" for c in hmi.state().bottom_bar_chips)
        hmi.shot("cardputer-lcd-display-settings")

        # 2. Simulate plugging in a 1080p TV via DisplayDebugWindow -> HDMI chip appears & 1080p WIDE layout!
        hmi.open_debug_window(DISPLAY_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.click(DISPLAY_WINDOW, "Plug 1080p TV")
        hmi.wait_for(lambda _s: screenshot_size(hmi) == (1440, 810), "HMI resized to 1080p preview (1440x810)")
        hmi.shot("display-debug-window-hdmi-sim", window=DISPLAY_WINDOW)
        hmi.close_debug_window(DISPLAY_WINDOW)
        hmi.wait_idle(from_now=True)

        st = hmi.state()
        assert st.external_display.active_output == "HDMI"
        assert st.external_display.hdmi_connected
        assert any(c.id == "hdmi" and c.label == "HDMI" for c in st.bottom_bar_chips)

        # Main menu on 1080p TV with live HDMI chip.
        hmi.go_root()
        hmi.wait_idle(from_now=True)
        assert any(t.text == "HDMI" for t in hmi.texts())
        hmi.shot("hdmi-1080p-main-menu-with-chip")

        # Settings screen reflects connected 1080p TV.
        hmi.go("ExternalDisplaySettingsScreen")
        hmi.wait_idle(from_now=True)
        texts = [t.text for t in hmi.texts()]
        assert any("Active: HDMI TV (1920×1080)" in t for t in texts), texts
        assert any("HDMI Cable: Connected" in t for t in texts), texts
        hmi.shot("hdmi-1080p-display-settings")

        # 3. Verify photo viewing at 1080p: full-bleed chrome-free start, knob reveals
        #    overlay, Info shows dimensions/size bar, Hide hides chrome, Menu exits.
        hmi.open_image_viewer(photo)
        hmi.wait_for(lambda s: s.screen == "ImageViewerScreen", "ImageViewerScreen open")
        hmi.wait_idle(from_now=True)
        assert not hmi.state().bottom_bar_showing
        assert not any(t.text == "Close" for t in hmi.texts()), hmi.texts()
        hmi.shot("hdmi-1080p-photo-1")

        # Knob press reveals the overlay toolbar on WIDE displays.
        hmi.press()
        hmi.wait_idle(from_now=True)
        toolbar_texts = [t.text for t in hmi.texts()]
        assert "Close" in toolbar_texts and "Info" in toolbar_texts and "Hide" in toolbar_texts, toolbar_texts

        # Toggle photo info bar and verify dimensions caption.
        hmi.select(r"^Info$")
        hmi.wait_idle(from_now=True)
        info_texts = [t.text for t in hmi.texts()]
        assert any("01_alps.png" in t and "1280×720" in t for t in info_texts), info_texts
        hmi.shot("hdmi-1080p-photo-1-overlay-info")

        # Hide overlay, then exit cleanly via Menu button while chrome is hidden (#159).
        hmi.select(r"^Hide$")
        hmi.wait_idle(from_now=True)
        assert not any(t.text == "Close" for t in hmi.texts()), hmi.texts()

        hmi.menu()
        hmi.wait_for(lambda s: s.screen != "ImageViewerScreen", "ImageViewer closed by Menu")

        # 4. Unplug TV back to 320x170 LCD and verify single photo starts with toolbar on COMPACT.
        hmi.set_fake_external_display(hdmi_connected=False, active_output="LCD",
                                      width_px=320, height_px=170, sync_display_preview=True)
        hmi.wait_for(lambda _s: screenshot_size(hmi) == (320, 170), "back to 320x170 LCD")
        assert not any(c.id == "hdmi" for c in hmi.state().bottom_bar_chips)
        hmi.open_image_viewer(photo)
        hmi.wait_for(lambda s: s.screen == "ImageViewerScreen", "ImageViewer on 320x170")
        hmi.wait_idle(from_now=True)
        assert any(t.text == "Close" for t in hmi.texts()), hmi.texts()
        hmi.shot("cardputer-320x170-photo-1")
    finally:
        hmi.reset_fake_external_display()
        hmi.open_debug_window(DISPLAY_WINDOW)
        hmi.click(DISPLAY_WINDOW, "Revert to saved")
        hmi.wait_for(lambda _s: screenshot_size(hmi) == initial_size, "revert display")
        hmi.close_debug_window(DISPLAY_WINDOW)
        for f in os.listdir(photo_dir):
            os.remove(os.path.join(photo_dir, f))
        os.rmdir(photo_dir)


def test_e39_hides_external_display_settings_and_hdmi_chip(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.set_fake_external_display(hdmi_connected=True, active_output="HDMI", width_px=1920, height_px=1080)
    hmi.wait_idle(from_now=True)
    # HdmiStatusChipProvider.supportedOn(E39) == false -> chip stays hidden on E39.
    assert len(hmi.state().bottom_bar_chips) == 0

    hmi.go("SettingsRootMenu")
    hmi.wait_idle(from_now=True)
    texts = [t.text for t in hmi.texts()]
    assert not any("HDMI / Display Output" in t for t in texts), texts
