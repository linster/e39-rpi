"""Navigate to an address with several matches (#59, #84): the National Gallery of Canada's
"380 Sussex Dr, Ottawa ON K1N 9N4, Canada" returns "380 Sussex Drive, Ottawa (address)" first, then
"Sussex Drive, Ottawa (street only)" and "promenade Sussex, Ottawa (street only)" (the old bogus
Gatineau match was dropped by e39-rpi-maps#9). Open the street match, Go Back to the list, then
pick the exact address as the route's start.

Runs with the maps backend's geocoder (QEMU, a Pi, or the local target's --geocode backend) or the
sample one, which plays back the backend's answers."""

import pytest

from ._navigate import navigate, near, open_contact, wait_text

GALLERY = (45.43008, -75.69766)  # "380 Sussex Drive, Ottawa" on the pinned libpostal map


@pytest.mark.fake_contacts
def test_navigate_pick_a_match(hmi):
    hmi.reset_guidance()
    try:
        # The car in Kanata (the backend's answer is the same without a position).
        hmi.set_position(45.3088, -75.8987)
        open_contact(hmi, r"^Contacts \(Google\)", r"National Gallery of Canada")
        navigate(hmi, r"^WORK ADDRESS")

        wait_text(hmi, r"^\d+ matches$")
        matches = [t.text for t in hmi.items()]
        assert matches[1:3] == ["380 Sussex Drive, Ottawa (address)", "Sussex Drive, Ottawa (street only)"], matches
        hmi.shot("matches")

        hmi.select(r"^Sussex Drive, Ottawa \(street only\)$")
        wait_text(hmi, r"^Use as Start$")
        hmi.shot("street-match")
        # Go Back: the list again.
        hmi.select(r"^Go Back$")
        wait_text(hmi, r"^\d+ matches$")
        hmi.select(r"^380 Sussex Drive, Ottawa \(address\)$")
        wait_text(hmi, r"^Use as Start$")
        hmi.select(r"^Use as Start$")

        hmi.wait_for_screen("SetupRouteSubScreen")
        session = hmi.guidance().session
        assert near(session.start, *GALLERY), session
        assert not session.HasField("end"), session
    finally:
        hmi.reset_guidance()
