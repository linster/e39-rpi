"""End-to-end integration tests for the calendar agenda splitter and layout fixes (#12, #14, #15)
against a live PIM bridge (e39-rpi-pim) and the real HMI.

Exercises:
- Sub-hour overlapping events (side-by-side subdivision placement, 1-hour box height),
  partial-hour events, whole-hour events, and HH:MM zero-padded labels.
- Multi-day timed and multi-day all-day events split across columns (#12), plus clicking
  a split piece in WeekScreen to open CalendarEventEditScreen and verifying its preview
  renders the split pieces without crashing (idempotent splitToMultipleEvents()).
- Same-date-next-year events (366 pieces, crossing all month ends including Feb and New Year,
  #14 and isAllOnOneDay() date comparison) and stepping WeekScreen across Dec 31 -> Jan 1 to
  verify January pieces land in the right column (#15).
"""

import datetime
import re

import pytest

from e39ui.hmi import HmiError

pytestmark = pytest.mark.pim_bridge

WEEK = "WeekScreen"
EDITOR = "CalendarEventEditScreen"
SLACK = 8


def hour_label(hour):
    return datetime.time(hour).strftime("%I:%M %p")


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


def hour_top(hmi, hour):
    return find(hmi, rf"^{re.escape(hour_label(hour))}$").y


def hour_height(hmi):
    return hour_top(hmi, 1) - hour_top(hmi, 0)


def assert_box(hmi, box, first_hour, hours):
    top, height = hour_top(hmi, first_hour), hours * hour_height(hmi)
    assert abs(box.y - top) <= SLACK, \
        f"{box.text!r} starts at y {box.y}, the {hour_label(first_hour)} row at {top}"
    assert abs(box.height - height) <= SLACK, \
        f"{box.text!r} is {box.height} px tall, {hours} hour(s) are {height}"


def assert_left_of(left, right, label=""):
    assert left.x + left.width <= right.x + SLACK, \
        f"{label}{left.text!r} ({left.x}+{left.width}) should be left of {right.text!r} ({right.x})"


def same_date_next_year(d):
    try:
        return d.replace(year=d.year + 1)
    except ValueError:
        # Feb 29 -> Feb 28 next year.
        return d.replace(year=d.year + 1, day=28)


def test_overlapping_sub_hour_partial_hour_and_hhmm_formatting(hmi, calendar_bridge):
    b = calendar_bridge
    today = datetime.datetime.now(b.zone).date()
    days = [today + datetime.timedelta(days=n) for n in range(3)]

    b.create_timed("UI SubA", b.at(days[0], 9, 5), b.at(days[0], 9, 25))
    b.create_timed("UI SubB", b.at(days[0], 9, 15), b.at(days[0], 9, 45))
    b.create_timed("UI Partial", b.at(days[1], 14, 30), b.at(days[1], 15, 15))
    b.create_timed("UI Whole", b.at(days[2], 8, 0), b.at(days[2], 11, 0))

    hmi.go(WEEK)
    sub_a = wait_find(hmi, r"^UI SubA, ")
    sub_b = wait_find(hmi, r"^UI SubB, ")
    partial = wait_find(hmi, r"^UI Partial, ")
    whole = wait_find(hmi, r"^UI Whole, ")
    hmi.shot("sub-hour-and-partial")

    assert sub_a.text == "UI SubA, 09:05 - 09:25"
    assert_box(hmi, sub_a, 9, 1)
    assert sub_b.text == "UI SubB, 09:15 - 09:45"
    assert_box(hmi, sub_b, 9, 1)
    # Two overlapping sub-hour events in hour 9 are placed side by side, not stacked.
    left, right = sorted([sub_a, sub_b], key=lambda t: t.x)
    assert_left_of(left, right, "overlapping sub-hour: ")

    assert partial.text == "UI Partial, 14:30 - 15:15"
    assert_box(hmi, partial, 14, 2)

    assert whole.text == "UI Whole, 08:00 - 11:00"
    assert_box(hmi, whole, 8, 3)

    assert_left_of(right, partial, "day 0 vs day 1: ")
    assert_left_of(partial, whole, "day 1 vs day 2: ")


