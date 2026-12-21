"""Headless uitest for Matrix-backed Newsreader (#202-#208):
verifies rotary-knob navigation on NewsreaderHomeScreen, room filter sidepane,
DripFeedCardDetailsScreen (NorthButtonRowWithScroll + Reader + HN Comments + Menu),
Matrix mxc:// PDF handoff into PdfViewerScreen, and NewsreaderSettingsScreen.
"""


def _open_newsreader(hmi):
    """Navigate Main Menu -> More Apps... -> Newsreader via rotary knob."""
    hmi.go_root()
    if hmi.state().screen == "OobeWelcomeScreen":
        hmi.select(r"Skip setup")
        hmi.wait_for_screen("BMWMainMenu")
    hmi.select(r"More Apps")
    hmi.wait_for_screen("SnootPhoneMainMenu")
    hmi.select(r"^Newsreader$")
    hmi.wait_for_screen("NewsreaderHomeScreen")


def test_newsreader_feed_details_hn_and_pdf_handoff(hmi):
    _open_newsreader(hmi)
    hmi.wait_idle(from_now=True)
    hmi.shot("01-newsreader-feed")

    texts = [t.text for t in hmi.texts()]
    assert any("LINUX 7.1" in t.upper() or "Linux 7.1" in t for t in texts), f"Expected sample article in feed: {texts}"

    # 1. Deterministic left-menu knob order:
    #    0=Go Back, 1=↓ Next Article, 2=↑ Prev Article, 3=Poll Feeds Now, 4=Room: All Rooms, 5=Settings,
    #    6=Active card DONE, 7=Active card VIEW MORE, 8=Active card SAVE.
    # Open Room filter sidepane (index 4) and verify both rooms appear, then close.
    hmi.right(4)
    hmi.press()
    hmi.wait_for(lambda s: s.side_pane_open, "room filter sidepane")
    hmi.shot("02-newsreader-room-filter")
    pane_texts = [t.text for t in hmi.texts()]
    assert any("Tech News" in t for t in pane_texts), f"Expected Tech News in sidepane: {pane_texts}"
    assert any("Local News" in t for t in pane_texts), f"Expected Local News in sidepane: {pane_texts}"
    # Select "All Rooms" (first button in sidepane) to close sidepane cleanly
    hmi.press()
    hmi.wait_for(lambda s: not s.side_pane_open, "room filter sidepane closed")

    # 2. Rotate from Room (4) -> Settings (5) -> DONE (6) -> VIEW MORE (7) and press -> DripFeedCardDetailsScreen!
    hmi.right(3)
    hmi.press()
    hmi.wait_for_screen("DripFeedCardDetailsScreen")
    hmi.wait_idle(from_now=True)
    hmi.shot("03-newsreader-details-reader")

    reader_texts = [t.text for t in hmi.texts()]
    assert any("streamlined ring buffer" in t for t in reader_texts), f"Expected ad-free reader text: {reader_texts}"

    # 3. Scroll Reader text via ⏷ (index 0 in NorthButtonRowWithScroll), then open Menu (index 2)
    hmi.press()
    hmi.wait_idle(from_now=True)
    hmi.right(2)
    hmi.press()
    hmi.wait_for(lambda s: s.side_pane_open, "Article Actions sidepane")
    hmi.shot("04-newsreader-details-menu")

    # Switch to HN Comments:
    # Menu buttons: 0=Go Back, 1=Mark Done, 2=Save, 3=View PDF (Cached), 4=View PDF + HN, 5=View HN Comments
    hmi.right(5)
    hmi.press()
    hmi.wait_for(lambda s: not s.side_pane_open, "Article Actions closed for HN Comments")
    hmi.wait_idle(from_now=True)
    hmi.shot("05-newsreader-details-hn")

    hn_texts = [t.text for t in hmi.texts()]
    assert any("e39_driver" in t for t in hn_texts), f"Expected HN comment author in {hn_texts}"

    # 4. Open Menu again (focus is still on index 2 = Menu) -> select View PDF (Cached) (index 3) -> PdfViewerScreen!
    hmi.press()
    hmi.wait_for(lambda s: s.side_pane_open, "Article Actions sidepane for PDF")
    hmi.right(3)
    hmi.press()
    hmi.wait_for_screen("PdfViewerScreen", timeout_s=15)
    hmi.wait_idle(from_now=True)
    hmi.shot("06-newsreader-pdf-viewer")


def test_newsreader_settings_screen(hmi):
    _open_newsreader(hmi)
    # Left menu: 0=Go Back, 1=↓ Next, 2=↑ Prev, 3=Poll, 4=Room, 5=Settings
    hmi.right(5)
    hmi.press()
    hmi.wait_for_screen("NewsreaderSettingsScreen")
    hmi.wait_idle(from_now=True)
    hmi.shot("07-newsreader-settings")

    settings_texts = [t.text for t in hmi.texts()]
    assert any("Auto-Mark Done When Viewed" in t for t in settings_texts), f"Missing auto-mark setting: {settings_texts}"
    assert any("Download All Unread PDFs" in t for t in settings_texts), f"Missing PDF prefetch action: {settings_texts}"
