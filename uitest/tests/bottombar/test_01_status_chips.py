"""Pluggable BottomBar status chips (#142):
- Right-aligned placement outside centerContent and immediately to the left of date.
- Ordering by (priority, id), COMPACT overflow keeping CRITICAL chips, coexistence
  with active MapPoiSelection and SlideShow centerContent, and HideBottomPanelWhileInComposition.
- Themeable statusChip* colours across BMW Blue, Goose Green, Revolution Orange,
  plus a custom .conf theme override verified by pixel colour.
- Multi-display scaling across Cardputer Zero (320x170), E39 (400x234), and HDMI 1080p.
- BottomBarDebugWindow live chip injection and clearing.
"""

import io
import os
import re

import pytest
from PIL import Image

DISPLAY_WINDOW = "Display & Screen"
BOTTOM_BAR_WINDOW = "Bottom Bar & Chips"

TIME_RE = re.compile(r"^\d{2}:\d{2}\s+(AM|PM)$")
DATE_RE = re.compile(r"^\d{1,2}/\d{1,2}/\d{4}$")


def screenshot_size(hmi):
    img = Image.open(io.BytesIO(hmi.screenshot_png()))
    return img.width, img.height


def set_display(hmi, button_label, zoom_label, expected_size, timeout_s=10):
    hmi.open_debug_window(DISPLAY_WINDOW)
    hmi.click(DISPLAY_WINDOW, button_label)
    if zoom_label:
        hmi.click(DISPLAY_WINDOW, zoom_label)
    hmi.wait_for(lambda _s: screenshot_size(hmi) == expected_size,
                 f"HMI size {expected_size}", timeout_s=timeout_s)
    hmi.close_debug_window(DISPLAY_WINDOW)
    hmi.wait_idle(from_now=True)


def revert_display(hmi, initial_size):
    hmi.open_debug_window(DISPLAY_WINDOW)
    hmi.click(DISPLAY_WINDOW, "Revert to saved")
    hmi.wait_for(lambda _s: screenshot_size(hmi) == initial_size,
                 f"HMI revert {initial_size}", timeout_s=10)
    hmi.close_debug_window(DISPLAY_WINDOW)
    hmi.wait_idle(from_now=True)


def find_text(texts, predicate, label):
    matches = [t for t in texts if predicate(t)]
    assert matches, f"missing {label}; saw {[(t.text, t.x, t.y, t.width, t.height) for t in texts]}"
    return matches[0]


def assert_in_bounds(t, w, h, label):
    assert t.x >= 0 and t.y >= 0, f"{label}: {t.text!r} clipped top/left ({t.x}, {t.y})"
    assert t.x + t.width <= w + 2, f"{label}: {t.text!r} clipped right ({t.x}+{t.width} > {w})"
    assert t.y + t.height <= h + 2, f"{label}: {t.text!r} clipped bottom ({t.y}+{t.height} > {h})"


def has_color_near(png_bytes, rect, hex_rgb, tol=6, min_pixels=8):
    want = tuple(int(hex_rgb[i:i + 2], 16) for i in (1, 3, 5))
    img = Image.open(io.BytesIO(png_bytes)).convert("RGB")
    x0 = max(0, rect[0] - 4)
    y0 = max(0, rect[1] - 4)
    x1 = min(img.width, rect[0] + rect[2] + 4)
    y1 = min(img.height, rect[1] + rect[3] + 4)
    crop = img.crop((x0, y0, x1, y1))
    count = sum(1 for p in crop.getdata() if all(abs(a - b) <= tol for a, b in zip(p, want)))
    return count >= min_pixels, count


def choose_theme(hmi, friendly_name):
    hmi.go("ThemeSelectorScreen")
    hmi.wait_idle(from_now=True)
    hmi.select(rf"^{re.escape(friendly_name)}$")
    hmi.wait_for(lambda s: s.theme_name == friendly_name, f"theme {friendly_name}")
    hmi.go_root()
    hmi.wait_idle(from_now=True)


