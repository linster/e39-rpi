"""Every music player screen is registered with Navigator.kt (zero unregistered @AutoDiscover screens)."""

MUSIC_SCREENS = [
    "ca.stefanm.ibus.gui.apps.music.views.MusicPlayerScreen",
    "ca.stefanm.ibus.gui.apps.music.views.MusicQueueScreen",
    "ca.stefanm.ibus.gui.apps.music.views.MusicLibraryScreen",
    "ca.stefanm.ibus.gui.apps.music.views.MusicSettingsScreen",
]


def test_music_screens_registered(hmi):
    registered, unregistered = hmi.list_screens()
    assert unregistered == [], f"@AutoDiscover screens missing from Navigator.kt: {unregistered}"
    missing = [s for s in MUSIC_SCREENS if s not in registered]
    assert missing == [], missing
