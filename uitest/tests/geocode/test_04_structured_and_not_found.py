"""Real-backend geocoding UI tests for structured contact addresses, postal codes, and off-map
not-found rejections (#84, e39-rpi-maps#9) — no fake data."""

import pytest

from ._geocode import geocode_and_set_point


pytestmark = [pytest.mark.maps_backend, pytest.mark.real_geocode]


@pytest.mark.parametrize(
    "slug,query,structured,expected_first,coords",
    [
        # e39-rpi-maps#9 regression: structured street holding the house number ("110 Laurier Ave W")
        # used to collapse to a postcode-only match.
        (
            "structured-laurier",
            "110 Laurier Ave W, Ottawa ON K1P 1J1, Canada",
            {
                "street": "110 Laurier Ave W",
                "locality": "Ottawa",
                "region": "ON",
                "postal_code": "K1P 1J1",
                "country": "Canada",
            },
            "110 Laurier Avenue West, Ottawa (address)",
            (45.42113, -75.69133),
        ),
        # Structured French Montreal museum address.
        (
            "structured-holocauste",
            "5151 Chemin de la Côte-Sainte-Catherine, Montréal QC H3W 1M6, Canada",
            {
                "street": "5151 Chemin de la Côte-Sainte-Catherine",
                "locality": "Montréal",
                "region": "QC",
                "postal_code": "H3W 1M6",
                "country": "Canada",
            },
            "5151 Chemin de la Côte-Sainte-Catherine, Montréal (address)",
            (45.48896, -73.63637),
        ),
        # Multiline street field with suite on the second line (common in vCards).
        (
            "structured-rom-multiline",
            "100 Queen's Park, Suite 200, Toronto ON M5S 2C6, Canada",
            {
                "street": "100 Queen's Park\nSuite 200",
                "locality": "Toronto",
                "region": "ON",
                "postal_code": "M5S 2C6",
                "country": "Canada",
            },
            "100 Queen's Park, Toronto (address)",
            (43.66769, -79.39469),
        ),
    ],
    ids=["ottawa_laurier_structured", "montreal_holocauste_structured", "toronto_rom_multiline_suite"],
)
def test_structured_address(hmi, slug, query, structured, expected_first, coords):
    geocode_and_set_point(hmi, query, expected_first, coords, structured=structured, shot_prefix=slug)


def test_postal_code_only(hmi):
    """Postal-code-only query resolves to the postal code area (#84 item 5)."""
    geocode_and_set_point(
        hmi,
        "K1A 0M8",
        "K1A 0M8 (postal code area)",
        (45.42530, -75.71153),
        shot_prefix="postcode-only",
    )


@pytest.mark.parametrize(
    "query,snippet",
    [
        # Royal Tyrrell Museum (Drumheller, AB) — off-map province, cited in e39-rpi-maps#9.
        ("1500 N Dinosaur Trail, Drumheller AB T0J 0Y0, Canada", "1500 N Dinosaur Trail"),
        # Edmonton, AB — off-map city, cited in e39-rpi#84.
        ("9 Jasper Ave, Edmonton AB T5J 0A1, Canada", "9 Jasper Ave"),
    ],
    ids=["royal_tyrrell_drumheller", "edmonton_jasper_ave"],
)
def test_off_map_address_not_found(hmi, query, snippet):
    """Off-map addresses return no candidates and show the 'Address not found on the map' notice."""
    hmi.reset_guidance()
    if hmi.state().notification.visible:
        hmi.clear_notification()
    hmi.navigate_to_address(query)
    s = hmi.wait_for_notification(r"^Address not found on the map$")
    assert snippet in s.notification.content_text, s.notification
    assert hmi.guidance().session.state == "SETTING_UP"
    assert not hmi.guidance().session.HasField("start")
    assert not hmi.guidance().session.HasField("end")
