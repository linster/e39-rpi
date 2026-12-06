"""Calendar week view (Calendar -> Week): where event boxes are drawn, for events shorter than an
hour, in the last hour of the day, and all day (EventSplitter's hour slots and getEndHour()).

Needs the PIM bridge with a writable "Test calendar" (e39-rpi-pim scripts/run-dev.sh
--test-calendar): the test makes its own events there and deletes them afterwards.

The week view shows today and the next 2 days, loaded once (its arrows don't load other days,
#13), and crashes on an event over several days (#12): skipped if those days have one.
"""

import datetime
import re

import pytest

from e39ui.hmi import HmiError

pytestmark = pytest.mark.pim_bridge

WEEK = "WeekScreen"
# Positions are in screen pixels; dividers and margins make a few pixels' slack.
SLACK = 8


def hour_label(hour):
    """The agenda's label for an hour: 0 -> "12:00 AM", 13 -> "01:00 PM"."""
    return datetime.time(hour).strftime("%I:%M %p")


def find(hmi, pattern):
    """The one text on screen matching `pattern`."""
    found = [t for t in hmi.texts() if re.search(pattern, t.text)]
    if len(found) != 1:
        raise HmiError(f"{len(found)} texts match {pattern!r}: {[t.text for t in hmi.texts()]}")
    return found[0]


def wait_find(hmi, pattern, timeout_s=15):
    hmi.wait_for(lambda _state: any(re.search(pattern, t.text) for t in hmi.texts()),
                 f"a text matching {pattern!r}", timeout_s=timeout_s)
    return find(hmi, pattern)


def hour_top(hmi, hour):
    """Where an hour's row starts: its label's top (the label is just under the hour's divider)."""
    return find(hmi, rf"^{re.escape(hour_label(hour))}$").y


def hour_height(hmi):
    return hour_top(hmi, 1) - hour_top(hmi, 0)


def assert_box(hmi, box, first_hour, hours):
    """`box` starts at `first_hour`'s row and is `hours` rows tall."""
    top, height = hour_top(hmi, first_hour), hours * hour_height(hmi)
    assert abs(box.y - top) <= SLACK, \
        f"{box.text!r} starts at y {box.y}, the {hour_label(first_hour)} row at {top}"
    assert abs(box.height - height) <= SLACK, \
        f"{box.text!r} is {box.height} px tall, {hours} hour(s) are {height}"


def scroll_down(hmi, hours):
    """Scrolls the agenda `hours` hours down (its ⏷ button, where the knob starts)."""
    for n in range(hours):
        on = hmi.selected()
        if on != "⏷":
            raise HmiError(f"Scrolling ({n} of {hours} done): the knob is on {on!r}, not ⏷")
        hmi.press()
    hmi.wait_idle()


def test_short_late_and_all_day_boxes(hmi, calendar_bridge):
    b = calendar_bridge
    today = datetime.datetime.now(b.zone).date()
    days = [today + datetime.timedelta(days=n) for n in range(3)]

    over_days = [o.summary for o in b.occurrences(b.at(days[0], 0), b.at(today + datetime.timedelta(days=3), 0))
                 if b.spans_days(o)]
    if over_days:
        pytest.skip(f"the week view crashes on events over several days (#12): {over_days}")

    b.create_timed("UI Coffee", b.at(days[1], 10), b.at(days[1], 10, 30))
    b.create_timed("UI Late", b.at(days[0], 23), b.at(days[0], 23, 30))
    b.create_all_day("UI Holiday", days[2])

    hmi.go(WEEK)
    coffee = wait_find(hmi, r"^UI Coffee, ")
    late = wait_find(hmi, r"^UI Late, ")
    holiday = wait_find(hmi, r"^UI Holiday, ")
    hmi.shot("week")

    # Shorter than an hour: one hour's row (its bottom was above its top: no height).
    assert coffee.text == "UI Coffee, 10:00 - 10:30"
    assert_box(hmi, coffee, 10, 1)
    # In the last hour: one row, ending at the divider after hour 23 (getEndHour() 24).
    assert late.text == "UI Late, 23:00 - 23:30"
    assert_box(hmi, late, 23, 1)
    # All day: the whole day, midnight to the divider after hour 23.
    assert holiday.text == "UI Holiday, 00:00 - 23:59"
    assert_box(hmi, holiday, 0, 24)
    # Placed in their respective day columns: Late (day 0), Coffee (day 1), Holiday (day 2).
    assert late.x + late.width <= coffee.x + SLACK, f"Late ({late.x}+{late.width}) should be left of Coffee ({coffee.x})"
    assert coffee.x + coffee.width <= holiday.x + SLACK, f"Coffee ({coffee.x}+{coffee.width}) should be left of Holiday ({holiday.x})"

    scroll_down(hmi, 9)
    hmi.shot("coffee")
    # Not scrolled to "Late": the 11 PM row can't be scrolled into view (#94), and the knob
    # leaves ⏷ by itself after ~20 presses (#95).