def test_multi_day_all_day_and_open_piece_in_editor(hmi, calendar_bridge):
    """Multi-day timed + multi-day all-day events split across columns, and clicking a split piece
    opens CalendarEventEditScreen without crashing in the preview's AgendaCalendarLayout."""
    b = calendar_bridge
    today = datetime.datetime.now(b.zone).date()
    days = [today + datetime.timedelta(days=n) for n in range(3)]

    b.create_timed("UI Trip", b.at(days[0], 10), b.at(days[2], 15))
    b.create_all_day("UI Fest", days[1], days=2)

    hmi.go(WEEK)
    trip_1 = wait_find(hmi, r"^UI Trip, \(1 / 3\) ")
    trip_2 = wait_find(hmi, r"^UI Trip, \(2 / 3\) ")
    trip_3 = wait_find(hmi, r"^UI Trip, \(3 / 3\) ")
    fest_1 = wait_find(hmi, r"^UI Fest, \(1 / 2\) ")
    fest_2 = wait_find(hmi, r"^UI Fest, \(2 / 2\) ")
    hmi.shot("week-trip-and-fest")

    assert trip_1.text == "UI Trip, (1 / 3) 10:00 - 23:59"
    assert_box(hmi, trip_1, 10, 14)
    assert trip_2.text == "UI Trip, (2 / 3) 00:00 - 23:59"
    assert_box(hmi, trip_2, 0, 24)
    assert trip_3.text == "UI Trip, (3 / 3) 00:00 - 15:00"
    assert_box(hmi, trip_3, 0, 15)

    assert fest_1.text == "UI Fest, (1 / 2) 00:00 - 23:59"
    assert_box(hmi, fest_1, 0, 24)
    assert fest_2.text == "UI Fest, (2 / 2) 00:00 - 23:59"
    assert_box(hmi, fest_2, 0, 24)

    # On day 1 and day 2, Trip and Fest overlap and sit side by side within their day column.
    d1_left, d1_right = sorted([trip_2, fest_1], key=lambda t: t.x)
    d2_left, d2_right = sorted([trip_3, fest_2], key=lambda t: t.x)
    assert_left_of(trip_1, d1_left, "day 0 vs day 1: ")
    assert_left_of(d1_left, d1_right, "day 1 overlap: ")
    assert_left_of(d1_right, d2_left, "day 1 vs day 2: ")
    assert_left_of(d2_left, d2_right, "day 2 overlap: ")

    # Clicking piece (2 / 3) opens the full event in CalendarEventEditScreen; the editor splits
    # eventToEdit into AgendaCalendarLayout, exercising idempotent splitToMultipleEvents().
    hmi.select(r"^UI Trip, \(2 / 3\) ")
    hmi.wait_for_screen(EDITOR)
    # Verify the form opened the full unsplit event (days[0] 10:00 -> days[2] 15:00), not piece 2's slice.
    hmi.expect_text(r"^✐ UI Trip$")
    hmi.expect_text(rf"^✐ {days[0].strftime('%d %b')}$")
    hmi.expect_text(rf"^✐ {days[2].strftime('%d %b')}$")
    hmi.expect_text(r"^✐ 10:00$")
    hmi.expect_text(r"^✐ 15:00$")
    # CalendarEventEditScreen's preview starts at startDate - 1 for 3 days (shows pieces 1 and 2).
    assert find_all(hmi, r"^UI Trip, \(1 / 3\) 10:00 - 23:59$"), \
        f"Expected piece (1 / 3) in editor preview; texts: {[t.text for t in hmi.texts()]}"
    assert find_all(hmi, r"^UI Trip, \(2 / 3\) 00:00 - 23:59$"), \
        f"Expected piece (2 / 3) in editor preview; texts: {[t.text for t in hmi.texts()]}"
    hmi.shot("editor-preview")


