"""MusicQueueScreen: queue listing, Play Now, Remove, Save playlist, and Clear."""

import pytest


@pytest.mark.fake_music
def test_queue_actions_and_clear(hmi):
    hmi.go("MusicPlayerScreen")
    hmi.select(r"^Queue \(4\)$")
    hmi.wait_for_screen("MusicQueueScreen")
    hmi.shot("queue-initial")

    hmi.expect_text(r"^QUEUE \(4\)$")
    hmi.expect_text(r"^> 1\. One More Time — Daft Punk$")
    hmi.expect_text(r"^2\. Aerodynamic — Daft Punk$")

    # Select track 2 -> Play Now -> becomes active track
    hmi.select(r"^2\. Aerodynamic")
    hmi.wait_for(lambda s: s.side_pane_open, "Queue Track side pane")
    hmi.shot("queue-track-actions")
    hmi.select(r"^Play Now$")
    hmi.wait_for(lambda s: not s.side_pane_open, "side pane closed")
    hmi.wait_for(lambda _: any("> 2. Aerodynamic" in t.text for t in hmi.texts()), "Aerodynamic active")

    # Remove track 1 -> queue shrinks to 3
    hmi.select(r"^1\. One More Time")
    hmi.wait_for(lambda s: s.side_pane_open, "Queue Track side pane for track 1")
    hmi.select(r"^Remove$")
    hmi.wait_for(lambda _: any(t.text == "QUEUE (3)" for t in hmi.texts()), "QUEUE (3)")

    # Save playlist via on-screen keyboard
    hmi.select(r"^Save\.\.\.$")
    hmi.wait_for(lambda s: s.keyboard_open, "Save playlist keyboard")
    hmi.type_text("Drive")
    hmi.wait_for_notification(r"^Playlist Saved$")

    # Clear queue -> empty state
    hmi.select(r"^Clear$")
    hmi.wait_for(lambda _: any(t.text == "QUEUE (0)" for t in hmi.texts()), "QUEUE (0)")
    hmi.expect_text(r"^Queue is empty$")
    hmi.shot("queue-cleared")
