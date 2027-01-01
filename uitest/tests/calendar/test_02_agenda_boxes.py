"""Calendar week view (Calendar -> Week): where event boxes are drawn, for events shorter than an
hour, in the last hour of the day, all day, and spanning multiple days (#12, EventSplitter's
hour slots, getEndHour(), and AgendaCalendarLayout's piece splitting).

Needs the PIM bridge with a writable "Test calendar" (e39-rpi-pim scripts/run-dev.sh
--test-calendar): the test makes its own events there and deletes them afterwards.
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

    b.create_timed("UI Coffee", b.at(days[1], 10), b.at(days[1], 10, 30))
    b.create_timed("UI Late", b.at(days[0], 23), b.at(days[0], 23, 30))
    b.create_all_day("UI Holiday", days[2])

    hmi.go(WEEK)
    coffee = wait_find(hmi, r"^UI Coffee, ")
    late = wait_find(hmi, r"^UI Late, ")
    holiday = wait_find(hmi, r"^UI Holiday, ")
    hmi.shot("week")

    # Day chips sit in a fixed header row above the hours (#94), never over 11 PM,
    # and the agenda opens scrolled to the current local hour (#278).
    now_hour = datetime.datetime.now(b.zone).hour
    day_chip = find(hmi, rf"^{days[0].strftime('%a')} {days[0].day} {days[0].strftime('%b')}$")
    assert day_chip.y + day_chip.height <= hour_top(hmi, now_hour) + SLACK, \
        f"Day chip ({day_chip.y}+{day_chip.height}) should be above {hour_label(now_hour)} ({hour_top(hmi, now_hour)})"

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

    # Scroll all the way to the bottom (#94, #95): knob stays on ⏷ the whole way, and the
    # 11:00 PM row ("UI Late") is completely visible below the day chips and above the status bar.
    scroll_down(hmi, 13)
    assert hmi.selected() == "⏷"
    hmi.shot("bottom-of-scroll")

    win_h = hmi.state().window_height
    status_bar_top = max(t.y for t in hmi.texts() if re.match(r"^\d{2}:\d{2} [AP]M$", t.text) and t.y > win_h * 0.8)
    day_chip_bottom = find(hmi, rf"^{days[0].strftime('%a')} {days[0].day} {days[0].strftime('%b')}$")
    late_bottom = find(hmi, r"^UI Late, ")
    eleven_pm = find(hmi, r"^11:00 PM$")
    assert day_chip_bottom.y + day_chip_bottom.height <= eleven_pm.y + SLACK, \
        f"11:00 PM ({eleven_pm.y}) should be below day chip ({day_chip_bottom.y + day_chip_bottom.height})"
    assert eleven_pm.y + eleven_pm.height <= status_bar_top + SLACK, \
        f"11:00 PM ({eleven_pm.y}+{eleven_pm.height}) should be above status bar ({status_bar_top})"
    assert day_chip_bottom.y + day_chip_bottom.height <= late_bottom.y + SLACK, \
        f"UI Late ({late_bottom.y}) should be below day chip"
    assert late_bottom.y + late_bottom.height <= status_bar_top + SLACK, \
        f"UI Late ({late_bottom.y}+{late_bottom.height}) should be fully above status bar ({status_bar_top})"

    # Pressing ⏶ once from the bottom scrolls up immediately (no dead clicks accumulated past max scroll).
    hmi.select(r"^⏶$")
    eleven_pm_after_up = find(hmi, r"^11:00 PM$")
    assert eleven_pm_after_up.y > eleven_pm.y, \
        f"Expected 11:00 PM to move down after one ⏶ press (was {eleven_pm.y}, now {eleven_pm_after_up.y})"

    # Selecting an off-screen event ("UI Coffee" at 10:00 while scrolled to the bottom) reports it
    # selected via semantics and scrolls it back into view; turning back to ⏷ highlights ⏷ again.
    hmi.select(r"^UI Coffee, ", press=False)
    assert hmi.selected() == "UI Coffee, 10:00 - 10:30"
    coffee_after = find(hmi, r"^UI Coffee, ")
    assert day_chip_bottom.y + day_chip_bottom.height <= coffee_after.y + SLACK and coffee_after.y + coffee_after.height <= status_bar_top + SLACK, \
        f"Expected UI Coffee to be scrolled into view, got y={coffee_after.y} h={coffee_after.height}"
    hmi.shot("coffee-selected")

    hmi.select(r"^⏷$", press=False)
    assert hmi.selected() == "⏷"


def test_multi_day_events_are_split_across_columns(hmi, calendar_bridge):
    """Multi-day and midnight-ending events split into per-day boxes without crashing (#12)."""
    b = calendar_bridge
    today = datetime.datetime.now(b.zone).date()
    days = [today + datetime.timedelta(days=n) for n in range(3)]

    # Overnight inside the view: two pieces (day 0 22:00-23:59, day 1 00:00-02:00).
    b.create_timed("UI Night", b.at(days[0], 22), b.at(days[1], 2))
    # Ends at midnight: one piece on day 1 (21:00-23:59), no empty piece on day 2.
    b.create_timed("UI Midnight", b.at(days[1], 21), b.at(days[2], 0))
    # Starts before the view: only its day 0 piece (2 / 2) is drawn.
    b.create_timed("UI Earlier", b.at(today - datetime.timedelta(days=1), 20), b.at(days[0], 3))
    # Extends past the view: only its day 2 piece (1 / 2) is drawn.
    b.create_timed("UI Later", b.at(days[2], 20), b.at(today + datetime.timedelta(days=3), 2))

    hmi.go(WEEK)
    night_1 = wait_find(hmi, r"^UI Night, \(1 / 2\) ")
    night_2 = wait_find(hmi, r"^UI Night, \(2 / 2\) ")
    midnight = wait_find(hmi, r"^UI Midnight, ")
    earlier = wait_find(hmi, r"^UI Earlier, ")
    later = wait_find(hmi, r"^UI Later, ")
    hmi.shot("multi-day")

    assert night_1.text == "UI Night, (1 / 2) 22:00 - 23:59"
    assert_box(hmi, night_1, 22, 2)
    assert night_2.text == "UI Night, (2 / 2) 00:00 - 02:00"
    assert_box(hmi, night_2, 0, 2)

    assert midnight.text == "UI Midnight, 21:00 - 23:59"
    assert_box(hmi, midnight, 21, 3)

    assert earlier.text == "UI Earlier, (2 / 2) 00:00 - 03:00"
    assert_box(hmi, earlier, 0, 3)

    assert later.text == "UI Later, (1 / 2) 20:00 - 23:59"
    assert_box(hmi, later, 20, 4)

    # Day columns: Earlier & Night(1/2) on day 0, Night(2/2) & Midnight on day 1, Later on day 2.
    assert earlier.x + earlier.width <= night_2.x + SLACK
    assert night_1.x + night_1.width <= midnight.x + SLACK
    assert midnight.x + midnight.width <= later.x + SLACK
