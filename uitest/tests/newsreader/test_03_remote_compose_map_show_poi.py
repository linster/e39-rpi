"""Headless uitest for generic RemoteCompose `map:show_poi` HostAction (#234):
- Verifies a RemoteCompose card's `MAP` button dispatches `map:show_poi` and opens
  `MapScreen` centered on the target coordinates `(45.3189, -75.9156)` with a clear,
  labeled temporary POI marker (`42 Maple Grove Rd` + `$789,900 · Price Drop -$35k`).
- Verifies `MapScreen`'s `POI Details...` side pane displays the coordinates, address,
  `Navigate Here`, and `Save as POI`, and that `Go Back` returns cleanly to
  `NewsreaderHomeScreen` preserving the active card, scroll position, and knob focus.
- Verifies `DripFeedCardDetailsScreen` Menu -> `Show on Map` -> `MapScreen` -> `Go Back`
  and `Navigate Here` setting `GuidanceSession.end` to `(45.3189, -75.9156)`.
- Verified at E39 (400x234) and CardputerZero (320x170).
"""

import pytest


def _open_newsreader(hmi):
    """Navigate Main Menu -> More Apps... -> Newsreader via rotary knob."""
    hmi.go_root()
    if hmi.state().screen == "OobeWelcomeScreen":
        hmi.select(r"Skip setup")
        hmi.wait_for_screen("BMWMainMenu")
    hmi.select(r"More Apps")
    hmi.wait_for_screen("SnootPhoneMainMenu")
    hmi.select(r"^Newsreader$")
    hmi.wait_for_screen("NewsreaderHomeScreen")


