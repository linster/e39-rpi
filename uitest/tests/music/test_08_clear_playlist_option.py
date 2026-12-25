"""MusicPlayerScreen Options -> Clear Playlist with Go Back-default confirmation (#216)."""

import pytest


def _exercise_clear_playlist(hmi, suffix: str):
    hmi.go("MusicPlayerScreen")
    hmi.wait_idle(from_now=True)
    hmi.expect_text(r"^Queue \(4\)$")

    # 1. Open Options... -> Clear Playlist (4) -> Go Back keeps all 4 tracks
    hmi.select(r"^Options\.\.\.$")
    hmi.wait_for(lambda s: s.side_pane_open, "Music Options side pane")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Clear Playlist \(4\)$", press=False)
    hmi.wait_idle(from_now=True)
    hmi.shot(f"01-music-options-clear-playlist-{suffix}")
    hmi.press()

    hmi.wait_for(lambda _: any("Clear 4 queued tracks?" in t.text for t in hmi.texts()), "Confirm Clear Playlist pane")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"02-confirm-clear-playlist-{suffix}")

    hmi.select(r"^Go Back$")
    hmi.wait_for(lambda s: not s.side_pane_open, "Confirm pane closed")
    hmi.expect_text(r"^Queue \(4\)$")

    # 2. Open Options... -> Clear Playlist (4) -> Confirm clears queue to 0 and posts notification
    hmi.select(r"^Options\.\.\.$")
    hmi.wait_for(lambda s: s.side_pane_open, "Music Options side pane")
    hmi.select(r"^Clear Playlist \(4\)$")
    hmi.wait_for(lambda _: any("Clear 4 queued tracks?" in t.text for t in hmi.texts()), "Confirm Clear Playlist pane")
    hmi.select(r"^Clear Playlist$")
    hmi.wait_for_notification(r"^Playlist Cleared$")
    hmi.wait_for(lambda _: any(t.text == "Queue (0)" for t in hmi.texts()), "Queue (0)")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"03-after-clear-playlist-{suffix}")


@pytest.mark.fake_music
def test_music_player_options_clear_playlist_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_clear_playlist(hmi, suffix="e39-400x234")


@pytest.mark.fake_music
def test_music_player_options_clear_playlist_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_clear_playlist(hmi, suffix="cardputer-320x170")
