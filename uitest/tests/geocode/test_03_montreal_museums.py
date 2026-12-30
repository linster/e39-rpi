"""Real-backend geocoding UI tests for Montreal museums (#84).

Exercises French street prefixes (Chemin de la, Rue de la, Avenue, Boulevard, Place),
accents (é, ô, É), apostrophes (d'Youville), triple hyphens (Côte-Sainte-Catherine),
French post-directionals (Ouest), abbreviated/unaccented ASCII input, and multi-match
selection against the live libpostal backend — with no fake data.
"""

import pytest

from ._geocode import geocode_and_set_point, near, wait_text


pytestmark = [pytest.mark.maps_backend, pytest.mark.real_geocode]


@pytest.mark.parametrize(
    "slug,query,expected_first,coords",
    [
        # French "Chemin de la" + accented ô + triple-hyphenated street + accented Montréal.
        (
            "holocauste-fr",
            "5151 Chemin de la Côte-Sainte-Catherine, Montréal, QC H3W 1M6, Canada",
            "5151 Chemin de la Côte-Sainte-Catherine, Montréal (address)",
            (45.48896, -73.63637),
        ),
        # Same museum written abbreviated and stripped of accents.
        (
            "holocauste-ascii",
            "5151 ch. de la Cote-Sainte-Catherine, Montreal QC H3W 1M6",
            "5151 Chemin de la Côte-Sainte-Catherine, Montréal (address)",
            (45.48896, -73.63637),
        ),
        # "Rue de la ..." + French post-directional "Ouest".
        (
            "science-centre",
            "2 Rue de la Commune Ouest, Montréal, QC H2X 4B2, Canada",
            "2 Rue de la Commune Ouest, Montréal (address)",
            (45.50464, -73.55132),
        ),
        # Musée des Beaux-Arts de Montréal ("Rue ... Ouest").
        (
            "mbam",
            "1380 Rue Sherbrooke Ouest, Montréal, QC H3G 1J5, Canada",
            "1380 Rue Sherbrooke Ouest, Montréal (address)",
            (45.49870, -73.57939),
        ),
        # Hyphenated multi-word French street name with mixed case ("Pierre-De Coubertin").
        (
            "planetarium",
            "4801 Avenue Pierre-De Coubertin, Montréal, QC H1V 3V4, Canada",
            "4801 Avenue Pierre-De Coubertin, Montréal (address)",
            (45.56054, -73.54994),
        ),
        # "Place" prefix + apostrophe ("Place d'Youville").
        (
            "place-dyouville",
            "335 Place d'Youville, Montréal, QC H2Y 2B7, Canada",
            "335 Place D'Youville, Montréal (address)",
            (45.50124, -73.55537),
        ),
        # Abbreviated "av" + missing leading uppercase accent (É -> E).
        (
            "imprimerie-ascii",
            "999 av Emile-Journault, Montreal QC H2M 2E2",
            "999 Avenue Émile-Journault, Montréal (address)",
            (45.55160, -73.63997),
        ),
        # Abbreviated French "boul." + "St-Laurent" -> "Boulevard Saint-Laurent".
        (
            "pompiers-abbrev",
            "5100 boul. St-Laurent, Montreal QC H2T 1R8",
            "5100 Boulevard Saint-Laurent, Montréal (address)",
            (45.52306, -73.59309),
        ),
    ],
    ids=[
        "holocauste_french_accents",
        "holocauste_ascii_abbrev",
        "centre_des_sciences",
        "mbam_sherbrooke_ouest",
        "planetarium_pierre_de_coubertin",
        "place_dyouville_apostrophe",
        "imprimerie_missing_leading_accent",
        "pompiers_boul_st_laurent",
    ],
)
def test_montreal_museum(hmi, slug, query, expected_first, coords):
    geocode_and_set_point(hmi, query, expected_first, coords, shot_prefix=slug)


def test_montreal_multi_match_go_back_and_pick_second(hmi):
    """Musée des Hospitalières returns two exact addresses (201 Avenue des Pins Ouest and
    201 Avenue des Pins): inspect the first, Go Back to the list, and pick the second as Start."""
    hmi.reset_guidance()
    if hmi.state().notification.visible:
        hmi.clear_notification()
    try:
        hmi.navigate_to_address("201 Avenue des Pins Ouest, Montréal, QC H2W 1R5, Canada")
        wait_text(hmi, r"^\d+ matches$")
        matches = [t.text for t in hmi.items()]
        assert matches[1:3] == [
            "201 Avenue des Pins Ouest, Montréal (address)",
            "201 Avenue des Pins, Montréal (address)",
        ], matches
        hmi.shot("hospitalieres-matches")

        hmi.select(r"^201 Avenue des Pins Ouest, Montréal \(address\)$")
        wait_text(hmi, r"^Use as Start$")
        hmi.select(r"^Go Back$")
        wait_text(hmi, r"^\d+ matches$")

        hmi.select(r"^201 Avenue des Pins, Montréal \(address\)$")
        wait_text(hmi, r"^Use as Start$")
        hmi.shot("hospitalieres-second")
        hmi.select(r"^Use as Start$")

        hmi.wait_for_screen("SetupRouteSubScreen")
        session = hmi.guidance().session
        assert near(session.start, 45.51326, -73.57698), session
        assert not session.HasField("end"), session
    finally:
        hmi.reset_guidance()
