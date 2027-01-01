"""MusicLibraryScreen (Artists/Albums/Folders/Playlists) and MusicSettingsScreen."""

import pytest


@pytest.mark.fake_music
def test_library_browse_and_play_all(hmi):
    hmi.go("MusicPlayerScreen")
    hmi.select(r"^Library$")
    hmi.wait_for_screen("MusicLibraryScreen")
    hmi.shot("library-root")

    hmi.expect_text(r"^MUSIC LIBRARY$")
    hmi.expect_text(r"^Artists$")
    hmi.expect_text(r"^Albums$")
    hmi.expect_text(r"^Folders$")
    hmi.expect_text(r"^Playlists$")

    # Artists -> Kraftwerk -> Autobahn -> Play All
    hmi.select(r"^Artists$")
    hmi.wait_for(lambda _: any(t.text == "Kraftwerk" for t in hmi.texts()), "Artists list")
    hmi.select(r"^Kraftwerk$")
    hmi.wait_for(lambda _: any(t.text == "Autobahn" for t in hmi.texts()), "Kraftwerk albums")
    hmi.select(r"^Autobahn$")
    hmi.wait_for(lambda _: any("Autobahn" in t.text for t in hmi.texts()) and any(t.text == "Play All" for t in hmi.texts()), "Autobahn tracks")
    hmi.shot("library-album-tracks")

    hmi.select(r"^Play All$")
    hmi.wait_for_notification(r"^Playing$")

    # Back up to Root -> Folders -> [DIR] USB
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "KRAFTWERK" for t in hmi.texts()), "back to Kraftwerk")
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "ARTISTS" for t in hmi.texts()), "back to Artists")
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "MUSIC LIBRARY" for t in hmi.texts()), "back to Root")

    hmi.select(r"^Folders$")
    hmi.wait_for(lambda _: any(t.text == "[DIR] USB" for t in hmi.texts()), "Folders root")
    hmi.shot("library-folders")
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "MUSIC LIBRARY" for t in hmi.texts()), "back to Root from Folders")

    # Playlists -> Night Drive
    hmi.select(r"^Playlists$")
    hmi.wait_for(lambda _: any(t.text == "Night Drive" for t in hmi.texts()), "Playlists")
    hmi.shot("library-playlists")
    hmi.select(r"^Night Drive$")
    hmi.wait_for(lambda _: any("Roygbiv" in t.text for t in hmi.texts()), "Night Drive tracks")

    # Go back to MusicPlayerScreen and confirm Kraftwerk's Autobahn is now playing
    hmi.go("MusicPlayerScreen")
    hmi.expect_text(r"^Autobahn$")
    hmi.expect_text(r"^Kraftwerk$")


@pytest.mark.fake_music
def test_music_settings_screen(hmi):
    hmi.select(r"^Settings$")
    hmi.wait_for_screen("SettingsRootMenu")
    hmi.select(r"^App Settings$")
    hmi.wait_for_screen("AppSettingsScreen")
    hmi.select(r"^Music Settings$")
    hmi.wait_for_screen("MusicSettingsScreen")
    hmi.shot("music-settings")

    hmi.expect_text(r"^MUSIC SETTINGS$")
    hmi.expect_text(r"^Server: localhost:6600$")
    hmi.expect_text(r"connected \(MPD 0\.23\.5-fake\)")

    # Edit host -> verify updated -> Reset Defaults
    hmi.select(r"^Set Host\.\.\.$")
    hmi.wait_for(lambda s: s.keyboard_open, "Set Host keyboard")
    hmi.clear_text(len("localhost"))
    hmi.type_text("mpd.local")
    hmi.wait_for(lambda _: any("Server: mpd.local:6600" in t.text for t in hmi.texts()), "host updated")

    hmi.select(r"^Reset Defaults$")
    hmi.wait_for(lambda _: any("Server: localhost:6600" in t.text for t in hmi.texts()), "host reset")

    # Rescan Library triggers notification
    hmi.select(r"^Rescan Library$")
    hmi.wait_for_notification(r"^MPD Library$")
