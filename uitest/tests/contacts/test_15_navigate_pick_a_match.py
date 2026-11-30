"""Navigate to an address with several exact matches (#59): the National Gallery of Canada's
"380 Sussex Dr, Ottawa" is 380 Sussex Drive in Ottawa and in Gatineau. Gatineau's, then Go Back to
the list, then Ottawa's as the route's start.

Runs with the maps backend's geocoder (QEMU, a Pi, or the local target's --maps-backend) or the
sample one, which plays back the backend's answers."""

import pytest

from ._navigate import navigate, near, open_contact, wait_text

GALLERY = (45.42954, -75.69881)  # "380 Sussex Drive, Ottawa" on the pinned map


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
        assert matches[1:3] == ["380 Sussex Drive, Ottawa (address)", "380 Sussex Drive, Gatineau (address)"], matches
        hmi.shot("matches")

        hmi.select(r"^380 Sussex Drive, Gatineau")
        wait_text(hmi, r"^Use as Start$")
        hmi.shot("gatineau")
        # Go Back: the list again.
        hmi.select(r"^Go Back$")
        wait_text(hmi, r"^\d+ matches$")
        hmi.select(r"^380 Sussex Drive, Ottawa")
        wait_text(hmi, r"^Use as Start$")
        hmi.select(r"^Use as Start$")

        hmi.wait_for_screen("SetupRouteSubScreen")
        session = hmi.guidance().session
        assert near(session.start, *GALLERY), session
        assert not session.HasField("end"), session
    finally:
        hmi.reset_guidance()
