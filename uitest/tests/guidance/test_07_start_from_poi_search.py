"""A start location from POI search: Guidance Setup -> "Set Start Location" -> "Select from POI
Search" -> Fuel -> a station -> "Show on map" -> "Select this POI". The chosen point goes back
through the map, the places list and POI search to Guidance Setup, which sets it as the start.

(The places list used to pass back the wrong thing, and then go back a second time: Guidance Setup
came back with no start.)

A station's own "Show on map" centres the map on it, so there's a station to select wherever the
map was left; "Show all on map" centres on where the browsing map was (an earlier test's pan).
"""

import re
import time

import pytest

from _guidance import meters


def wait_text(hmi, pattern, timeout_s=30):
    deadline = time.time() + timeout_s
    while True:
        texts = [t.text for t in hmi.texts()]
        if any(re.search(pattern, t) for t in texts):
            return hmi.wait_idle(from_now=True)
        if time.time() > deadline:
            raise AssertionError(f"no text matching {pattern!r}; texts: {texts[:30]}")
        time.sleep(0.2)


@pytest.mark.maps_backend
def test_start_from_poi_search(hmi):
    hmi.reset_guidance()
    # Guidance left running by an earlier test ends with "Ended Guidance", which covers the menu.
    if hmi.state().notification.visible:
        hmi.clear_notification()
    try:
        hmi.go("GuidanceSetupScreen")
        hmi.wait_for_screen("SetupRouteSubScreen")

        hmi.select(r"Set Start Location$")
        wait_text(hmi, r"^Select from POI Search$")
        hmi.shot("start-pane")
        hmi.select(r"^Select from POI Search$")
        hmi.wait_for_screen("PlacesNearbyScreen")

        hmi.select(r"^Fuel$")
        hmi.wait_for_screen("PlacesListScreen")
        wait_text(hmi, r"^Show all on map$")
        # Where the search looked: the list's query.
        m = re.search(r"center=\(([-0-9.]+),([-0-9.]+)\)", hmi.state().screen_parameters)
        centre = (float(m.group(1)), float(m.group(2)))
        hmi.shot("fuel")

        # The nearest station (the list's first, after Go Back and "Show all on map").
        station = [t.text for t in hmi.items()][2]
        hmi.select("^" + re.escape(station) + "$")
        wait_text(hmi, r"^Show on map$")
        hmi.select(r"^Show on map$")
        hmi.wait_for_screen("MapScreen")
        hmi.wait_idle(from_now=True)

        # The knob on the map: the station, with "Select this POI".
        hmi.press()
        wait_text(hmi, r"^Select this POI$")
        hmi.shot("station")
        hmi.select(r"^Select this POI$")

        # Back through the places list and POI search, without stopping there.
        hmi.wait_for_screen("SetupRouteSubScreen")
        state = hmi.state()
        assert state.back_stack[0] == "GuidanceSetupScreen", list(state.back_stack)
        hmi.expect_text(r"^✓ Set Start Location$")
        session = hmi.guidance().session
        assert session.state == "SETTING_UP", session
        assert session.HasField("start") and not session.HasField("end"), session
        start = (session.start.latitude, session.start.longitude)
        assert meters(start, centre) < 15_000, f"the start {start} isn't a station near {centre}"
        hmi.shot("start-set")
    finally:
        hmi.reset_guidance()
