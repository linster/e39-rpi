"""Mail's contact picker: recent people first, then the address book paged 50 at a time, A–Z jump, and search."""

import re

import pytest


def _open_picker(hmi):
    hmi.go("MailScreen")
    hmi.select(r"^✉ New Message$")
    hmi.wait_for_screen("MailComposeScreen")
    hmi.select(r"^TO, Add")
    hmi.select(r"^Add from Contacts\.\.\.$")
    hmi.wait_for_screen("ContactPickerScreen")


@pytest.mark.fake_contacts
@pytest.mark.fake_mail
def test_contact_picker(hmi):
    _open_picker(hmi)

    hmi.expect_text(r"· 1–50 of \d+$")
    rows = [t.text for t in hmi.items()]
    assert rows[:4] == [
        "Cancel",
        "SEARCH, Type a name or address...",
        "TYPE AN ADDRESS, e.g. anna@example.com",
        "Jump to A–Z...",
    ], rows[:4]
    # Recent mail first: Anna, who's also in the address book.
    assert rows[4] == "Anna Kowalski, anna@example.com · Recent · Personal", rows[4]
    assert any(r.endswith("· Recent") and "Prairie Euro Garage" in r for r in rows), rows
    # Then the address book, by name; 50 people per page and "Show more (n left)" at the bottom.
    assert "Alex Abbott, alex.abbott@club.example.org · Members" in rows, rows
    assert "Show previous" not in rows, rows
    assert len(rows[4:-1]) == 50, len(rows[4:-1])
    assert re.match(r"^Show more \(\d+ left\)$", rows[-1]), rows[-1]
    hmi.shot("picker")

    # Someone not in recent mail, by search (single result: no paging or A–Z row).
    hmi.select(r"^SEARCH")
    hmi.type_text("adams")
    hmi.expect_text(r"^Choose Recipient · \"adams\"$|^TO: Choose Recipient · \"adams\"$")
    rows = [t.text for t in hmi.items()][3:]
    assert rows == ["Zoë Adams, zoe@example.co.uk · Personal"], rows
    hmi.shot("search")
    hmi.select(r"^Zoë Adams")
    hmi.wait_for_screen("MailComposeScreen")
    hmi.expect_text(r"^TO, Zoë Adams$")


@pytest.mark.fake_contacts
@pytest.mark.fake_mail
def test_contact_picker_paging(hmi):
    _open_picker(hmi)

    # Page forward with "Show more" until the end.
    pages = 1
    while True:
        rows = [t.text for t in hmi.items()]
        if not rows[-1].startswith("Show more ("):
            break
        hmi.select(r"^Show more \(")
        pages += 1
        # Fresh page puts the knob back at the top and adds "Show previous".
        assert hmi.selected() == "Cancel", hmi.selected()
        next_rows = [t.text for t in hmi.items()]
        assert next_rows[4] == "Show previous", next_rows[:6]
        if pages == 2:
            hmi.expect_text(r"· 51–100 of \d+$")
            hmi.shot("page-2")
            # Step back to page 1 and forward again.
            hmi.select(r"^Show previous$")
            hmi.expect_text(r"· 1–50 of \d+$")
            assert "Show previous" not in [t.text for t in hmi.items()]
            hmi.select(r"^Show more \(")
            hmi.expect_text(r"· 51–100 of \d+$")
        assert pages < 20, "Too many pages"

    assert pages >= 5, pages
    rows = [t.text for t in hmi.items()]
    assert rows[-1] == "Jon Young, jon.young@club.example.org · Members", rows[-1]
    hmi.shot("last-page")

    # Pick the last club member without typing.
    hmi.select(r"^Jon Young, ")
    hmi.wait_for_screen("MailComposeScreen")
    hmi.expect_text(r"^TO, Jon Young$")


@pytest.mark.fake_contacts
@pytest.mark.fake_mail
def test_contact_picker_jump_to_letter(hmi):
    _open_picker(hmi)

    hmi.select(r"^Jump to A–Z\.\.\.$")
    hmi.wait_for(lambda s: s.side_pane_open, "the letters")
    letters = [t.text for t in hmi.items()]
    assert letters[0] == "Go Back", letters
    assert re.match(r"^Recent · \d+$", letters[1]), letters
    assert [l.split(" ")[0] for l in letters[2:]] == [chr(c) for c in range(ord("A"), ord("Z"))], letters
    hmi.shot("letters")

    hmi.select(r"^K · ")
    assert hmi.selected() == "Cancel", hmi.selected()
    rows = [t.text for t in hmi.items()]
    assert rows[4] == "Show previous", rows[:6]
    assert rows[5] == "Alex Klein, alex.klein@club.example.org · Members", rows[:7]
    assert re.match(r"^Show more \(\d+ left\)$", rows[-1]), rows[-1]
    hmi.shot("jump-k")

    # Back to Recent via A–Z.
    hmi.select(r"^Jump to A–Z\.\.\.$")
    hmi.wait_for(lambda s: s.side_pane_open, "the letters")
    hmi.select(r"^Recent · ")
    hmi.expect_text(r"· 1–50 of \d+$")
    rows = [t.text for t in hmi.items()]
    assert rows[4] == "Anna Kowalski, anna@example.com · Recent · Personal", rows[:6]

    # Jump to Y and pick Jon Young.
    hmi.select(r"^Jump to A–Z\.\.\.$")
    hmi.wait_for(lambda s: s.side_pane_open, "the letters")
    hmi.select(r"^Y · ")
    rows = [t.text for t in hmi.items()]
    assert rows[5] == "Alex Young, alex.young@club.example.org · Members", rows[:7]
    assert rows[-1] == "Jon Young, jon.young@club.example.org · Members", rows[-1]
    hmi.shot("jump-y")
    hmi.select(r"^Jon Young, ")
    hmi.wait_for_screen("MailComposeScreen")
    hmi.expect_text(r"^TO, Jon Young$")
