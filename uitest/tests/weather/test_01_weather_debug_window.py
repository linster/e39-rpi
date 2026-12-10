"""Weather Debug window & FakeWeatherRepository (#171, #174): verify WeatherAppViewDebugWindow
registration in DebugLaunchpad, live scenario preset updates via TestProbe, complete EC Icon
Gallery (00-48) rendering, and TestProbe SetFakeWeather / ResetFakeWeather RPCs.
"""

import pytest

WINDOW = "Weather Debug"


def _city(state, site_id):
    return next((c for c in state.weather.cities if c.site_id == site_id), None)


def test_weather_debug_window_presets_icon_gallery_and_probe(hmi):
    state = hmi.state()
    if not state.fake_weather:
        pytest.skip("requires weatherConfig.useFakeData=true")

    assert state.weather.report_count == 4
    ottawa = _city(state, "on-118")
    assert ottawa is not None
    assert ottawa.name == "Ottawa"
    assert ottawa.temperature_c == pytest.approx(24.0)
    assert ottawa.icon_code == 0

    hmi.open_debug_window(WINDOW)
    try:
        hmi.wait_idle(from_now=True)
        hmi.shot("weather-debug-simulator", window=WINDOW)

        # 1. Click Snowstorm preset button in Weather Debug window -> updates FakeWeatherRepository live.
        hmi.click(WINDOW, "Snowstorm -14°C (17)")
        updated = hmi.wait_for(
            lambda s: (_city(s, "on-118") is not None and _city(s, "on-118").icon_code == 17),
            "Ottawa snowstorm preset (icon 17)",
        )
        ottawa = _city(updated, "on-118")
        assert ottawa.temperature_c == pytest.approx(-14.0)
        assert ottawa.alert_count == 1
        hmi.wait_idle(from_now=True)
        hmi.shot("weather-debug-snowstorm", window=WINDOW)

        # 2. Switch to EC Icon Gallery (00-48) tab -> verify all 49 codes render cleanly.
        hmi.click(WINDOW, "EC Icon Gallery (00–48)")
        hmi.wait_idle(from_now=True)
        gallery_texts = [t.text for t in hmi.texts(WINDOW)]
        for code in range(49):
            prefix = f"{code:02d}, "
            assert any(txt.startswith(prefix) for txt in gallery_texts), (
                f"Missing EC icon code {code:02d} in gallery"
            )
        hmi.shot("weather-debug-icon-gallery", window=WINDOW)

        # 3. Switch back and reset via debug window button.
        hmi.click(WINDOW, "Simulator & Inspector")
        hmi.wait_idle(from_now=True)
        hmi.click(WINDOW, "Reset Sample Weather")
        reset_state = hmi.wait_for(
            lambda s: (_city(s, "on-118") is not None and _city(s, "on-118").icon_code == 0),
            "Ottawa reset to sunny (icon 0)",
        )
        assert _city(reset_state, "on-118").temperature_c == pytest.approx(24.0)
        assert _city(reset_state, "on-118").alert_count == 0
    finally:
        hmi.close_debug_window(WINDOW)

    # 4. Verify TestProbe SetFakeWeather / ResetFakeWeather RPCs directly.
    s = hmi.set_fake_weather(
        site_id="on-118",
        preset="THUNDERSTORM_HAIL",
        temperature_c=29.5,
        alert_headline="Severe Thunderstorm Warning (Probe)",
    )
    ottawa = _city(s, "on-118")
    assert ottawa.temperature_c == pytest.approx(29.5)
    assert ottawa.icon_code == 46
    assert ottawa.alert_count == 1

    s2 = hmi.reset_fake_weather()
    assert _city(s2, "on-118").temperature_c == pytest.approx(24.0)
    assert _city(s2, "on-118").alert_count == 0