def test_cardputer_zero_chips_layout_overflow_and_center_coexistence(hmi, target):
    if getattr(target, "config_dir", None) is None:
        pytest.skip("local target only (switches Display & Screen presets)")

    initial_size = screenshot_size(hmi)
    try:
        set_display(hmi, 'Cardputer Zero 1.9" (320×170)', "1.0×", (320, 170))
        hmi.go_root()
        hmi.wait_idle(from_now=True)

        # 1. Baseline: 0 chips.
        st = hmi.state()
        assert st.bottom_bar_showing
        assert len(st.bottom_bar_chips) == 0
        hmi.shot("cardputer-01-no-chips")

        # 2. Two chips: FN (priority 10, ACCENT) + 82% (priority 90, NORMAL).
        hmi.set_debug_status_chip("battery", "82%", tone="NORMAL", priority=90, icon="BATTERY", description="Battery 82%")
        hmi.set_debug_status_chip("kbd_mod", "FN", tone="ACCENT", priority=10, icon="KEYBOARD", description="FN active")
        hmi.wait_idle(from_now=True)

        st = hmi.state()
        assert [c.id for c in st.bottom_bar_chips] == ["kbd_mod", "battery"]

        texts = hmi.texts()
        time_t = find_text(texts, lambda t: TIME_RE.match(t.text), "bottom bar time")
        date_t = find_text(texts, lambda t: DATE_RE.match(t.text), "bottom bar date")
        fn_t = find_text(texts, lambda t: t.text == "FN", "FN chip")
        bat_t = find_text(texts, lambda t: t.text == "82%", "82% battery chip")

        for label, node in (("time", time_t), ("fn", fn_t), ("bat", bat_t), ("date", date_t)):
            assert_in_bounds(node, 320, 170, f"cardputer-2-chips/{label}")
        # Right-aligned immediately to the left of date: time < FN < 82% < date.
        assert time_t.x + time_t.width < fn_t.x, (time_t, fn_t)
        assert fn_t.x + fn_t.width <= bat_t.x, (fn_t, bat_t)
        assert bat_t.x + bat_t.width <= date_t.x, (bat_t, date_t)
        hmi.shot("cardputer-02-two-chips")

        # 3. Overflow: 5 chips including CRITICAL (4%) -> COMPACT keeps 3 highest-severity in priority order.
        hmi.set_debug_status_chip("hdmi", "HDMI", tone="ACCENT", priority=20, icon="HDMI")
        hmi.set_debug_status_chip("usb", "USB", tone="NORMAL", priority=25, icon="USB")
        hmi.set_debug_status_chip("mute", "MUTE", tone="WARNING", priority=35, icon="MUTE")
        hmi.set_debug_status_chip("battery", "4%", tone="CRITICAL", priority=90, icon="BATTERY")
        hmi.wait_idle(from_now=True)

        st = hmi.state()
        assert [c.id for c in st.bottom_bar_chips] == ["kbd_mod", "mute", "battery"]
        assert st.bottom_bar_chips[-1].tone == "CRITICAL"
        texts = hmi.texts()
        for tok in ("FN", "MUTE", "4%"):
            assert_in_bounds(find_text(texts, lambda t, _tok=tok: t.text == _tok, tok), 320, 170, f"overflow/{tok}")
        hmi.shot("cardputer-03-overflow-critical")

        # 4. Coexistence with MapPoiSelection centerContent (2 chips: FN + 82%).
        hmi.clear_debug_status_chips()
        hmi.set_debug_status_chip("kbd_mod", "FN", tone="ACCENT", priority=10, icon="KEYBOARD")
        hmi.set_debug_status_chip("battery", "82%", tone="NORMAL", priority=90, icon="BATTERY")
        hmi.set_debug_bottom_bar_center("MAP_POI", "Parliament Hill Lookout")
        hmi.wait_idle(from_now=True)

        texts = hmi.texts()
        time_t = find_text(texts, lambda t: TIME_RE.match(t.text), "time")
        poi_t = find_text(texts, lambda t: "Parliament Hill" in t.text, "MapPoiSelection centerContent")
        fn_t = find_text(texts, lambda t: t.text == "FN", "FN chip")
        bat_t = find_text(texts, lambda t: t.text == "82%", "82% chip")
        date_t = find_text(texts, lambda t: DATE_RE.match(t.text), "date")
        for label, node in (("poi", poi_t), ("fn", fn_t), ("bat", bat_t), ("date", date_t)):
            assert_in_bounds(node, 320, 170, f"map-poi/{label}")
        # Chips sit outside centerContent and immediately left of date.
        assert time_t.x < poi_t.x
        assert poi_t.x + poi_t.width <= fn_t.x + 2, (poi_t, fn_t)
        assert fn_t.x + fn_t.width <= bat_t.x + 1, (fn_t, bat_t)
        assert bat_t.x + bat_t.width <= date_t.x + 1, (bat_t, date_t)
        hmi.shot("cardputer-04-map-poi-coexist")

        # 5. Coexistence with SlideShow centerContent + CRITICAL chip.
        hmi.set_debug_status_chip("battery", "4%", tone="CRITICAL", priority=90, icon="BATTERY")
        hmi.set_debug_bottom_bar_center("SLIDESHOW", "IMG_20261209_E39.jpg")
        hmi.wait_idle(from_now=True)
        texts = hmi.texts()
        assert_in_bounds(find_text(texts, lambda t: t.text == "4%", "4% critical chip"), 320, 170, "slideshow/4%")
        hmi.shot("cardputer-05-slideshow-coexist")

        # 6. HideBottomPanelWhileInComposition hides bar (DisplayColorTestScreen fullscreen mode),
        #    and returning to root restores both bar and chips.
        hmi.set_debug_bottom_bar_center("DATE_TIME")
        hmi.go("DisplayColorTestScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Solid")
        hmi.wait_for(lambda s: not s.bottom_bar_showing, "bottom bar hidden in DisplayColorTestScreen fullscreen")
        hmi.go_root()
        hmi.wait_for(lambda s: s.bottom_bar_showing, "bottom bar restored on root")
        assert [c.id for c in hmi.state().bottom_bar_chips] == ["kbd_mod", "battery"]
    finally:
        hmi.clear_debug_status_chips()
        hmi.set_debug_bottom_bar_center("DATE_TIME")
        revert_display(hmi, initial_size)


