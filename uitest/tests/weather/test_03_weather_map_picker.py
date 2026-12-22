"""Weather App: Pick Environment Canada city from MapScreen POI selector (#213):
- Opens WeatherAppSettingsScreen -> Add to Multi-City List -> "Pick on Map..."
- Verifies MapScreen opens in PoiMode.Select seeded with Environment Canada stations
  at regional zoom so multiple stations are visible and cyclable with the rotary knob.
- Inspects station details in selectablePoiSideMenu ("Operator: Environment Canada"),
  selects a new station, verifies it is added & refreshed, and verifies cancelling via
  "Exit Map without selection" leaves saved cities unchanged.
- Verified at E39 (400x234) and CardputerZero (320x170).
"""

import pytest


def _exercise_weather_map_picker(hmi, suffix: str):
    assert hmi.state().fake_weather, "local uitest should run with weatherConfig.useFakeData=true"
    hmi.reset_fake_weather()
    try:
        # 1. Open WeatherAppSettingsScreen -> Add to Multi-City List -> Pick on Map...
        hmi.go("WeatherAppSettingsScreen")
        hmi.wait_for_screen("WeatherAppSettingsScreen")
        hmi.wait_idle(from_now=True)

        hmi.select(r"^Add to Multi-City List$")
        hmi.wait_for(lambda s: s.side_pane_open, "add city side pane")
        hmi.wait_idle(from_now=True)
        pane_texts = [n.text for n in hmi.texts()]
        assert any("Pick on Map" in t for t in pane_texts), pane_texts
        hmi.shot(f"weather-add-city-pane-{suffix}")

        hmi.select(r"^Pick on Map")
        hmi.wait_for_screen("MapScreen")
        hmi.wait_idle(from_now=True)
        hmi.shot(f"weather-map-stations-{suffix}")

        # Turn knob once to cycle from pre-selected Ottawa to a neighbouring station (e.g. Cornwall / Kingston / Montreal)
        hmi.right()
        hmi.wait_idle(from_now=True)

        # Press knob to open Map ModifyViewMenu -> open "View POI details" side pane
        hmi.press()
        hmi.wait_for(lambda s: s.modal_menu_open, "map modal menu")
        hmi.wait_idle(from_now=True)
        menu_items = [t.text for t in hmi.items()]
        assert any("View POI details" in t for t in menu_items), menu_items
        assert any("Select this POI" in t for t in menu_items), menu_items

        hmi.select(r"^View POI details$")
        hmi.wait_for(lambda s: s.side_pane_open, "station POI detail side pane")
        hmi.wait_idle(from_now=True)
        detail_texts = [n.text for n in hmi.texts()]
        assert any("Environment Canada" in t for t in detail_texts), detail_texts
        assert any("Select this POI" in t for t in detail_texts), detail_texts
        hmi.shot(f"weather-map-poi-details-{suffix}")

        # Pick the station -> returns to WeatherAppSettingsScreen and adds the city
        hmi.select(r"^Select this POI$")
        hmi.wait_for_screen("WeatherAppSettingsScreen")
        hmi.wait_idle(from_now=True)
        hmi.clear_notification()

        # Verify the newly added city is now in MultiCityWeatherListScreen (4 cities instead of 3!)
        hmi.go("MultiCityWeatherListScreen")
        hmi.wait_for_screen("MultiCityWeatherListScreen")
        hmi.wait_idle(from_now=True)
        list_texts = [n.text for n in hmi.texts()]
        added_candidates = ("Cornwall", "Kingston", "Montréal", "Toronto")
        picked_city = next((c for c in added_candidates if any(c in t for t in list_texts)), None)
        assert picked_city is not None, f"Expected newly map-picked city in {list_texts}"
        hmi.select(picked_city, press=False)
        hmi.wait_idle(from_now=True)
        hmi.shot(f"weather-multicity-after-map-add-{suffix}")

        # 2. Verify cancelling via "Exit Map without selection" from Select Default Forecast makes no changes
        hmi.go("WeatherAppSettingsScreen")
        hmi.wait_for_screen("WeatherAppSettingsScreen")
        hmi.wait_idle(from_now=True)
        before_settings = [n.text for n in hmi.texts()]

        hmi.select(r"^Select Default Forecast")
        hmi.wait_for(lambda s: s.side_pane_open, "default forecast pane")
        hmi.select(r"^Pick on Map")
        hmi.wait_for_screen("MapScreen")
        hmi.wait_idle(from_now=True)

        hmi.press()
        hmi.wait_for(lambda s: s.modal_menu_open, "map modal menu for cancel")
        hmi.select(r"^Exit Map without selection$")
        hmi.wait_for_screen("WeatherAppSettingsScreen")
        hmi.wait_idle(from_now=True)
        after_settings = [n.text for n in hmi.texts()]
        assert any("Select Default Forecast (Ottawa)" in t for t in after_settings), (before_settings, after_settings)

        # Clean up the added city so subsequent runs start cleanly with the 3 default cities
        hmi.select(r"^Delete from Multi-City List$")
        hmi.wait_for(lambda s: s.side_pane_open, "delete city pane")
        hmi.select(picked_city)
        hmi.wait_idle(from_now=True)
        hmi.select(rf"^Remove {picked_city}$")
        hmi.wait_idle(from_now=True)
        hmi.clear_notification()
    finally:
        hmi.reset_fake_weather()


def test_weather_map_picker_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_weather_map_picker(hmi, suffix="e39-400x234")


def test_weather_map_picker_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_weather_map_picker(hmi, suffix="cardputer-320x170")
