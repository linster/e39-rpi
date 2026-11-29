"""Navigate to a contact's address (#59): Anna Kowalski's address (the Canadian Museum of Nature's)
is the first match, exactly; it becomes the route's end, and Guidance Setup opens with the end set.

Runs with the maps backend's geocoder (QEMU, a Pi, or the local target's --maps-backend) or the
sample one, which plays back the backend's answers."""

import pytest

from ._navigate import navigate, near, open_contact, wait_text

ADDRESS = "240 McLeod St, Ottawa ON K2P 2R1, Canada"
MUSEUM = (45.41279, -75.68874)  # "240 McLeod Street, Ottawa" on the pinned map


@pytest.mark.fake_contacts
def test_navigate_to_address(hmi):
    hmi.reset_guidance()
    try:
        open_contact(hmi, r"^Personal", r"Anna Kowalski")
        navigate(hmi, r"^HOME ADDRESS")

        wait_text(hmi, r"^\d+ match(es)?$")
        hmi.expect_text(rf"^{ADDRESS}$")
        matches = [t.text for t in hmi.items()]
        assert matches[1:3] == ["240 McLeod Street, Ottawa (address)", "McLeod Street, Ottawa (street only)"], matches
        hmi.shot("matches")
        hmi.select(r"^240 McLeod Street, Ottawa \(address\)$")

        wait_text(hmi, r"^Use as End$")
        hmi.shot("the-match")
        hmi.select(r"^Use as End$")

        hmi.wait_for_screen("SetupRouteSubScreen")
        hmi.expect_text(r"^✓ Set End Location$")
        hmi.expect_text(r"^Set Start Location$")
        session = hmi.guidance().session
        assert session.state == "SETTING_UP", session
        assert near(session.end, *MUSEUM), session
        assert not session.HasField("start"), session
        hmi.shot("guidance-setup")
    finally:
        hmi.reset_guidance()
