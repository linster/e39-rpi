"""Pico Config (Settings -> Car Platform Config -> Pico Config, issue 57): fetch the Pico's
config, change settings, send it back.

Needs a Pico (skipped otherwise):
- `--pico fake`: a fake Pico on the local target's IBus pty (e39ui/fake_pico.py). Besides the
  screens, the tests check what reached it: a push carries the whole config with only the
  chosen setting changed, since the firmware replaces its whole config with a pushed one.
- `--pico real`: the target's own Pico (qemu/device). Checked through the screens only;
  tests put back what they change.

The HMI keeps the config it fetched for the whole session (ConfigProtoInstanceManager), so
each test starts with `fresh_home`: fetch, then discard what an earlier test left unsaved.
"""

import re
import time

import pytest

from e39ui.hmi import HmiError

pytestmark = pytest.mark.pico

HOME = "PicoSettingsHomeScreen"

# Link label on the home screen -> the screen it opens.
SCREENS = {
    "Bootsplash": "ScanProgramOnBootSettingsScreen",
    "Video Source on Startup": "VideoSourceOnBootSettingsScreen",
    "Aspect Ratio": "AspectRatioSettingsScreen",
}

MATCHES = r"^Matches the Pico$"
UNSAVED = r"^Unsaved changes \(\*\)$"
NO_ANSWER = r"^Pico didn't answer$"


def wait_text(hmi, pattern, timeout_s=10):
    """Waits until some text on screen matches `pattern` (ignoring case); returns the matches."""
    deadline = time.time() + timeout_s
    while True:
        found = [t.text for t in hmi.texts() if re.search(pattern, t.text, re.I)]
        if found:
            return found
        if time.time() > deadline:
            raise HmiError(f"No text matching {pattern!r} after {timeout_s} s on {hmi.state().screen}; "
                           f"texts: {[t.text for t in hmi.texts()]}")
        time.sleep(0.1)


def fetch(hmi):
    """Presses Fetch on the home screen and waits for the answer (or for the timeout)."""
    hmi.select(r"^Fetch config from Pico$")
    found = wait_text(hmi, f"{MATCHES}|{UNSAVED}|{NO_ANSWER}", timeout_s=10)
    if any(re.search(NO_ANSWER, t, re.I) for t in found):
        raise HmiError("The Pico didn't answer the config request")
    hmi.wait_idle()


def fresh_home(hmi):
    """On the home screen with the Pico's config fetched and nothing unsaved."""
    hmi.go(HOME)
    fetch(hmi)
    if any(t.text == "Discard changes" for t in hmi.items()):
        hmi.select(r"^Discard changes$")
        wait_text(hmi, MATCHES)
        hmi.wait_idle()


def link(hmi, label):
    """(value, changed) of a setting's link on the home screen: "Bootsplash: CLOCK *" -> ("CLOCK", True)."""
    pattern = rf"^{re.escape(label)}: (\S+)( \*)?$"
    for t in hmi.texts():
        m = re.match(pattern, t.text)
        if m:
            return m.group(1), m.group(2) is not None
    raise HmiError(f"No {label!r} link on {hmi.state().screen}; texts: {[t.text for t in hmi.texts()]}")


def choice(value, checked=None):
    """A choice on a setting's screen (CheckBoxMenuItem); `checked` None: either."""
    from e39ui.hmi import checkbox
    return checkbox(value, checked)


def choose(hmi, label, value):
    """From the home screen: opens the setting, picks `value`, and is back on the home screen."""
    hmi.select(rf"^{re.escape(label)}: ")
    hmi.wait_for_screen(SCREENS[label])
    hmi.select(choice(value), ignore_case=False)
    hmi.wait_for_screen(HOME)


def other(value, choices):
    return next(c for c in choices if c != value)


def send(hmi, expect=r"^Saved to the Pico$"):
    hmi.select(r"^Send changes to Pico$")
    wait_text(hmi, expect, timeout_s=15)
    hmi.wait_idle()


def test_fetch_shows_the_picos_config(hmi, pico):
    if pico is not None:
        pico.set(videoSourceOnBoot=pico.config.PICO, aspectRatio=pico.config.Zoom,
                 isIbusLogOutputEnabled=False)
    fresh_home(hmi)
    hmi.shot("fetched")

    hmi.expect_text(MATCHES)
    for label in SCREENS:
        value, changed = link(hmi, label)
        assert not changed, f"{label}: {value} is marked changed right after a fetch"

    if pico is not None:
        assert pico.status_requests >= 1
        assert link(hmi, "Video Source on Startup") == ("PICO", False)
        assert link(hmi, "Aspect Ratio") == ("Zoom", False)
        assert link(hmi, "IBUS Log Output Enabled") == ("Off", False)
        assert link(hmi, "Bootsplash") == ("LINSTEROS_BOOTSPLASH", False)
        assert not pico.pushes, "fetching pushed a config"


