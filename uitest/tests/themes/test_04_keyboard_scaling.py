"""Responsive Keyboard scaling (#133): all 4 keyboard types (FULL, NUMERIC, TELEPHONE,
TIME_PICKER) fit inside the HMI viewport without clipping or magic maxHeight / aspectRatio hacks,
across E39 (400x234), Cardputer Zero (320x170), Volvo P2 (800x480), and HDMI 720p (1280x720).
"""

import io

import pytest
from PIL import Image

DISPLAY_WINDOW = "Display & Screen"


def screenshot_size(hmi):
    img = Image.open(io.BytesIO(hmi.screenshot_png()))
    return img.width, img.height


def wait_size(hmi, expected, timeout_s=10):
    hmi.wait_for(lambda _s: screenshot_size(hmi) == expected, f"HMI size {expected}", timeout_s=timeout_s)
    hmi.wait_idle(from_now=True)


def assert_keys_in_bounds(hmi, expected_labels, w, h, label):
    texts = hmi.texts()
    by_text = {t.text: t for t in texts}
    for key in expected_labels:
        assert key in by_text, f"{label}: missing key {key!r}; saw {sorted(by_text.keys())}"
        t = by_text[key]
        assert t.x >= 0 and t.y >= 0, f"{label}: key {key!r} clipped top/left: ({t.x}, {t.y})"
        assert t.x + t.width <= w + 2, f"{label}: key {key!r} clipped right: {t.x}+{t.width} > {w}"
        assert t.y + t.height <= h + 2, f"{label}: key {key!r} clipped bottom: {t.y}+{t.height} > {h}"


def open_keyboard(hmi, kind):
    hmi.go("DebugHmiKeyboard")
    hmi.wait_idle(from_now=True)
    hmi.select(rf"^Open Keyboard Type {kind}$")
    hmi.wait_for(lambda s: s.keyboard_open, f"{kind} keyboard to open")
    hmi.wait_idle(from_now=True)


def close_keyboard(hmi):
    hmi.select(r"^Cancel$")
    hmi.wait_for(lambda s: not s.keyboard_open, "keyboard to close")
    hmi.wait_idle(from_now=True)


def test_all_keyboard_types_and_display_profiles(hmi, target):
    if getattr(target, "config_dir", None) is None:
        pytest.skip("local target only (switches Display & Screen presets)")

    # 1. All 4 keyboard types at default E39 2x (800x468).
    cases = [
        ("FULL", ["1", "Backspace", "q", "p", "Return", "Shift", "Cancel"]),
        ("NUMERIC", ["7", "9", "Cancel", "1", "Backspace", "Return"]),
        ("TELEPHONE", ["1", "3", "Cancel", "*", "0", "#", "Return", "Letters"]),
        ("TIME_PICKER", ["1", ":00", "Cancel", "Clear", "0", ":45"]),
    ]
    w, h = screenshot_size(hmi)
    initial_size = (w, h)
    for kind, keys in cases:
        open_keyboard(hmi, kind)
        assert_keys_in_bounds(hmi, keys, w, h, f"initial-{kind}")
        hmi.shot(f"kbd-e39-{kind.lower()}")
        close_keyboard(hmi)

    # 2. FULL QWERTY keyboard across Cardputer Zero, Volvo P2, and HDMI 720p.
    profiles = [
        ('Cardputer Zero 1.9" (320×170)', (640, 340), "cardputer"),
        ('Volvo P2 4" LCD (800×480)', (800, 480), "volvo-p2"),
        ("HDMI 720p (1280×720)", (1280, 720), "hdmi-720p"),
    ]
    try:
        for button, expected_size, slug in profiles:
            hmi.open_debug_window(DISPLAY_WINDOW)
            hmi.click(DISPLAY_WINDOW, button)
            wait_size(hmi, expected_size)
            hmi.close_debug_window(DISPLAY_WINDOW)

            open_keyboard(hmi, "FULL")
            assert_keys_in_bounds(
                hmi,
                ["1", "Backspace", "q", "p", "Return", "Shift", "Cancel"],
                expected_size[0],
                expected_size[1],
                f"{slug}-FULL",
            )
            hmi.shot(f"kbd-{slug}-full")
            close_keyboard(hmi)
    finally:
        hmi.open_debug_window(DISPLAY_WINDOW)
        hmi.click(DISPLAY_WINDOW, "Revert to saved")
        wait_size(hmi, initial_size)
        hmi.close_debug_window(DISPLAY_WINDOW)


def test_rotary_osk_long_text_scrolling(hmi):
    """Long text on the rotary OSK renders as a single auto-scrolling text box (#81)."""
    if hmi.state().machine_type != "E39":
        pytest.skip("E39 rotary OSK test")

    # 48 chars along row 0: fast to enter with the knob and wide enough to overflow 285dp.
    long_text = "1234567890-1234567890-1234567890-1234567890-1234"
    open_keyboard(hmi, "FULL")
    hmi.type_text(long_text, submit=False)
    texts = [t.text for t in hmi.texts()]
    assert long_text in texts, f"Expected single CursorTextBoxViewer node with full text; saw {texts}"
    hmi.shot("kbd-e39-long-text-scrolled")

    # Move cursor left a few times, insert '0', then submit and verify the edited result.
    for _ in range(4):
        hmi.select(r"^←$")
    hmi.select(r"^0$")
    hmi.select(r"^Return$")
    hmi.wait_for(lambda s: not s.keyboard_open, "keyboard to close on Return")
    hmi.wait_idle(from_now=True)

    expected = long_text[:-4] + "0" + long_text[-4:]
    after = [t.text for t in hmi.texts()]
    assert any(f"Entered: {expected}" in t for t in after), after

