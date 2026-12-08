"""Display & Screen debug window (#130): preview target machine sizes and dev zoom live on the
HMI window, revert unsaved previews, persist to config.conf with "Save to config", and verify
that selecting a theme no longer overwrites HmiWindowSize.

Local target only: reads the scratch config.conf in target.config_dir.
"""

import io
import os
import re

import pytest
from PIL import Image

WINDOW = "Display & Screen"


def hmi_size(hmi):
    img = Image.open(io.BytesIO(hmi.screenshot_png()))
    return img.width, img.height


def wait_hmi_size(hmi, expected, timeout_s=10):
    hmi.wait_for(lambda _s: hmi_size(hmi) == expected, f"HMI window size {expected}", timeout_s=timeout_s)
    hmi.wait_idle(from_now=True)


def test_display_debug_window_preview_save_and_theme_independence(hmi, target):
    config_dir = getattr(target, "config_dir", None)
    if config_dir is None:
        pytest.skip("needs the local target (reads scratch config.conf)")
    if getattr(target, "display", "e39") != "e39":
        pytest.skip("expects default --display e39 starting state")
    config_path = os.path.join(config_dir, "config.conf")
    initial_size = hmi_size(hmi)
    assert initial_size == (800, 468), initial_size

    hmi.open_debug_window(WINDOW)
    try:
        # 1. Preview Cardputer Zero (320x170 @ 2.0x default devZoom -> 640x340) without saving.
        hmi.click(WINDOW, 'Cardputer Zero 1.9" (320×170)')
        wait_hmi_size(hmi, (640, 340))
        hmi.shot("display-window-cardputer", window=WINDOW)
        hmi.shot("hmi-cardputer-2x")

        with open(config_path) as f:
            before_save = f.read()
        assert "CARDPUTER_ZERO" not in before_save, "preview should not write config.conf before Save"

        # 2. Save to config -> persists DisplayProfile and DevZoom to config.conf.
        hmi.click(WINDOW, "Save to config")
        hmi.wait_idle(from_now=True)
        with open(config_path) as f:
            after_save = f.read()
        assert "CARDPUTER_ZERO" in after_save, after_save
        assert re.search(r"DevZoom\s*=\s*2(\.0)?\b", after_save), after_save

        # 3. Preview Volvo P2 (800x480 @ 1.0x), then Revert to saved (back to 640x340).
        hmi.click(WINDOW, 'Volvo P2 4" LCD (800×480)')
        wait_hmi_size(hmi, (800, 480))
        hmi.shot("hmi-volvo-p2")

        hmi.click(WINDOW, "Revert to saved")
        wait_hmi_size(hmi, (640, 340))

        # 4. Switching theme in ThemeSelectorScreen does not overwrite HmiWindowSize.
        hmi.close_debug_window(WINDOW)
        hmi.go("ThemeSelectorScreen")
        hmi.select(r"^Goose Green$")
        hmi.wait_idle(from_now=True)
        with open(config_path) as f:
            after_theme = f.read()
        assert "CARDPUTER_ZERO" in after_theme, after_theme
        assert not re.search(r"first\s*=\s*400\b", after_theme), \
            f"Selecting a theme should not overwrite HmiWindowSize: {after_theme}"
    finally:
        # Restore original theme and 800x468 window size for subsequent tests.
        hmi.go("ThemeSelectorScreen")
        hmi.select(r"^BMW Blue$")
        hmi.wait_idle(from_now=True)
        hmi.open_debug_window(WINDOW)
        hmi.click(WINDOW, "E39 BMBT (400×234)")
        wait_hmi_size(hmi, (800, 468))
        hmi.click(WINDOW, "Save to config")
        hmi.wait_idle(from_now=True)
        hmi.close_debug_window(WINDOW)
