"""End-to-end tests for Calendar week arrows (#13) and event editor preview deduplication (#16)
against a live PIM bridge (e39-rpi-pim).

Exercises:
- #13: pressing ⏵ / ⏴ in WeekScreen loads events for the new date range (not just today's),
  and the header shows the inclusive range (start to start + numberOfDays - 1).
- #16: opening an event in CalendarEventEditScreen draws it once at full column width in the
  agenda preview (not twice side-by-side), while keeping other surrounding events visible.
"""

import datetime
import re

import pytest

from e39ui.hmi import HmiError

pytestmark = pytest.mark.pim_bridge

WEEK = "WeekScreen"
EDITOR = "CalendarEventEditScreen"
SLACK = 8


def format_range(start, number_of_days=3):
    """Matches AgendaScreen.formatAgendaDateRange: e.g. '6 Dec - 8 Dec'."""
    def fmt(d):
        return f"{d.day} {d.strftime('%b')}"
    end = start + datetime.timedelta(days=number_of_days - 1)
    return f"{fmt(start)} - {fmt(end)}"


def find_all(hmi, pattern):
    return [t for t in hmi.texts() if re.search(pattern, t.text)]


def find(hmi, pattern):
    found = find_all(hmi, pattern)
    if len(found) != 1:
        raise HmiError(f"{len(found)} texts match {pattern!r}: {[t.text for t in hmi.texts()]}")
    return found[0]


def wait_find(hmi, pattern, timeout_s=15):
    hmi.wait_for(lambda _state: bool(find_all(hmi, pattern)),
                 f"a text matching {pattern!r}", timeout_s=timeout_s)
    return find(hmi, pattern)


def test_week_arrows_load_new_days_and_header_range(hmi, calendar_bridge):
    b = calendar_bridge
    today = datetime.datetime.now(b.zone).date()
    prev_start = today - datetime.timedelta(days=3)
    next_start = today + datetime.timedelta(days=3)

    # One event in each of three consecutive 3-day windows (02:00-04:00 so they're visible without scrolling).
    b.create_timed("UI Past", b.at(prev_start + datetime.timedelta(days=1), 2), b.at(prev_start + datetime.timedelta(days=1), 4))
    b.create_timed("UI Now", b.at(today + datetime.timedelta(days=1), 2), b.at(today + datetime.timedelta(days=1), 4))
    b.create_timed("UI Future", b.at(next_start + datetime.timedelta(days=1), 2), b.at(next_start + datetime.timedelta(days=1), 4))

    hmi.go(WEEK)
    wait_find(hmi, r"^UI Now, 02:00 - 04:00$")
    hmi.expect_text(rf"^{re.escape(format_range(today, 3))}$")
    assert not find_all(hmi, r"^UI Future, ")
    assert not find_all(hmi, r"^UI Past, ")
    hmi.shot("current-window")

    # Step forward 3 days -> header updates (inclusive) and UI Future loads.
    hmi.select(r"^⏵$")
    wait_find(hmi, r"^UI Future, 02:00 - 04:00$")
    hmi.expect_text(rf"^{re.escape(format_range(next_start, 3))}$")
    assert not find_all(hmi, r"^UI Now, ")
    hmi.shot("next-window")

    # Step back 6 days (two presses of ⏴) -> UI Past loads.
    hmi.select(r"^⏴$")
    wait_find(hmi, r"^UI Now, 02:00 - 04:00$")
    hmi.expect_text(rf"^{re.escape(format_range(today, 3))}$")
    hmi.press()
    wait_find(hmi, r"^UI Past, 02:00 - 04:00$")
    hmi.expect_text(rf"^{re.escape(format_range(prev_start, 3))}$")
    assert not find_all(hmi, r"^UI Now, ")
    hmi.shot("prev-window")


def test_editor_preview_draws_edited_event_once(hmi, calendar_bridge):
    b = calendar_bridge
    today = datetime.datetime.now(b.zone).date()

    b.create_timed("UI Solo", b.at(today, 1), b.at(today, 3))
    b.create_timed("UI Neighbor", b.at(today, 4), b.at(today, 6))

    hmi.go(WEEK)
    wait_find(hmi, r"^UI Solo, 01:00 - 03:00$")
    wait_find(hmi, r"^UI Neighbor, 04:00 - 06:00$")

    hmi.select(r"^UI Solo, 01:00 - 03:00$")
    hmi.wait_for_screen(EDITOR)

    # Both events appear once each, and UI Solo takes the full column width (same as UI Neighbor),
    # not half width next to a duplicate of itself.
    solo = wait_find(hmi, r"^UI Solo, 01:00 - 03:00$")
    neighbor = wait_find(hmi, r"^UI Neighbor, 04:00 - 06:00$")
    assert len(find_all(hmi, r"^UI Solo, ")) == 1
    assert len(find_all(hmi, r"^UI Neighbor, ")) == 1
    assert abs(solo.x - neighbor.x) <= SLACK, f"Solo x={solo.x}, Neighbor x={neighbor.x}"
    assert abs(solo.width - neighbor.width) <= SLACK, \
        f"Solo width={solo.width} should match Neighbor width={neighbor.width} (not halved by duplicate)"
    hmi.shot("editor-single-box")
