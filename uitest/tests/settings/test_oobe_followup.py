"""OOBE wizard flow: Wi-Fi (skipped on Surface RT), Timezone, Theme, Matrix & Dripfeed setup (#194, #275):
- Exercises Welcome -> [Backends (CardputerZero)] -> [Wi-Fi (skipped on Surface RT)] -> Timezone
  -> Theme -> Matrix Setup -> Dripfeed Setup -> PIM Setup.
- Verifies Theme wrapper screen reflects live theme changes after returning from ThemeSelectorScreen.
- Verifies Matrix & Dripfeed sub-screens (LoginScreen, MatrixAccountsScreen, VerificationSetupScreen,
  NewsreaderSettingsScreen, News Rooms modal) return cleanly to OOBE without dropping OobeSession.
- Captures screenshots on E39 (400x234), CardputerZero (320x170), and Surface RT (1366x768).
"""

import pytest


def _run_oobe_followup_flow(
    hmi,
    suffix: str,
    expect_backends: bool,
    expect_wifi: bool,
):
    try:
        # Start OOBE via Settings -> Setup Wizard (OOBE) so OobeSession(RE_RUN) is active
        # and we can assert it survives roundtrips into Matrix / Newsreader sub-screens.
        hmi.go("SettingsRootMenu")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Setup Wizard \(OOBE\)$")
        hmi.wait_idle(from_now=True)

        assert hmi.state().screen == "OobeWelcomeScreen"
        assert "RE_RUN" in hmi.state().screen_parameters, hmi.state().screen_parameters
        hmi.select(r"^Continue$")
        hmi.wait_idle(from_now=True)

        if expect_backends:
            assert hmi.state().screen == "OobeBackendsScreen"
            hmi.select(r"^Next$")
            hmi.wait_idle(from_now=True)

        # 1. Wi-Fi setup wrapper (skipped on Surface RT thin client)
        if expect_wifi:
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

        hmi.select(r"^Continue$")
        hmi.wait_idle(from_now=True)

        # 4. Matrix setup step -> verify sub-screen roundtrips keep OobeSession intact
        assert hmi.state().screen == "OobeMatrixSetupScreen"
        assert "RE_RUN" in hmi.state().screen_parameters, hmi.state().screen_parameters
        matrix_texts = [n.text for n in hmi.texts()]
        assert any(t.startswith("Matrix:") for t in matrix_texts), matrix_texts
        hmi.shot(f"oobe-matrix-{suffix}")

        # Roundtrip: Sign In / Add Matrix Account -> LoginScreen -> Go Back
        hmi.select(r"^(Sign In to Matrix|Add Matrix Account)")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "LoginScreen"
        hmi.select(r"^Go Back$")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "OobeMatrixSetupScreen"
        assert "RE_RUN" in hmi.state().screen_parameters, hmi.state().screen_parameters

        # Roundtrip: Manage Matrix Accounts -> MatrixAccountsScreen -> Go Back
        hmi.select(r"^Manage Matrix Accounts")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "MatrixAccountsScreen"
        hmi.select(r"^Go Back$")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "OobeMatrixSetupScreen"
        assert "RE_RUN" in hmi.state().screen_parameters, hmi.state().screen_parameters

        # Roundtrip: Verify Device -> VerificationSetupScreen -> Go Back
        hmi.select(r"^Verify Device")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "VerificationSetupScreen"
        hmi.select(r"^Go Back$")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "OobeMatrixSetupScreen"
        assert "RE_RUN" in hmi.state().screen_parameters, hmi.state().screen_parameters

        hmi.select(r"^Continue$")
        hmi.wait_idle(from_now=True)

        # 5. Dripfeed Newsreader setup step -> verify room modal & NewsreaderSettingsScreen roundtrip
        assert hmi.state().screen == "OobeDripfeedSetupScreen"
        assert "RE_RUN" in hmi.state().screen_parameters, hmi.state().screen_parameters
        dripfeed_texts = [n.text for n in hmi.texts()]
        assert any(t.startswith("Dripfeed:") for t in dripfeed_texts), dripfeed_texts
        assert any(t.startswith("Rooms:") for t in dripfeed_texts), dripfeed_texts
        hmi.shot(f"oobe-dripfeed-{suffix}")

        # Open News Rooms side pane and close it cleanly
        hmi.select(r"^News Rooms:")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Go Back$")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "OobeDripfeedSetupScreen"

        # Roundtrip: Newsreader Settings -> Go Back
        hmi.select(r"^Newsreader Settings")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "NewsreaderSettingsScreen"
        hmi.select(r"^Go Back$")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "OobeDripfeedSetupScreen"
        assert "RE_RUN" in hmi.state().screen_parameters, hmi.state().screen_parameters

        # 6. Continue -> lands on One-Time PIM Setup with OobeSession still preserved
        hmi.select(r"^Continue$")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "OobePimSetupScreen"
        assert "RE_RUN" in hmi.state().screen_parameters, hmi.state().screen_parameters
    finally:
        # Restore default BMW Blue theme cleanly for any following tests
        hmi.go("ThemeSelectorScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^BMW Blue$")
        hmi.wait_idle(from_now=True)


def test_oobe_followup_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _run_oobe_followup_flow(hmi, suffix="e39-400x234", expect_backends=False, expect_wifi=True)


def test_oobe_followup_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _run_oobe_followup_flow(hmi, suffix="cardputer-320x170", expect_backends=True, expect_wifi=True)


def test_oobe_followup_surface_rt(hmi):
    if hmi.state().machine_type != "SURFACE_RT":
        pytest.skip("run with --machine-type surface-rt --display surface-rt")
    _run_oobe_followup_flow(hmi, suffix="surface-rt-1366x768", expect_backends=False, expect_wifi=False)
