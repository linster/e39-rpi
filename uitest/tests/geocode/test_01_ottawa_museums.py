"""Real-backend geocoding UI tests for Ottawa museums (#84).

Uses the maps backend's libpostal geocoder directly (no fake contacts, no fake geocoding).
"""

import pytest

from ._geocode import geocode_and_set_point


pytestmark = [pytest.mark.maps_backend, pytest.mark.real_geocode]


@pytest.mark.parametrize(
    "slug,query,expected_first,coords",
    [
        # #84 / e39-rpi-maps#9 regression: War Museum used to be mislabeled as Gatineau.
        (
            "war-museum",
            "1 Vimy Pl, Ottawa ON K1A 0M8, Canada",
            "1 Vimy Place, Ottawa (address)",
            (45.41708, -75.71712),
        ),
        # Bilingual English/French street name in OSM: "promenade de l'Aviation Parkway".
        (
            "aviation-museum",
            "11 Aviation Pkwy, Ottawa ON K1K 4Y5, Canada",
            "11 promenade de l'Aviation Parkway, Ottawa (address)",
            (45.45904, -75.64383),
        ),
        # Hyphenated French street name in Ottawa.
        (
            "science-tech-museum",
            "1867 St-Laurent Blvd, Ottawa ON K1G 5A3, Canada",
            "1867 St-Laurent Boulevard, Ottawa (address)",
            (45.40280, -75.62491),
        ),
    ],
    ids=["war_museum", "aviation_museum_bilingual", "science_tech_museum"],
)
def test_ottawa_museum(hmi, slug, query, expected_first, coords):
    geocode_and_set_point(hmi, query, expected_first, coords, shot_prefix=slug)