def test_multi_theme_and_custom_chip_color_override(hmi, target):
    config_dir = getattr(target, "config_dir", None)
    if config_dir is None:
        pytest.skip("local target only (writes custom theme .conf)")

    initial_size = screenshot_size(hmi)
    original_theme = hmi.state().theme_name
    themes_dir = os.path.join(config_dir, "themes")
    os.makedirs(themes_dir, exist_ok=True)
    custom_path = os.path.join(themes_dir, "UitestCustomChips.conf")

    try:
        # Use E39 400x234 @ 1.0x (STANDARD allows 4 chips so all 4 tones show simultaneously).
        set_display(hmi, "E39 BMBT (400×234)", "1.0×", (400, 234))
        hmi.set_debug_status_chip("kbd_mod", "FN", tone="ACCENT", priority=10, icon="KEYBOARD")
        hmi.set_debug_status_chip("usb", "USB", tone="NORMAL", priority=20, icon="USB")
        hmi.set_debug_status_chip("mute", "MUTE", tone="WARNING", priority=30, icon="MUTE")
        hmi.set_debug_status_chip("battery", "4%", tone="CRITICAL", priority=90, icon="BATTERY")
        hmi.wait_idle(from_now=True)

        for slug, friendly in (
            ("bmw-blue", "BMW Blue"),
            ("goose-green", "Goose Green"),
            ("revolution-orange", "Revolution Orange"),
        ):
            choose_theme(hmi, friendly)
            hmi.shot(f"theme-{slug}-all-4-tones")

        # Write a custom .conf overriding statusChipNormalBg to distinct bright magenta (#C814A0)
        # and statusChipCriticalBg to deep indigo (#2814C8).
        with open(custom_path, "w") as f:
            f.write(
                'name = "UitestCustomChips"\n'
                'friendlyName = "Uitest Custom Chips"\n'
                'colors {\n'
                '  menuBackground = "#30486BFF"\n'
                '  statusChipNormalBg = "#C814A0FF"\n'
                '  statusChipNormalFg = "#FFFFFFFF"\n'
                '  statusChipCriticalBg = "#2814C8FF"\n'
                '  statusChipCriticalFg = "#FFFFFFFF"\n'
                '}\n'
            )

        # Wait for ThemeRepository watcher to pick up the new theme.
        def listed():
            hmi.go("ThemeSelectorScreen")
            hmi.wait_idle()
            return [t.text for t in hmi.items()]

        for _ in range(25):
            if "Uitest Custom Chips" in listed():
                break
            hmi.go_root()
        choose_theme(hmi, "Uitest Custom Chips")
        png = hmi.screenshot_png()
        hmi.shot("theme-custom-override")

        texts = hmi.texts()
        usb_t = find_text(texts, lambda t: t.text == "USB", "USB NORMAL chip")
        bat_t = find_text(texts, lambda t: t.text == "4%", "4% CRITICAL chip")
        ok_norm, cnt_norm = has_color_near(png, (usb_t.x, usb_t.y, usb_t.width, usb_t.height), "#C814A0")
        ok_crit, cnt_crit = has_color_near(png, (bat_t.x, bat_t.y, bat_t.width, bat_t.height), "#2814C8")
        assert ok_norm, f"Expected custom statusChipNormalBg #C814A0 in USB chip bounds, found {cnt_norm} px"
        assert ok_crit, f"Expected custom statusChipCriticalBg #2814C8 in 4% chip bounds, found {cnt_crit} px"
    finally:
        if os.path.exists(custom_path):
            os.remove(custom_path)
        hmi.clear_debug_status_chips()
        choose_theme(hmi, original_theme)
        revert_display(hmi, initial_size)


