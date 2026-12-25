"""Standalone Immich Client App (#232):
- Launches ImmichClientHomeScreen from SnootPhoneMainMenu -> Immich.
- Verifies live server status strip, Refresh Server Status, and Settings -> ImmichSettingsScreen.
- Captures verified screenshots at E39 (400x234) and CardputerZero (320x170).
"""

import pytest


def _exercise_immich_app(hmi, suffix: str):
    # 1. Open ImmichClientHomeScreen via SnootPhoneMainMenu -> Immich
    hmi.go("SnootPhoneMainMenu")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Immich$")
    hmi.wait_for_screen("ImmichClientHomeScreen")
    hmi.wait_for(lambda _: any("Connected" in t.text for t in hmi.texts()), "Immich connected status")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-home-{suffix}")

    # 2. Refresh server status
    hmi.select(r"^Refresh Server Status$")
    hmi.wait_for(lambda _: any("Connected" in t.text for t in hmi.texts()), "Immich status refreshed")
    hmi.wait_idle(from_now=True)

    # 3. Open Settings -> ImmichSettingsScreen -> Test Connection -> Go Back
    hmi.select(r"^Settings$")
    hmi.wait_for_screen("ImmichSettingsScreen")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-settings-{suffix}")
    hmi.select(r"^Test Connection$")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("ImmichClientHomeScreen")
    hmi.wait_idle(from_now=True)

    # 4. Return to SnootPhoneMainMenu
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("SnootPhoneMainMenu")
    hmi.wait_idle(from_now=True)


def test_immich_app_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_immich_app(hmi, suffix="e39-400x234")


def test_immich_app_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_immich_app(hmi, suffix="cardputer-320x170")
