"""OOBE follow-up screens: Wi-Fi, Timezone, and Theme setup steps (#194):
- Exercises Welcome -> [Backends (CardputerZero)] -> Wi-Fi -> Timezone -> Theme -> PIM Setup.
- Verifies Theme wrapper screen reflects live theme changes after returning from ThemeSelectorScreen.
- Captures screenshots on E39 (400x234) and CardputerZero (320x170).
"""

import pytest


def _run_oobe_followup_flow(hmi, suffix: str, expect_backends: bool):
    try:
        hmi.go("OobeWelcomeScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Continue$")
        hmi.wait_idle(from_now=True)

        if expect_backends:
            assert hmi.state().screen == "OobeBackendsScreen"
            hmi.select(r"^Next$")
            hmi.wait_idle(from_now=True)

        # 1. Wi-Fi setup wrapper
        assert hmi.state().screen == "OobeWifiScreen"
        wifi_texts = [n.text for n in hmi.texts()]
        assert any(t.startswith("Wi-Fi:") or t.startswith("Network:") for t in wifi_texts), wifi_texts
        assert any("Configure Wi-Fi" in t for t in wifi_texts), wifi_texts
        hmi.shot(f"oobe-wifi-{suffix}")

        hmi.select(r"^Continue$")
        hmi.wait_idle(from_now=True)

        # 2. Timezone setup wrapper
        assert hmi.state().screen == "OobeTimezoneScreen"
        tz_texts = [n.text for n in hmi.texts()]
        assert any(t.startswith("Now:") for t in tz_texts), tz_texts
        assert any(t.startswith("Mode:") for t in tz_texts), tz_texts
        assert any("Change Timezone" in t for t in tz_texts), tz_texts
        hmi.shot(f"oobe-timezone-{suffix}")

        hmi.select(r"^Continue$")
        hmi.wait_idle(from_now=True)

        # 3. Theme setup wrapper -> drill into ThemeSelectorScreen -> pick Revolution Orange -> Go Back
        assert hmi.state().screen == "OobeThemeScreen"
        theme_texts = [n.text for n in hmi.texts()]
        assert any("Current theme:" in t for t in theme_texts), theme_texts

        hmi.select(r"^Choose Theme")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "ThemeSelectorScreen"
        hmi.select(r"^Revolution Orange$")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Go Back$")
        hmi.wait_idle(from_now=True)

        assert hmi.state().screen == "OobeThemeScreen"
        updated_theme_texts = [n.text for n in hmi.texts()]
        assert any("Current theme: Revolution Orange" in t for t in updated_theme_texts), updated_theme_texts
        hmi.shot(f"oobe-theme-{suffix}")

        # 4. Continue -> lands on One-Time PIM Setup
        hmi.select(r"^Continue$")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "OobePimSetupScreen"
    finally:
        # Restore default BMW Blue theme cleanly for any following tests
        hmi.go("ThemeSelectorScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^BMW Blue$")
        hmi.wait_idle(from_now=True)


def test_oobe_followup_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _run_oobe_followup_flow(hmi, suffix="e39-400x234", expect_backends=False)


def test_oobe_followup_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _run_oobe_followup_flow(hmi, suffix="cardputer-320x170", expect_backends=True)
