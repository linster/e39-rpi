"""NowPlayingMenu inline MPD bar (playing vs stopped) and TrackButtonArbiter arbitration."""

import pytest

from ._music import select_described


@pytest.mark.fake_music
def test_now_playing_inline_controls_and_stop(hmi):
    # Start MPD playing so MpdTrackInfoPrinter publishes metadata and NowPlayingMenu shows inline bar
    hmi.go("MusicPlayerScreen")
    select_described(hmi, r"^Play$")
    hmi.wait_for(lambda _: bool(hmi.described(r"^Pause$")), "MPD playing")

    hmi.go("NowPlayingMenu")
    hmi.wait_for(lambda _: bool(hmi.described(r"^Pause$")), "NowPlaying inline Pause button")
    hmi.wait_for(lambda _: any("ONE MORE TIME" in t.text.upper() for t in hmi.texts()), "MPD track title in NowPlaying header")
    hmi.shot("now-playing-mpd-active")

    # Stop from NowPlayingMenu -> inline controls hide cleanly
    select_described(hmi, r"^Stop$")
    hmi.wait_for(lambda _: not hmi.described(r"^Pause$") and not hmi.described(r"^Play$"), "inline controls hidden when stopped")
    hmi.shot("now-playing-mpd-stopped")

    # Music Player entry navigates directly to MusicPlayerScreen
    hmi.select(r"^Music Player$")
    hmi.wait_for_screen("MusicPlayerScreen")


@pytest.mark.fake_music
@pytest.mark.fake_mail
def test_track_button_arbitration_between_mpd_and_mail_reader(hmi):
    # Start MPD playing on track 1 ("One More Time")
    hmi.go("MusicPlayerScreen")
    select_described(hmi, r"^Play$")
    hmi.wait_for(lambda _: bool(hmi.described(r"^Pause$")), "MPD playing")
    hmi.expect_text(r"^One More Time$")

    # Steering-wheel NextTrack on MusicPlayerScreen advances MPD to track 2 ("Aerodynamic")
    hmi.next_track()
    hmi.wait_for(lambda _: any(t.text == "Aerodynamic" for t in hmi.texts()), "MPD advanced to Aerodynamic")

    # Open a mail message in MessageReaderScreen (claims FOREGROUND track buttons)
    hmi.go("MailScreen")
    hmi.select(r"Inbox, 2$")
    hmi.wait_for_screen("MessageListScreen")
    hmi.select(r"Oil change reminder")
    hmi.wait_for_screen("MessageReaderScreen")
    hmi.expect_text(r"^Oil change reminder$")

    # NextTrack in MessageReaderScreen is claimed by FOREGROUND reader scroll handler, NOT MPD
    hmi.next_track()
    hmi.next_track()

    # Return to MusicPlayerScreen and confirm MPD stayed on "Aerodynamic" (did NOT skip)
    hmi.go("MusicPlayerScreen")
    hmi.expect_text(r"^Aerodynamic$")

    # On BMWMainMenu (no foreground handler), background MpdEventDispatcherService handles NextTrack
    hmi.go_root()
    hmi.next_track()
    hmi.go("MusicPlayerScreen")
    hmi.wait_for(lambda _: any(t.text == "Digital Love" for t in hmi.texts()),
                 "Background MPD advanced to Digital Love")