def test_changing_one_setting_pushes_the_whole_config(hmi, pico):
    fresh_home(hmi)
    before, _ = link(hmi, "Bootsplash")
    new = other(before, ["CLOCK", "NONE"])
    original = pico.config if pico is not None else None

    try:
        choose(hmi, "Bootsplash", new)
        assert link(hmi, "Bootsplash") == (new, True)
        hmi.expect_text(UNSAVED)
        hmi.shot("changed")

        send(hmi)
        hmi.shot("sent")
        assert link(hmi, "Bootsplash") == (new, False)
        hmi.expect_text(UNSAVED, present=False)

        if pico is not None:
            pushed = pico.wait_for_push()
            expected = type(original)()
            expected.CopyFrom(original)
            expected.scanProgramOnBoot = type(original).ScanProgram.Value(new)
            # Everything else, the firmware hash included, is what the Pico had.
            assert pushed == expected, f"pushed:\n{pushed}\nexpected:\n{expected}"
            assert pico.config == expected
            assert len(pico.pushes) == 1, f"{len(pico.pushes)} pushes"

        # And the Pico reports it on a new fetch.
        fresh_home(hmi)
        assert link(hmi, "Bootsplash") == (new, False)
    finally:
        if pico is None:
            # A real Pico: put the boot screen back.
            fresh_home(hmi)
            if link(hmi, "Bootsplash")[0] != before:
                choose(hmi, "Bootsplash", before)
                send(hmi)


def test_go_back_without_changes_changes_nothing(hmi, pico):
    fresh_home(hmi)
    before = link(hmi, "Video Source on Startup")

    hmi.select(r"^Video Source on Startup: ")
    hmi.wait_for_screen(SCREENS["Video Source on Startup"])
    hmi.expect_text(rf"^Current value: {before[0]}$")
    # The current value is the one checked, and only it.
    from e39ui.hmi import CHECKBOX_CHECKED
    checked = [t.text for t in hmi.texts() if re.match(rf"^\s*{re.escape(CHECKBOX_CHECKED)} ", t.text)]
    assert len(checked) == 1 and re.match(choice(before[0], checked=True), checked[0]), checked
    hmi.shot("subscreen")
    hmi.select(r"^Go back without changes$")
    hmi.wait_for_screen(HOME)

    assert link(hmi, "Video Source on Startup") == before
    hmi.expect_text(MATCHES)
    assert not any(t.text == "Send changes to Pico" for t in hmi.items())
    if pico is not None:
        assert not pico.pushes


def test_discard_changes_goes_back_to_the_picos_config(hmi, pico):
    fresh_home(hmi)
    before, _ = link(hmi, "Video Source on Startup")
    new = other(before, ["PICO", "PI"])

    choose(hmi, "Video Source on Startup", new)
    assert link(hmi, "Video Source on Startup") == (new, True)
    hmi.shot("changed")

    hmi.select(r"^Discard changes$")
    wait_text(hmi, MATCHES)
    hmi.shot("discarded")
    assert link(hmi, "Video Source on Startup") == (before, False)
    if pico is not None:
        assert not pico.pushes


# --- only with the fake Pico: a Pico that misbehaves ---

def test_no_answer_from_the_pico(hmi, pico):
    if pico is None:
        pytest.skip("needs --pico fake (a Pico that doesn't answer)")
    pico.answer_requests = False
    hmi.go(HOME)
    hmi.select(r"^Fetch config from Pico$")
    wait_text(hmi, r"^Reading config from the Pico\.\.\.$", timeout_s=5)
    wait_text(hmi, NO_ANSWER, timeout_s=10)  # the HMI waits 3 s
    hmi.shot("no-answer")
    assert pico.status_requests >= 1


def test_pico_that_doesnt_keep_the_pushed_config(hmi, pico):
    if pico is None:
        pytest.skip("needs --pico fake (a Pico that drops a pushed config)")
    fresh_home(hmi)
    before, _ = link(hmi, "Aspect Ratio")
    new = other(before, ["FourThree", "Zoom"])
    original = pico.config
    pico.keep_pushed_config = False

    choose(hmi, "Aspect Ratio", new)
    send(hmi, expect=r"^Pico didn't confirm the new config$")
    hmi.shot("not-confirmed")

    pushed = pico.wait_for_push()
    assert type(original).AspectRatio.Name(pushed.aspectRatio) == new
    assert pico.config == original, "the fake Pico kept the push"
    # The edit is still there, unsaved: the Pico still has the old value.
    assert link(hmi, "Aspect Ratio") == (new, True)
    assert any(t.text == "Send changes to Pico" for t in hmi.items())
