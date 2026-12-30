"""Shared helpers for real-backend NavigateToAddress UI tests (#84).

Every test here runs against the real maps backend (mapConfig.geocode.useFakeData=false)
and needs no fake contacts or fake geocoding data.
"""

import re
import time


def wait_text(hmi, pattern, timeout_s=30):
    """Waits until any visible text on screen matches `pattern`."""
    deadline = time.time() + timeout_s
    while True:
        texts = [t.text for t in hmi.texts()]
        if any(re.search(pattern, t, re.I) for t in texts):
            return hmi.wait_idle(from_now=True)
        if time.time() > deadline:
            raise AssertionError(f"no text matching {pattern!r}; texts: {texts}")
        time.sleep(0.1)


def near(point, lat, lng, tol=1e-4):
    """Within ~10 m (at tol=1e-4) of the backend's expected coordinates."""
    return abs(point.latitude - lat) < tol and abs(point.longitude - lng) < tol


def geocode_and_set_point(
    hmi,
    query,
    expected_first_match,
    expected_coords,
    *,
    role="end",
    shot_prefix=None,
    structured=None,
):
    """Runs NavigateToAddress through the real backend, verifies the top match in the
    side pane, selects it, sets it as Start or End, and checks GuidanceSetupScreen."""
    hmi.reset_guidance()
    if hmi.state().notification.visible:
        hmi.clear_notification()
    try:
        hmi.navigate_to_address(query, **(structured or {}))
        wait_text(hmi, r"^\d+ match(es)?$")
        matches = [t.text for t in hmi.items()]
        assert len(matches) >= 2, f"expected Go Back + at least 1 match, got: {matches}"
        assert matches[1] == expected_first_match, (
            f"query={query!r}: expected first match {expected_first_match!r}, got {matches[1:]!r}"
        )
        if shot_prefix:
            hmi.shot(f"{shot_prefix}-matches")

        hmi.select("^" + re.escape(expected_first_match) + "$")
        button = "Use as Start" if role == "start" else "Use as End"
        wait_text(hmi, "^" + re.escape(button) + "$")
        if shot_prefix:
            hmi.shot(f"{shot_prefix}-detail")
        hmi.select("^" + re.escape(button) + "$")

        hmi.wait_for_screen("SetupRouteSubScreen")
        session = hmi.guidance().session
        assert session.state == "SETTING_UP", session
        chosen = session.start if role == "start" else session.end
        other_field = "end" if role == "start" else "start"
        assert near(chosen, *expected_coords), (
            f"query={query!r}: expected ~{expected_coords}, got ({chosen.latitude}, {chosen.longitude})"
        )
        assert not session.HasField(other_field), session
        return matches[1:]
    finally:
        hmi.reset_guidance()