def test_year_long_event_month_ends_and_new_year_columns(hmi, calendar_bridge):
    """End-to-end check for #14 (month ends & New Year), isAllOnOneDay() across years, iterative
    366-day splitting, and #15 (agenda columns across Dec 31 -> Jan 1)."""
    b = calendar_bridge
    today = datetime.datetime.now(b.zone).date()
    next_year_same_day = same_date_next_year(today)
    year_total = (next_year_same_day - today).days + 1

    # Pick the nearer Dec 31 so stepping the 3-day week view to straddle New Year takes few clicks.
    next_dec31 = datetime.date(today.year, 12, 31)
    prev_dec31 = datetime.date(today.year - 1, 12, 31)
    go_forward = (next_dec31 - today).days <= (today - prev_dec31).days
    target_dec31 = next_dec31 if go_forward else prev_dec31

    # Number of 3-day steps so start_day <= target_dec31 < start_day + 3 (and Jan 1 is inside the view
    # whenever start_day is Dec 30 or Dec 31; if start_day lands on Dec 29, Jan 1 is in the next window).
    if go_forward:
        steps = (target_dec31 - today).days // 3
        straddle_start = today + datetime.timedelta(days=3 * steps)
        # Ensure Jan 1 is inside [straddle_start, straddle_start + 2] (i.e. straddle_start is Dec 30 or 31).
        if straddle_start.day == 29:
            # 3-day view from Dec 29 is Dec 29..31; no Jan 1 in this window, so shift to Dec 30..Jan 1 isn't
            # reachable in multiples of 3 — verify Dec 29..31 then step once more to Jan 1..3.
            jan1_steps = steps + 1
        else:
            jan1_steps = steps
        ny_start = today
        ny_end = target_dec31 + datetime.timedelta(days=2)  # Jan 2
        button = "⏵"
    else:
        steps = ((today - target_dec31).days + 2) // 3
        straddle_start = today - datetime.timedelta(days=3 * steps)
        jan1_steps = steps - 1 if straddle_start.day == 29 else steps
        ny_start = target_dec31 - datetime.timedelta(days=2)  # Dec 29
        ny_end = today
        button = "⏴"

    ny_total = (ny_end - ny_start).days + 1

    b.create_timed("UI YearLong", b.at(today, 10), b.at(next_year_same_day, 11))
    b.create_timed("UI NewYear", b.at(ny_start, 11), b.at(ny_end, 15))

    hmi.go(WEEK)
    # Day 0..2: YearLong must split into `year_total` pieces (not treated as one day!).
    yl_1 = wait_find(hmi, rf"^UI YearLong, \(1 / {year_total}\) ")
    yl_2 = wait_find(hmi, rf"^UI YearLong, \(2 / {year_total}\) ")
    yl_3 = wait_find(hmi, rf"^UI YearLong, \(3 / {year_total}\) ")
    assert yl_1.text == f"UI YearLong, (1 / {year_total}) 10:00 - 23:59"
    assert_box(hmi, yl_1, 10, 14)
    assert yl_2.text == f"UI YearLong, (2 / {year_total}) 00:00 - 23:59"
    assert_box(hmi, yl_2, 0, 24)
    assert yl_3.text == f"UI YearLong, (3 / {year_total}) 00:00 - 23:59"
    assert_box(hmi, yl_3, 0, 24)
    hmi.shot("year-long-today")

    # Step WeekScreen to the New Year window (the already-loaded multi-day event stays in the view
    # while AgendaScreen shifts startDay, exercising #15's dayColumn() across Dec 31 -> Jan 1).
    if jan1_steps > 0:
        hmi.select(rf"^{re.escape(button)}$")
        for _ in range(jan1_steps - 1):
            hmi.press()
        hmi.wait_idle()

    window_start = today + datetime.timedelta(days=(3 * jan1_steps if go_forward else -3 * jan1_steps))
    window_days = [window_start + datetime.timedelta(days=i) for i in range(3)]
    jan1 = target_dec31 + datetime.timedelta(days=1)
    assert jan1 in window_days, f"Expected {jan1} in {window_days}"

    # Verify every day in window_days that UI NewYear covers is drawn in left-to-right column order.
    expected_boxes = []
    for day in window_days:
        if ny_start <= day <= ny_end:
            part = (day - ny_start).days + 1
            box = wait_find(hmi, rf"^UI NewYear, \({part} / {ny_total}\) ")
            expected_end = "15:00" if day == ny_end else "23:59"
            expected_start = "11:00" if day == ny_start else "00:00"
            assert box.text == f"UI NewYear, ({part} / {ny_total}) {expected_start} - {expected_end}"
            expected_boxes.append((day, box))

    assert len(expected_boxes) >= 2, f"Expected at least 2 New Year pieces in {window_days}"
    for (d_a, box_a), (d_b, box_b) in zip(expected_boxes, expected_boxes[1:]):
        assert_left_of(box_a, box_b, f"{d_a} vs {d_b}: ")
    hmi.shot("new-year-columns")
