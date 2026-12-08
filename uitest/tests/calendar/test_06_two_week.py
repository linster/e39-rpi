"""Calendar Two Week view (#18): a 4-week SmoothScroll.GridScroll showing 2 weeks at a time
(Sun–Sat), with a narrow week-opener column (opens that week's 7-day WeekScreen) and day cells
showing all-day and timed events (opens that day's 1-day WeekScreen).
"""

import datetime
import re

import pytest

from e39ui.hmi import HmiError

pytestmark = pytest.mark.pim_bridge

TWO_WEEK = "TwoWeekScreen"
WEEK = "WeekScreen"


def sunday_of_week(d):
    days_back = d.isoweekday() % 7
    return d - datetime.timedelta(days=days_back)


def format_day(d):
    return f"{d.day} {d.strftime('%b')}"


def format_range(start, days):
    end = start + datetime.timedelta(days=days - 1)
    if end == start:
        return format_day(start)
    return f"{format_day(start)} - {format_day(end)}"


def find_all(hmi, pattern):
    return [t for t in hmi.texts() if re.search(pattern, t.text)]


def wait_item(hmi, pattern, timeout_s=15):
    hmi.wait_for(
        lambda _s: any(re.search(pattern, t.text) for t in hmi.items()),
        f"an item matching {pattern!r}",
        timeout_s=timeout_s,
    )
    return next(t for t in hmi.items() if re.search(pattern, t.text))


def test_two_week_grid_events_scroll_and_drill_down(hmi, calendar_bridge):
    b = calendar_bridge
    today = datetime.datetime.now(b.zone).date()
    grid_start = sunday_of_week(today)

    # Week 1 (day 1 = Mon): both an all-day event and a timed event in the same cell.
    w1_mon = grid_start + datetime.timedelta(days=1)
    b.create_all_day("UI Retreat", w1_mon)
    b.create_timed("UI Standup", b.at(w1_mon, 9, 30), b.at(w1_mon, 10, 0))

    # Week 2 (starts at grid_start + 7): timed event on Wed.
    w2_start = grid_start + datetime.timedelta(days=7)
    w2_wed = w2_start + datetime.timedelta(days=3)
    b.create_timed("UI Dentist", b.at(w2_wed, 14, 0), b.at(w2_wed, 15, 0))

    # Week 3 (starts at grid_start + 14, off-screen until scrolled): timed event on Tue.
    w3_start = grid_start + datetime.timedelta(days=14)
    w3_tue = w3_start + datetime.timedelta(days=2)
    b.create_timed("UI Service", b.at(w3_tue, 11, 0), b.at(w3_tue, 12, 0))

    # Open Two Week from CalendarScreen.
    hmi.go("CalendarScreen")
    hmi.select(r"^Two Week$")
    hmi.wait_for_screen(TWO_WEEK)

    hmi.expect_text(rf"^{re.escape(format_range(grid_start, 28))}$")
    w1_cell = wait_item(hmi, r"UI Retreat.*09:30 UI Standup|09:30 UI Standup.*UI Retreat")
    wait_item(hmi, r"14:00 UI Dentist")
    wait_item(hmi, r"11:00 UI Service")

    # Narrow first column is strictly narrower than a day column.
    openers = [t for t in hmi.items() if re.match(r"^W\d+, ▸$", t.text)]
    assert len(openers) == 4, [t.text for t in openers]
    assert openers[0].width < w1_cell.width * 0.75, \
        f"Week opener width ({openers[0].width}) should be narrower than day cell ({w1_cell.width})"
    hmi.shot("two-week-top")

    # Selecting Week 2's narrow opener opens a 7-day WeekScreen starting on Week 2's Sunday.
    hmi.select(rf"^{re.escape(openers[1].text)}$")
    hmi.wait_for_screen(WEEK)
    hmi.expect_text(rf"^{re.escape(format_range(w2_start, 7))}$")
    hmi.wait_for(
        lambda _s: any("UI Dentist" in t.text for t in hmi.texts()),
        "UI Dentist in 7-day WeekScreen",
        timeout_s=15,
    )
    hmi.shot("week-from-opener")

    # Go back to TwoWeekScreen; turn onto Week 3's day cell (scrolls Week 3 into view) and open it.
    hmi.back()
    hmi.wait_for_screen(TWO_WEEK)
    wait_item(hmi, r"11:00 UI Service")
    hmi.select(r"11:00 UI Service", press=False)
    service_cell = wait_item(hmi, r"11:00 UI Service")
    win_h = hmi.state().window_height
    assert 0 <= service_cell.y and service_cell.y + service_cell.height <= win_h, \
        f"Expected Week 3 cell to scroll into view, got y={service_cell.y} h={service_cell.height} (win_h={win_h})"
    hmi.shot("two-week-scrolled")

    # Pressing the day cell opens a 1-day WeekScreen for that exact day.
    hmi.press()
    hmi.wait_for_screen(WEEK)
    hmi.expect_text(rf"^{re.escape(format_day(w3_tue))}$")
    hmi.wait_for(
        lambda _s: any("UI Service, 11:00 - 12:00" in t.text for t in hmi.texts()),
        "UI Service in 1-day WeekScreen",
        timeout_s=15,
    )
    hmi.shot("day-from-cell")

    # Go back and step forward 2 weeks via ⏵.
    hmi.back()
    hmi.wait_for_screen(TWO_WEEK)
    hmi.select(r"^⏵$")
    hmi.expect_text(rf"^{re.escape(format_range(grid_start + datetime.timedelta(days=14), 28))}$")
    hmi.shot("two-week-next")

    # Drill into a week from TwoWeekScreen, then use Menu -> Calendar Main Screen... to return
    # directly to CalendarScreen (not back to TwoWeekScreen).
    openers_next = [t for t in hmi.items() if re.match(r"^W\d+, ▸$", t.text)]
    hmi.select(rf"^{re.escape(openers_next[0].text)}$")
    hmi.wait_for_screen(WEEK)
    hmi.select(r"^Menu$")
    hmi.wait_for(lambda s: s.side_pane_open, "Week View menu")
    hmi.select(r"^Calendar Main Screen\.\.\.$")
    hmi.wait_for_screen("CalendarScreen")
