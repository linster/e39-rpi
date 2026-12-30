"""Real-backend geocoding UI tests for Toronto museums (#84).

Uses the maps backend's libpostal geocoder directly (no fake contacts, no fake geocoding).
"""

import pytest

from ._geocode import geocode_and_set_point


pytestmark = [pytest.mark.maps_backend, pytest.mark.real_geocode]


@pytest.mark.parametrize(
    "slug,query,expected_first,coords",
    [
        # Apostrophe + no street suffix ("Queen's Park", must not confuse with Queen St).
        (
            "rom",
            "100 Queen's Park, Toronto ON M5S 2C6, Canada",
            "100 Queen's Park, Toronto (address)",
            (43.66769, -79.39469),
        ),
        # Suite prefix before house number (#84 item 5).
        (
            "rom-suite",
            "Suite 200, 100 Queen's Park, Toronto ON M5S 2C6",
            "100 Queen's Park, Toronto (address)",
            (43.66769, -79.39469),
        ),
        # Abbreviated street type + post-directional ("St W").
        (
            "ago",
            "317 Dundas St W, Toronto ON M5T 1G4, Canada",
            "317 Dundas Street West, Toronto (address)",
            (43.65359, -79.39262),
        ),
        # Bloor St W with post-directional.
        (
            "bata-shoe",
            "327 Bloor St W, Toronto ON M5S 1W7, Canada",
            "327 Bloor Street West, Toronto (address)",
            (43.66726, -79.40015),
        ),
        # North York / Toronto amalgamated boundary.
        (
            "aga-khan",
            "77 Wynford Dr, Toronto ON M3C 1K1, Canada",
            "77 Wynford Drive, Toronto (address)",
            (43.72530, -79.33201),
        ),
    ],
    ids=["rom", "rom_suite_prefix", "ago", "bata_shoe", "aga_khan"],
)
def test_toronto_museum(hmi, slug, query, expected_first, coords):
    geocode_and_set_point(hmi, query, expected_first, coords, shot_prefix=slug)
