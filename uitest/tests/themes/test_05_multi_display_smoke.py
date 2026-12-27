"""Multi-display smoke test (#132): verifies TestProbe state/bounds/screenshots and key HMI
screens across all 4 target hardware display sizes (E39 400x234, Volvo P2 800x480,
Cardputer Zero 320x170, HDMI 720p 1280x720) at native 1.0x devZoom.
"""

import io

import pytest
from PIL import Image

DISPLAY_WINDOW = "Display & Screen"

PROFILES = [
    ("e39", "E39 BMBT (400×234)", "E39", (400, 234), 1.0),
    ("volvo-p2", 'Volvo P2 4" LCD (800×480)', "VOLVO_P2", (800, 480), 2.0),
    ("cardputer-zero", 'Cardputer Zero 1.9" (320×170)', "CARDPUTER_ZERO", (320, 170), 0.75),
    ("hdmi-720p", "HDMI 720p (1280×720)", "HDMI_720P", (1280, 720), 2.5),
    ("surface-rt", "Surface RT (1366×768)", "SURFACE_RT", (1366, 768), 2.5),
]


def screenshot_size(hmi):
    img = Image.open(io.BytesIO(hmi.screenshot_png()))
    return img.width, img.height


def wait_size(hmi, expected, timeout_s=10):
    hmi.wait_for(lambda _s: screenshot_size(hmi) == expected, f"HMI size {expected}", timeout_s=timeout_s)
    hmi.wait_idle(from_now=True)


def assert_texts_in_bounds(hmi, expected_labels, w, h, label):
    texts = hmi.texts()
    for pattern in expected_labels:
        matches = [t for t in texts if pattern in t.text]
        assert matches, f"{label}: missing {pattern!r}; saw {[t.text for t in texts]}"
        t = matches[0]
        assert t.x >= 0 and t.y >= 0, f"{label}: {t.text!r} clipped top/left ({t.x}, {t.y})"
        assert t.x + t.width <= w + 2, f"{label}: {t.text!r} clipped right ({t.x}+{t.width} > {w})"
        assert t.y + t.height <= h + 2, f"{label}: {t.text!r} clipped bottom ({t.y}+{t.height} > {h})"


def test_key_screens_across_all_display_profiles(hmi, target):
    if getattr(target, "config_dir", None) is None:
        pytest.skip("local target only (switches Display & Screen presets)")

    if hmi.state().screen == "OobeWelcomeScreen":
        hmi.select(r"Skip setup")
        hmi.wait_for_screen("BMWMainMenu")

    initial_size = screenshot_size(hmi)
    try:
        for slug, button, profile_name, (w, h), expected_density in PROFILES:
            hmi.open_debug_window(DISPLAY_WINDOW)
            hmi.click(DISPLAY_WINDOW, button)
            hmi.click(DISPLAY_WINDOW, "1.0×")
            wait_size(hmi, (w, h))
            hmi.close_debug_window(DISPLAY_WINDOW)

            # 1. Main Menu + TestProbe state consistency (window_width/height, profile, density).
            hmi.go_root()
            hmi.wait_idle(from_now=True)
            st = hmi.state()
            assert (st.window_width, st.window_height) == (w, h), (slug, st.window_width, st.window_height)
            assert st.display_profile == profile_name, (slug, st.display_profile)
            assert abs(st.effective_density - expected_density) < 0.01, (slug, st.effective_density)
            assert_texts_in_bounds(hmi, ["MAIN MENU", "GPS-Navigation", "Settings", "Back to BMW"], w, h, f"{slug}/menu")
            hmi.shot(f"{slug}-01-menu")

            # 2. Map screen fills the viewport.
            hmi.go("MapScreen")
            hmi.wait_idle(from_now=True)
            assert screenshot_size(hmi) == (w, h)
            hmi.shot(f"{slug}-02-map")

            # 3. Contacts list.
            hmi.go("ContactsScreen")
            hmi.wait_idle(from_now=True)
            assert_texts_in_bounds(hmi, ["CONTACTS", "Back"], w, h, f"{slug}/contacts")
            hmi.shot(f"{slug}-03-contacts")

            # 4. Calendar Month screen (proportional rows fit every viewport height).
            hmi.go("MonthScreen")
            hmi.wait_idle(from_now=True)
            assert_texts_in_bounds(hmi, ["Sun", "Sat", "Menu"], w, h, f"{slug}/month")
            hmi.shot(f"{slug}-04-month")

            # 5. Music Player screen.
            hmi.go("MusicPlayerScreen")
            hmi.wait_idle(from_now=True)
            assert_texts_in_bounds(hmi, ["MUSIC PLAYER", "Go Back", "Library"], w, h, f"{slug}/music")
            hmi.shot(f"{slug}-05-music")

            # 6. QWERTY Keyboard screen.
            hmi.go("DebugHmiKeyboard")
            hmi.wait_idle(from_now=True)
            hmi.select(r"^Open Keyboard Type FULL$")
            hmi.wait_for(lambda s: s.keyboard_open, f"{slug} keyboard open")
            hmi.wait_idle(from_now=True)
            assert_texts_in_bounds(hmi, ["1", "Backspace", "Return", "Cancel"], w, h, f"{slug}/keyboard")
            hmi.shot(f"{slug}-06-keyboard")
            hmi.select(r"^Cancel$")
            hmi.wait_for(lambda s: not s.keyboard_open, f"{slug} keyboard close")
    finally:
        hmi.open_debug_window(DISPLAY_WINDOW)
        hmi.click(DISPLAY_WINDOW, "Revert to saved")
        wait_size(hmi, initial_size)
        hmi.close_debug_window(DISPLAY_WINDOW)