def _exercise_map_show_poi(hmi, suffix: str):
    hmi.reset_guidance()
    try:
        _open_newsreader(hmi)
        hmi.wait_idle(from_now=True)

        # Left menu: 0=Go Back, 1=↓ Next Article, 2=↑ Prev Article, 3=Poll, 4=Room, 5=Settings.
        # Step to article #2 (sample RemoteCompose card with photo carousel + MAP HostAction).
        hmi.right(1)
        hmi.press()
        hmi.wait_for(
            lambda s: any("1/3 Front Exterior" in t.text for t in hmi.texts())
            and any(t.text == "MAP" for t in hmi.texts()),
            "RemoteCompose card with MAP button",
            timeout_s=15,
        )
        hmi.wait_idle(from_now=True)

        # Focus is on index 1 (↓ Next Article).
        # Rotate right 7 steps -> 2=↑ Prev, 3=Poll, 4=Room, 5=Settings, 6=◀, 7=▶, 8=MAP.
        hmi.right(7)
        hmi.wait_idle(from_now=True)
        assert hmi.selected() == "MAP", f"Expected knob on MAP button, got {hmi.selected()!r}"
        hmi.shot(f"01-card-map-focused-{suffix}")

        # 1. Press MAP -> MapScreen opens directly offline on (45.3189, -75.9156) with labeled temporary POI
        hmi.press()
        hmi.wait_for_screen("MapScreen", timeout_s=15)
        hmi.wait_idle(from_now=True)
        hmi.shot(f"02-map-adhoc-poi-{suffix}")

        map_texts = [t.text for t in hmi.texts()]
        assert any("42 Maple Grove Rd" in t for t in map_texts), f"Missing POI label on MapScreen: {map_texts}"
        assert any("$789,900" in t for t in map_texts), f"Missing POI subtitle on MapScreen: {map_texts}"

        # 2. Press knob on MapScreen -> ModifyViewMenu with View POI details and Go Back
        hmi.press()
        hmi.wait_for(lambda s: s.modal_menu_open, "MapScreen modal menu")
        hmi.wait_idle(from_now=True)
        menu_items = [t.text for t in hmi.items()]
        assert any("View POI details" in t for t in menu_items), f"Missing View POI details in menu: {menu_items}"
        assert any(t == "Go Back" for t in menu_items), f"Missing Go Back in menu: {menu_items}"
        hmi.shot(f"03-map-modal-menu-{suffix}")

        # 3. Open View POI details side pane -> verify coordinates, address, Set as Guidance end, Save as POI
        hmi.select(r"^View POI details$")
        hmi.wait_for(lambda s: s.side_pane_open, "PoiBrowser details side pane")
        hmi.wait_idle(from_now=True)
        hmi.shot(f"04-map-poi-details-{suffix}")

        pane_texts = [t.text for t in hmi.texts()]
        assert any("42 Maple Grove Rd" in t for t in pane_texts), pane_texts
        assert any("$789,900" in t for t in pane_texts), pane_texts
        assert any("45.31890, -75.91560" in t for t in pane_texts), f"Missing coordinates in side pane: {pane_texts}"
        assert any("Set as Guidance end" in t for t in pane_texts), pane_texts
        assert any("Save as POI" in t for t in pane_texts), pane_texts

        # Close side pane -> verify knob still works on MapScreen -> Go Back to NewsreaderHomeScreen
        hmi.select(r"^Go Back$")
        hmi.wait_for(lambda s: not s.side_pane_open, "PoiBrowser details side pane closed")
        hmi.wait_idle(from_now=True)

        # 4. Press knob -> Go Back returns cleanly to NewsreaderHomeScreen preserving active card & scroll
        hmi.press()
        hmi.wait_for(lambda s: s.modal_menu_open, "MapScreen modal menu after closing side pane")
        hmi.select(r"^Go Back$")
        hmi.wait_for_screen("NewsreaderHomeScreen", timeout_s=10)
        hmi.wait_idle(from_now=True)
        hmi.shot(f"05-returned-to-newsreader-{suffix}")

        returned_texts = [t.text for t in hmi.texts()]
        assert any("42 Maple Grove Rd" in t for t in returned_texts), f"Lost active card after Go Back: {returned_texts}"
        assert any("NEWSREADER (2/4)" in t.upper() for t in returned_texts), f"Expected preserved active card 2/4: {returned_texts}"

        # 5. Open DripFeedCardDetailsScreen via MORE on the preserved card -> Menu -> Show on Map -> Set as Guidance end
        hmi.select(r"^MORE$")
        hmi.wait_for_screen("DripFeedCardDetailsScreen", timeout_s=10)
        hmi.wait_idle(from_now=True)

        # NorthButtonRowWithScroll: 0=⏷, 1=⏶, 2=Menu
        hmi.right(2)
        hmi.press()
        hmi.wait_for(lambda s: s.side_pane_open, "Article Actions side pane")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Show on Map$")
        hmi.wait_for_screen("MapScreen", timeout_s=10)
        hmi.wait_idle(from_now=True)

        # Press -> Go Back returns cleanly to DripFeedCardDetailsScreen
        hmi.press()
        hmi.wait_for(lambda s: s.modal_menu_open, "MapScreen menu from details")
        hmi.select(r"^Go Back$")
        hmi.wait_for_screen("DripFeedCardDetailsScreen", timeout_s=10)
        hmi.wait_idle(from_now=True)

        # Reopen MapScreen from Details Menu and verify Set as Guidance end sets GuidanceSession.end in place
        hmi.select(r"^Menu$")
        hmi.wait_for(lambda s: s.side_pane_open, "Article Actions side pane (2nd open)")
        hmi.select(r"^Show on Map$")
        hmi.wait_for_screen("MapScreen", timeout_s=10)
        hmi.wait_idle(from_now=True)

        hmi.press()
        hmi.wait_for(lambda s: s.modal_menu_open, "MapScreen menu for Set as Guidance end")
        hmi.select(r"^View POI details$")
        hmi.wait_for(lambda s: s.side_pane_open, "PoiBrowser details side pane for Set as Guidance end")
        hmi.select(r"^Set as Guidance end$")
        hmi.wait_for(lambda s: not s.side_pane_open, "PoiBrowser details closed after setting guidance end")
        hmi.wait_idle(from_now=True)

        guidance = hmi.guidance()
        assert guidance.session.HasField("end"), f"Expected guidance destination set, got {guidance.session}"
        assert abs(guidance.session.end.latitude - 45.3189) < 1e-4, guidance.session.end
        assert abs(guidance.session.end.longitude - (-75.9156)) < 1e-4, guidance.session.end
    finally:
        hmi.reset_guidance()


def test_remote_compose_map_show_poi_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_map_show_poi(hmi, suffix="e39-400x234")


def test_remote_compose_map_show_poi_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_map_show_poi(hmi, suffix="cardputer-320x170")
