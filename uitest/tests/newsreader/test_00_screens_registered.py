"""Every Newsreader screen is registered with Navigator.kt (zero unregistered @AutoDiscover screens)."""

NEWSREADER_SCREENS = [
    "ca.stefanm.ibus.gui.apps.newsreader.NewsreaderHomeScreen",
    "ca.stefanm.ibus.gui.apps.newsreader.NewsreaderSettingsScreen",
    "ca.stefanm.ibus.gui.apps.newsreader.DripFeedCardDetailsScreen",
]


def test_newsreader_screens_registered(hmi):
    registered, unregistered = hmi.list_screens()
    assert unregistered == [], f"@AutoDiscover screens missing from Navigator.kt: {unregistered}"
    missing = [s for s in NEWSREADER_SCREENS if s not in registered]
    assert missing == [], missing
