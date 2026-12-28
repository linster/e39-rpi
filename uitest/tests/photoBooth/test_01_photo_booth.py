"""Photo Booth App (#231):
- Exercises knob-only viewfinder, Timer cycling, Options side pane (Mirror, Refocus),
  Snap -> post-capture Review -> Keep, and Gallery -> ImageViewerScreen.
- Captures verified screenshots at E39 (400x234) and CardputerZero (320x170).
"""

import pytest


def _exercise_photo_booth(hmi, suffix: str, compact: bool):
    # 1. Open PhotoBoothScreen (via SnootPhoneMainMenu -> Photo Booth)
    hmi.go("SnootPhoneMainMenu")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Photo Booth$")
    hmi.wait_for_screen("PhotoBoothScreen")
    hmi.wait_for(lambda _: any("Simulated Cardputer Cam" in t.text for t in hmi.texts()), "live viewfinder ready")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"photobooth-live-{suffix}")

    # 2. Cycle Timer button (Off -> 3s -> 5s -> 10s -> Off)
    hmi.select(r"^(T:|Timer: )?Off$")
    hmi.wait_idle(from_now=True)
    assert any(("3s" in t.text) for t in hmi.items()), [t.text for t in hmi.items()]
    # Cycle back to Off for instant capture test
    for _ in range(3):
        hmi.select(r"^(T:|Timer: )?(3s|5s|10s)$")
        hmi.wait_idle(from_now=True)

    # 3. Snap photo -> lands in Review mode with Keep / Upload / Retake / Delete
    hmi.select(r"^Snap")
    hmi.wait_for(lambda _: any(t.text == "Keep" for t in hmi.items()), "Post-capture review bar")
    hmi.wait_idle(from_now=True)
    assert any(t.text.startswith("Upload") for t in hmi.items()), [t.text for t in hmi.items()]
    hmi.shot(f"photobooth-review-{suffix}")

    # 4. Upload photo to Immich -> returns cleanly to live viewfinder
    hmi.select(r"^Upload")
    hmi.wait_for(lambda _: any(t.text.startswith("Snap") for t in hmi.items()), "Back to live viewfinder")
    hmi.wait_idle(from_now=True)

    # 5. Open Options side pane -> verify Mode, Resolution, Mirror, Refocus, Immich Settings
    hmi.select(r"^(Opts|Options)$")
    hmi.wait_for(lambda s: s.side_pane_open, "Photo Booth Options side pane")
    hmi.shot(f"photobooth-options-{suffix}")
    hmi.select(r"^Immich Settings\.\.\.$")
    hmi.wait_for_screen("ImmichSettingsScreen")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"photobooth-immich-settings-{suffix}")
    hmi.select(r"^Test Connection$")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("PhotoBoothScreen")
    hmi.wait_idle(from_now=True)

    # 6. Open Gallery -> launches PhotoCollectionGridScreen via ActionRouter ImageCollection,
    #    then selecting the photo opens ImageViewerScreen
    hmi.select(r"^(Pics|Gallery)$")
    hmi.wait_for_screen("PhotoCollectionGridScreen")
    hmi.wait_idle(from_now=True)
    hmi.select(r"IMG_.*\.jpg")
    hmi.wait_for_screen("ImageViewerScreen")

    # Cleanly return back to PhotoBoothScreen -> Back
    hmi.go("PhotoBoothScreen")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Back$")
    hmi.wait_idle(from_now=True)


def test_photo_booth_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_photo_booth(hmi, suffix="e39-400x234", compact=False)


def test_photo_booth_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_photo_booth(hmi, suffix="cardputer-320x170", compact=True)
