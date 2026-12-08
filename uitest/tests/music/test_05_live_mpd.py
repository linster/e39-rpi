"""Live MPD integration tests (@pytest.mark.mpd): runs against a real MPD daemon (e.g. QEMU's MPD)."""

import pytest

from ._music import select_described


@pytest.mark.mpd
def test_live_mpd_playback_now_playing_and_track_skip(hmi, mpd):
    files = mpd.list_all_files()
    if not files:
        pytest.skip("Live MPD library has no audio files")

    # Queue at least two entries so NextTrack/PrevTrack can visibly move positions
    first_file = files[0]
    second_file = files[1] if len(files) > 1 else files[0]
    mpd.command("clear")
    mpd.command("add", first_file)
    mpd.command("add", second_file)
    mpd.command("repeat", 1)
    mpd.command("play", 0)

    expected_title = mpd.currentsong().get("Title") or first_file.rsplit("/", 1)[-1]

    # MusicPlayerScreen reflects live MPD state
    hmi.go("MusicPlayerScreen")
    hmi.wait_for(lambda _: bool(hmi.described(r"^Pause$")), "live MPD playing in MusicPlayerScreen")
    hmi.wait_for(lambda _: any(expected_title in t.text for t in hmi.texts()), f"track title {expected_title!r}")
    hmi.shot("live-music-player")

    # NowPlayingMenu shows track info written by MpdTrackInfoPrinter and inline controls
    hmi.go("NowPlayingMenu")
    hmi.wait_for(lambda _: bool(hmi.described(r"^Pause$")), "live MPD inline controls on NowPlayingMenu")
    hmi.wait_for(lambda _: any(expected_title.upper() in t.text.upper() for t in hmi.texts()), "live track title in NowPlaying header")
    hmi.shot("live-now-playing")

    # Steering-wheel NextTrack skips the real MPD daemon from pos 0 -> pos 1
    assert mpd.status().get("song") == "0"
    hmi.next_track()
    hmi.wait_for(lambda _: mpd.status().get("song") == "1", "live MPD advanced to song pos 1")

    # Queue screen shows the 2 real MPD tracks
    hmi.go("MusicQueueScreen")
    hmi.wait_for(lambda _: any(t.text == "QUEUE (2)" for t in hmi.texts()), "QUEUE (2) from live MPD")
    hmi.shot("live-music-queue")

    # Library Folders lists real MPD root entries
    hmi.go("MusicLibraryScreen")
    hmi.select(r"^Folders$")
    hmi.wait_for(lambda _: any(t.text == "FOLDERS" for t in hmi.texts()) and not any(t.text == "Loading..." for t in hmi.texts()), "live MPD folders loaded")
    hmi.shot("live-music-library")

    # Pause via MusicPlayerScreen pauses real MPD
    hmi.go("MusicPlayerScreen")
    select_described(hmi, r"^Pause$")
    hmi.wait_for(lambda _: mpd.status().get("state") == "pause", "live MPD paused from HMI")
