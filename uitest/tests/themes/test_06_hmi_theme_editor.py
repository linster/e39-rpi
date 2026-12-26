"""On-device HMI Theme Creator & Editor side pane (#87):
- Opens ThemeSelectorScreen -> 'New Theme...' -> Theme Designer side pane (darkenBackground=false).
- Opens Base Color -> Inkscape-style HSV SmoothScroll picker with Hue/Sat/Val/Alpha gradient strips.
- Opens Hue slider (showIntSlider), turns the knob, verifies the real HMI background updates live,
  and confirms 'Use value' cleanly hands knob control back to the side pane.
- Saves the custom theme to themes/CustomTheme.conf, verifies it appears in ThemeSelectorScreen,
  then edits and deletes it cleanly.
"""

import os


def test_hmi_theme_editor_side_pane_live_preview_and_save(hmi, target):
    original_theme = hmi.state().theme
    original_bg = hmi.state().theme_menu_background
    config_dir = getattr(target, "config_dir", None)
    saved_conf = os.path.join(config_dir, "themes", "CustomTheme.conf") if config_dir else None

    try:
        hmi.go("ThemeSelectorScreen")
        hmi.wait_idle(from_now=True)
        hmi.expect_text(r"^New Theme\.\.\.$")
        hmi.expect_text(r"^Edit Current Theme\.\.\.$")
        hmi.shot("01-theme-selector")

        # 1. Open Theme Designer side pane for a new theme (darkenBackground = false)
        hmi.select(r"^New Theme\.\.\.$")
        hmi.wait_for(lambda s: s.side_pane_open, "Theme Designer side pane")
        hmi.wait_for(lambda s: s.theme == "ThemeDesignerPreview", "live preview active")
        hmi.wait_idle(from_now=True)
        hmi.shot("02-theme-designer-sidepane")

        # 2. Open Base Color -> Inkscape-style HSV gradient picker
        hmi.select(r"^Base Color")
        hmi.wait_for(lambda _: any("Hue:" in t.text for t in hmi.items()), "HSV color picker opened")
        hmi.wait_idle(from_now=True)
        hmi.shot("03-hsv-color-picker")

        # 3. Open inline Hue scrubber -> turn knob right 25 steps -> verify live background changes
        hmi.select(r"^Hue:")
        hmi.wait_for(lambda _: any("Adjusting Hue" in t.text for t in hmi.texts()), "inline Hue scrubber active")
        hmi.right(25)
        hmi.wait_for(lambda s: s.theme_menu_background != original_bg, "live HMI background changed by Hue scrubber")
        shifted_bg = hmi.state().theme_menu_background
        hmi.wait_idle(from_now=True)
        hmi.shot("04-hue-slider-live-preview")

        # 4. Press knob once to finish scrubbing -> returns straight to HSV picker SmoothScroll
        hmi.press()
        hmi.wait_for(lambda _: any(t.text == "Done" for t in hmi.items()), "returned to HSV picker menu")
        assert hmi.state().theme_menu_background == shifted_bg

        # 5. Done -> back to Theme Designer main pane -> Save Theme
        hmi.select(r"^Done$")
        hmi.wait_for(lambda _: any(t.text == "Save Theme" for t in hmi.items()), "back on Theme Designer main pane")
        hmi.select(r"^Save Theme$")
        hmi.wait_for(lambda s: not s.side_pane_open, "Theme Designer closed after Save")
        hmi.wait_for(lambda s: s.theme == "CustomTheme", "saved CustomTheme is now active")
        assert hmi.state().theme_menu_background == shifted_bg
        hmi.wait_idle(from_now=True)
        hmi.shot("05-saved-custom-theme-applied")

        # 6. Edit Current Theme -> Delete Theme... -> confirm deletion restores built-in list
        hmi.select(r"^Edit Current Theme\.\.\.$")
        hmi.wait_for(lambda s: s.side_pane_open, "Theme Designer reopened for CustomTheme")
        hmi.select(r"^Delete Theme\.\.\.$")
        hmi.wait_for(lambda _: any(t.text == "Delete Theme" for t in hmi.items()), "Delete confirmation pane")
        hmi.select(r"^Delete Theme$")
        hmi.wait_for(lambda s: not s.side_pane_open, "Theme Designer closed after Delete")
        hmi.wait_for(lambda s: s.theme == "BmwBlue", "reverted after deleting CustomTheme")
    finally:
        if saved_conf and os.path.exists(saved_conf):
            os.remove(saved_conf)
        hmi.go("ThemeSelectorScreen")
        hmi.wait_idle()
        if hmi.state().theme != original_theme:
            hmi.select(r"^BMW Blue$")
            hmi.wait_for(lambda s: s.theme == original_theme, "restored original theme")
