"""The month view marks today, and only in this month (issue 17): the same date a year back or
a year ahead isn't today.

"Today" is only a label colour on screen; the day's cell says it in its contentDescription,
which the probe reports as ScreenText.description. Today is the runner's date: on a device
whose clock or time zone differs from this computer's, near midnight, it can disagree.
"""

import calendar
import datetime
import re
import time

import pytest

from e39ui.hmi import HmiError

SCREEN = "MonthScreen"


def month_label(year, month):
    return f"{calendar.month_name[month]} {year}"


def wait_month(hmi, label, timeout_s=10):
    """Waits for the month view's header to say `label` ("December 2025")."""
    deadline = time.time() + timeout_s
    while True:
        if any(t.text == label for t in hmi.texts()):
            return hmi.wait_idle()
        if time.time() > deadline:
            raise HmiError(f"The month view doesn't show {label!r}; texts: {[t.text for t in hmi.texts()][:12]}")
        time.sleep(0.1)


def marked_today(hmi):
    """The day numbers in the cells described "Today"."""
    texts = hmi.texts()
    days = []
    for cell in [t for t in texts if t.description and re.fullmatch(r"Today", t.description, re.I)]:
        labels = [t.text for t in hmi.inside(cell, texts) if t.text.isdigit()]
        assert len(labels) == 1, f"the cell described Today holds {labels}"
        days.append(labels[0])
    return days


def expect_day(hmi, year, month, day):
    """The day's number is on screen, if that month has it (29 February doesn't, most years)."""
    if day <= calendar.monthrange(year, month)[1]:
        hmi.expect_text(rf"^{day}$")


def turn_months(hmi, button, presses):
    """Moves the month view `presses` months with ⏴ or ⏵ (the knob to it, then pressing)."""
    hmi.select(rf"^{button}$")
    for _ in range(presses - 1):
        hmi.press()


def test_today_is_marked_only_in_this_month(hmi):
    today = datetime.date.today()
    hmi.go(SCREEN)
    wait_month(hmi, month_label(today.year, today.month))
    hmi.shot("this-month")
    assert marked_today(hmi) == [str(today.day)]

    # A year back: the same date is there, but it isn't today.
    turn_months(hmi, "⏴", 12)
    wait_month(hmi, month_label(today.year - 1, today.month))
    hmi.shot("a-year-back")
    expect_day(hmi, today.year - 1, today.month, today.day)
    assert marked_today(hmi) == []

    # A year ahead.
    turn_months(hmi, "⏵", 24)
    wait_month(hmi, month_label(today.year + 1, today.month))
    hmi.shot("a-year-ahead")
    expect_day(hmi, today.year + 1, today.month, today.day)
    assert marked_today(hmi) == []

    if datetime.date.today() != today:
        pytest.skip("the date changed during the test")
