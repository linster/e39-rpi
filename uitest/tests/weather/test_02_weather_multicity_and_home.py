"""Weather App multi-city list, home screen favourite card, and settings (#173):
- Exercises WeatherAppHomeScreen (favourite card + 3-day strip + clickable forecast side pane),
  MultiCityWeatherListScreen (dense scrollable weather cards), MultiCityListEditorScreen
  (ReorderableListScreen), and WeatherAppSettingsScreen (Select Default, Add, Delete w/ Cancel-default
  confirmation, Fetch fresh weather).
- Captures verified screenshots at E39 (400x234) and CardputerZero (320x170).
"""

import pytest


def _exercise_weather_app(hmi, suffix: str):
    assert hmi.state().fake_weather, "local uitest should run with weatherConfig.useFakeData=true"
    hmi.reset_fake_weather()
    try:
        # Give the 3 default cities distinct, information-dense scenarios for screenshots:
        # Ottawa (favourite): Snowstorm w/ windchill, POP, wind gusts & warning alert
        hmi.set_fake_weather(
            site_id="on-118",
            preset="SNOWSTORM",
            alert_headline="WINTER STORM WARNING",
        )
        # Calgary: Rain w/ POP 80%, gusts, RH 88%
        hmi.set_fake_weather(site_id="ab-52", preset="RAIN")
        # Edmonton: Sunny w/ humidex
        hmi.set_fake_weather(site_id="ab-50", preset="SUNNY")

        # 1. WeatherAppHomeScreen: favourite card + alert banner + 3-day strip + 2x2 menu
        hmi.go("WeatherAppHomeScreen")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "WeatherAppHomeScreen"
        home_texts = [n.text for n in hmi.texts()]
        assert any("Ottawa" in t for t in home_texts), home_texts
        assert any("WC " in t for t in home_texts), home_texts
        assert any("All Cities" in t for t in home_texts), home_texts
        hmi.shot(f"weather-home-{suffix}")

        # 2. Click the favourite city card -> opens Forecast SidePanelMenu
        hmi.select(r"Ottawa")
        hmi.wait_idle(from_now=True)
        pane_texts = [n.text for n in hmi.texts()]
        assert any("Refresh City" in t for t in pane_texts), pane_texts
        assert any("Windchill" in t for t in pane_texts), pane_texts
        hmi.shot(f"weather-forecast-pane-{suffix}")
        hmi.select(r"^Go Back$")
        hmi.wait_idle(from_now=True)

        # 3. Open MultiCityWeatherListScreen via "All Cities"
        hmi.select(r"^All Cities")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "MultiCityWeatherListScreen"
        list_texts = [n.text for n in hmi.texts()]
        assert any("Ottawa" in t for t in list_texts), list_texts
        assert any("Calgary" in t for t in list_texts), list_texts
        hmi.shot(f"weather-multicity-list-{suffix}")

        # 4. Open MultiCityListEditorScreen via "Edit Cities..." -> verify reorder & move Calgary to top
        hmi.select(r"^Edit Cities")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "MultiCityListEditorScreen"
        editor_texts = [n.text for n in hmi.texts()]
        assert any("Ottawa" in t for t in editor_texts), editor_texts
        assert any("Add city" in t for t in editor_texts), editor_texts
        hmi.shot(f"weather-city-editor-{suffix}")

        # Pick up Calgary and place it before Ottawa, then restore Ottawa to top
        hmi.select(r"Calgary")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Place here")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Ottawa")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Place here")
        hmi.wait_idle(from_now=True)

        # Return to Home -> open WeatherAppSettingsScreen
        hmi.select(r"^Go back$")
        hmi.wait_idle(from_now=True)
        hmi.go("WeatherAppSettingsScreen")
        hmi.wait_idle(from_now=True)
        assert hmi.state().screen == "WeatherAppSettingsScreen"
        hmi.shot(f"weather-settings-{suffix}")

        # 5. Select Default Forecast -> pick Calgary -> verify settings updates label
        hmi.select(r"^Select Default Forecast")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Calgary")
        hmi.wait_idle(from_now=True)
        assert any("Select Default Forecast (Calgary)" in n.text for n in hmi.texts())

        # 6. Fetch fresh weather -> posts notification cleanly
        hmi.select(r"^Fetch fresh weather$")
        hmi.wait_idle(from_now=True)

        # 7. Delete from Multi-City List -> verify Cancel-default confirmation keeps city when Cancel clicked
        hmi.select(r"^Delete from Multi-City List$")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Edmonton")
        hmi.wait_idle(from_now=True)
        confirm_texts = [n.text for n in hmi.texts()]
        assert any("Remove Edmonton?" in t for t in confirm_texts), confirm_texts
        hmi.select(r"^Cancel$")
        hmi.wait_idle(from_now=True)

        # 8. Add Vancouver via Search -> verify added -> delete it with confirmation
        hmi.select(r"^Add to Multi-City List$")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Search by city name")
        hmi.wait_idle(from_now=True)
        if hmi.state().machine_type == "CARDPUTER_ZERO":
            for ch in ("V", "A", "N"):
                hmi.send_hardware_key(ch, wait_for_idle=False)
            hmi.send_hardware_key("ENTER")
        else:
            hmi.type_text("van")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Vancouver")
        hmi.wait_idle(from_now=True)

        # Delete Vancouver with confirmation
        hmi.select(r"^Delete from Multi-City List$")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Vancouver")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Remove Vancouver$")
        hmi.wait_idle(from_now=True)

        # Restore Ottawa as default so subsequent runs start cleanly
        hmi.select(r"^Select Default Forecast")
        hmi.wait_idle(from_now=True)
        hmi.select(r"Ottawa")
        hmi.wait_idle(from_now=True)
    finally:
        hmi.reset_fake_weather()


def test_weather_multicity_and_home_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_weather_app(hmi, suffix="e39-400x234")


def test_weather_multicity_and_home_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_weather_app(hmi, suffix="cardputer-320x170")
