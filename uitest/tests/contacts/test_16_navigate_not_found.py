"""Navigate to an address the map doesn't have (#59, #84): Carl Carlson's Edmonton address is
off-map, so both the libpostal maps backend (e39-rpi-maps#9) and the sample geocoder return no
candidates. A notification says so; guidance isn't touched."""

import pytest

from ._navigate import navigate, open_contact


@pytest.mark.fake_contacts
def test_navigate_not_found(hmi):
    hmi.reset_guidance()
    open_contact(hmi, r"^Contacts \(Google\)", r"Carl Carlson")
    navigate(hmi, r"^HOME ADDRESS")
    s = hmi.wait_for_notification(r"^Address not found on the map$")
    assert "9 Jasper Ave" in s.notification.content_text, s.notification
    assert hmi.state().screen == "ContactDetailsScreen"
    assert hmi.guidance().session.state == "SETTING_UP"
