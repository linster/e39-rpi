"""MapViewer viewport sizing (#134): MapViewer fills the full HMI viewport (no hardcoded 800x468
outer Box), so on HDMI 720p (1280x720) and Volvo P2 (800x480) the map and its centred GPS dot
span the whole window.
"""

import io

import pytest
from PIL import Image

DISPLAY_WINDOW = "Display & Screen"
START = (45.3470, -75.9190)


def screenshot_size(hmi):
    img = Image.open(io.BytesIO(hmi.screenshot_png()))
    return img.width, img.height


def wait_size(hmi, expected, timeout_s=10):
    hmi.wait_for(lambda _s: screenshot_size(hmi) == expected, f"HMI size {expected}", timeout_s=timeout_s)
    hmi.wait_idle(from_now=True)


def gps_dot_center(hmi):
    img = Image.open(io.BytesIO(hmi.screenshot_png())).convert("RGB")
    px = img.load()
    xs, ys = [], []
    for y in range(img.height):
        for x in range(img.width):
            r, g, b = px[x, y]
            if r < 60 and g > 220 and b > 220:
                xs.append(x)
                ys.append(y)
    assert len(xs) >= 20, "expected cyan GPS dot on MapScreen"
    return sum(xs) / len(xs), sum(ys) / len(ys), img.width, img.height


def test_map_fills_larger_viewports(hmi, target):
    if getattr(target, "config_dir", None) is None:
        pytest.skip("local target only (resizes HMI window via Display & Screen)")

    initial_size = screenshot_size(hmi)
    hmi.open_debug_window(DISPLAY_WINDOW)
    try:
        # Resize live to HDMI 720p (1280x720) — previously MapViewer was clipped to top-left 800x468.
        hmi.click(DISPLAY_WINDOW, "HDMI 720p (1280×720)")
        wait_size(hmi, (1280, 720))
        hmi.close_debug_window(DISPLAY_WINDOW)

        hmi.set_position(*START)
        hmi.go("MapFollowGpsSettingsScreen")
        if "✓ Follow GPS by default" not in [t.text for t in hmi.texts()]:
            hmi.select(r"Follow GPS by default$")
            hmi.wait_idle()
        hmi.go("MapScreen")
        hmi.wait_idle(from_now=True)

        cx, cy, w, h = gps_dot_center(hmi)
        assert (w, h) == (1280, 720), (w, h)
        # Dot must be centred in the 1280x720 map (~640, ~340), NOT at the old 800x468 centre (400, 213).
        assert abs(cx - w / 2) <= 20, f"GPS dot x={cx:.1f} should be near {w / 2:.1f} (MapViewer not clipped to 800)"
        assert abs(cy - (h - 40) / 2) <= 30, f"GPS dot y={cy:.1f} should be near {(h - 40) / 2:.1f} (MapViewer not clipped to 468)"
        # Right edge of the 1280x720 window must be painted (not clipped off Xvfb into a black band).
        img = Image.open(io.BytesIO(hmi.screenshot_png())).convert("RGB")
        right_col = [img.getpixel((w - 2, y)) for y in range(0, h, 8)]
        assert any(c != (0, 0, 0) for c in right_col), "Right edge of 1280x720 map is black (clipped)"
        hmi.shot("map-hdmi-720p")
    finally:
        hmi.open_debug_window(DISPLAY_WINDOW)
        hmi.click(DISPLAY_WINDOW, "Revert to saved")
        wait_size(hmi, initial_size)
        hmi.close_debug_window(DISPLAY_WINDOW)
