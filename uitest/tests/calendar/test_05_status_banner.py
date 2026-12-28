"""Calendar status banner (#19): when the PIM bridge isn't reachable, Week, Month and To-do
screens show a one-line banner explaining why there are no events; when the bridge is running
with calendars, no banner is shown.
"""

import os
import re

import pytest

from e39ui.hmi import Hmi
from e39ui.targets.local import LocalTarget, free_port


@pytest.fixture
def offline_hmi(pytestconfig, out_dir):
    if pytestconfig.getoption("--target") != "local":
        pytest.skip("local target only: uses an HMI pointed at a closed bridge port")
    closed_port = free_port()
    target = LocalTarget(
        os.path.join(out_dir, "offline-calendar-hmi"),
        jar=pytestconfig.getoption("--jar"),
        bridge=f"127.0.0.1:{closed_port}",
        capture=pytestconfig.getoption("--probe-capture"),
    )
    target.start()
    hmi = Hmi(target.address)
    try:
        target.wait_ready(hmi)
        hmi.wait_idle(timeout_ms=60000)
        hmi.start_test(os.path.join(out_dir, "calendar_test_05_status_banner"))
        yield hmi
    finally:
        hmi.close()
        target.stop()


def test_unreachable_bridge_shows_banner_on_calendar_screens(offline_hmi):
    hmi = offline_hmi
    for screen, shot in [
        ("WeekScreen", "week-unreachable"),
        ("MonthScreen", "month-unreachable"),
        ("TodoListScreen", "todo-unreachable"),
    ]:
        hmi.go(screen)
        hmi.wait_for(
            lambda _s: any(re.search(r"^Calendar not reachable", t.text) for t in hmi.texts()),
            f"status banner on {screen}",
            timeout_s=15,
        )
        hmi.expect_text(r"^Calendar not reachable:")
        if screen == "TodoListScreen":
            hmi.expect_text(r"^Loading\.\.\.$", present=False)
        hmi.shot(shot)


@pytest.mark.pim_bridge
def test_healthy_bridge_shows_no_banner(hmi, calendar_bridge):
    for screen in ["WeekScreen", "MonthScreen", "TodoListScreen"]:
        hmi.go(screen)
        hmi.wait_idle()
        hmi.expect_text(r"^Calendar not reachable|^Calendar starting|^Calendar error|^No calendars yet", present=False)
