"""Mail settings: notification toggles and muted accounts."""

import pytest

from e39ui.hmi import checkbox, checkbox_label


@pytest.mark.fake_mail
def test_settings(hmi):
    hmi.go("MailScreen")
    hmi.select(r"Mail Settings$")
    hmi.wait_for_screen("MailSettingsScreen")
    hmi.expect_text(checkbox("Notify About New Mail", True))
    hmi.expect_text(checkbox("Notify When Mail Is Sent or Fails", True))
    hmi.expect_text(r"^Quick Replies\.\.\. \(6\)$")
    hmi.shot("settings")

    hmi.select(r"Notify About New Mail$")
    hmi.expect_text(checkbox("Notify About New Mail", False))
    # The knob stays on the row it toggled.
    assert hmi.selected() == checkbox_label("Notify About New Mail", False), hmi.selected()
    hmi.select(r"Notify About New Mail$")
    hmi.expect_text(checkbox("Notify About New Mail", True))

    hmi.select(r"^Muted Accounts\.\.\.$")
    hmi.wait_for_screen("MailMuteScreen")
    hmi.expect_text(checkbox("Home", True))
    hmi.expect_text(checkbox("Work", True))
    hmi.select(r"Work$")
    hmi.expect_text(checkbox("Work", False))
    hmi.shot("muted")
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("MailSettingsScreen")
    hmi.expect_text(r"^Muted Accounts\.\.\. \(1\)$")
