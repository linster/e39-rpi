"""MusicPlayerScreen playback controls, seek slider, and Options SmoothScroll side-pane."""

import pytest

from ._music import select_described


@pytest.mark.fake_music
def test_player_transport_and_options(hmi):
    hmi.select(r"^Music Player$")
    hmi.wait_for_screen("MusicPlayerScreen")
    hmi.shot("player-initial")

    # Initial FakeMpdRepository state: paused on track 1 of 4 ("One More Time" / "Daft Punk" / "Discovery")
    hmi.expect_text(r"^MUSIC PLAYER$")
    hmi.expect_text(r"^One More Time$")
    hmi.expect_text(r"^Daft Punk$")
    hmi.expect_text(r"^Discovery$")
    hmi.expect_text(r"VOL 70%")
    hmi.expect_text(r"^Queue \(4\)$")

    # Play -> icon description flips from Play to Pause
    select_described(hmi, r"^Play$")
    hmi.wait_for(lambda _: bool(hmi.described(r"^Pause$")), "Pause button after Play")
    hmi.shot("player-playing")

    # Next -> advances to track 2 ("Aerodynamic")
    select_described(hmi, r"^Next$")
    hmi.wait_for(lambda _: any(t.text == "Aerodynamic" for t in hmi.texts()), "Aerodynamic")

    # Prev -> goes back to track 1 ("One More Time")
    select_described(hmi, r"^Prev$")
    hmi.wait_for(lambda _: any(t.text == "One More Time" for t in hmi.texts()), "One More Time")

    # Seek bar opens SEEK int slider modal
    hmi.select(r"\d\d:\d\d")
    hmi.wait_for(lambda s: s.modal_menu_open or any(t.text == "SEEK" for t in hmi.texts()), "SEEK slider")
    hmi.shot("player-seek-slider")
    hmi.press()  # exit scroll mode
    hmi.select(r"^Use value$")
    hmi.wait_for(lambda s: not s.modal_menu_open, "SEEK slider closed")

    # Options SmoothScroll side-pane: toggle Repeat and Random
    hmi.select(r"^Options\.\.\.$")
    hmi.wait_for(lambda s: s.side_pane_open, "Options side pane")
    hmi.shot("player-options")
    hmi.select(r"^Repeat: Off$")
    hmi.wait_for(lambda s: not s.side_pane_open, "Options closed after Repeat")
    hmi.expect_text(r"RPT")

    hmi.select(r"^Options\.\.\.$")
    hmi.wait_for(lambda s: s.side_pane_open, "Options side pane again")
    hmi.select(r"^Random: Off$")
    hmi.wait_for(lambda s: not s.side_pane_open, "Options closed after Random")
    hmi.expect_text(r"RPT  ·  RND")
    hmi.shot("player-badges-updated")

    # Stop playback
    select_described(hmi, r"^Stop$")
    hmi.wait_for(lambda _: bool(hmi.described(r"^Play$")), "Play button after Stop")