def test_e39_regression_and_hdmi_1080p_and_debug_window(hmi, target):
    if getattr(target, "config_dir", None) is None:
        pytest.skip("local target only")

    initial_size = screenshot_size(hmi)
    try:
        # 1. E39 400x234 with 0 chips (zero regression).
        set_display(hmi, "E39 BMBT (400×234)", "1.0×", (400, 234))
        hmi.go_root()
        hmi.wait_idle(from_now=True)
        assert len(hmi.state().bottom_bar_chips) == 0
        hmi.shot("e39-01-no-chips")

        # 2. HDMI 1080p (1920x1080; preset's defaultDevZoom=0.75 -> 1440x810, WIDE layout class) with 5 chips.
        set_display(hmi, "HDMI 1080p (1920×1080)", None, (1440, 810))
        hmi.set_debug_status_chip("kbd_mod", "FN", tone="ACCENT", priority=10, icon="KEYBOARD")
        hmi.set_debug_status_chip("hdmi", "HDMI", tone="ACCENT", priority=20, icon="HDMI")
        hmi.set_debug_status_chip("usb", "USB", tone="NORMAL", priority=25, icon="USB")
        hmi.set_debug_status_chip("mute", "MUTE", tone="WARNING", priority=35, icon="MUTE")
        hmi.set_debug_status_chip("battery", "4%", tone="CRITICAL", priority=90, icon="BATTERY")
        hmi.wait_idle(from_now=True)
        st = hmi.state()
        assert len(st.bottom_bar_chips) == 5
        hmi.shot("hdmi-1080p-5-chips")

        # 3. BottomBarDebugWindow live injection & clearing.
        hmi.clear_debug_status_chips()
        hmi.open_debug_window(BOTTOM_BAR_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.click(BOTTOM_BAR_WINDOW, "FN")
        hmi.click(BOTTOM_BAR_WINDOW, "Bat 4% Crit")
        hmi.wait_for(lambda s: [c.id for c in s.bottom_bar_chips] == ["kbd_mod", "battery"],
                     "debug window injected FN and Bat 4% Crit")
        hmi.shot("bottombar-debug-window", window=BOTTOM_BAR_WINDOW)
        hmi.click(BOTTOM_BAR_WINDOW, "Clear All Chips")
        hmi.wait_for(lambda s: len(s.bottom_bar_chips) == 0, "debug window cleared chips")
        hmi.close_debug_window(BOTTOM_BAR_WINDOW)
    finally:
        hmi.clear_debug_status_chips()
        hmi.set_debug_bottom_bar_center("DATE_TIME")
        revert_display(hmi, initial_size)
