"""Incoming email attachments via MessageReaderScreen + ActionRouter (#242):
- Opens an email with a PDF attachment ("Insurance documents" -> policy.pdf),
  navigates ☰ -> Attachments (1)... -> policy.pdf -> ActionRouter side pane -> View PDF.
- Opens an email with PNG photo attachments ("Spring meet in Regina" -> 3 PNGs),
  navigates ☰ -> Attachments (3)... -> e39-lineup.png -> ActionRouter -> View Image.
"""

import time
import pytest


def _skip_oobe_if_needed(hmi):
    if hmi.state().screen == "OobeWelcomeScreen":
        hmi.select(r"Skip setup")
        hmi.wait_for_screen("BMWMainMenu")


@pytest.mark.fake_mail
def test_incoming_email_attachments_pdf_and_image(hmi):
    _skip_oobe_if_needed(hmi)

    # 1. Home Inbox -> "Insurance documents" (1 PDF attachment: policy.pdf)
    hmi.go("MailScreen")
    hmi.wait_for(lambda _: any("Inbox" in t.text for t in hmi.items()), "MailScreen folders")
    hmi.select(r"Inbox")
    hmi.wait_for_screen("MessageListScreen")
    hmi.select(r"Insurance documents")
    hmi.wait_for_screen("MessageReaderScreen")
    hmi.wait_for(lambda _: any("policy.pdf" in t.text for t in hmi.texts()), "Reader body with policy.pdf")
    hmi.wait_idle(from_now=True)

    # Press knob to switch from body scroll to toolbar, open ☰ actions menu
    hmi.press()
    hmi.wait_idle(from_now=True)
    hmi.select(r"^☰$")
    hmi.wait_for(lambda s: s.side_pane_open, "Message actions side pane")
    hmi.wait_idle(from_now=True)
    hmi.expect_text(r"^Attachments \(1\)\.\.\.$")
    hmi.shot("incoming-01-reader-actions-menu")

    # Open Attachments (1)... -> list of attachments
    hmi.select(r"^Attachments \(1\)\.\.\.$")
    hmi.wait_for(lambda _: any("policy.pdf" in t.text for t in hmi.items()), "Attachments side pane")
    hmi.wait_idle(from_now=True)
    hmi.shot("incoming-02-attachments-pane-pdf")

    # Select policy.pdf -> ActionRouter actions side pane
    hmi.select(r"policy\.pdf")
    hmi.wait_for(lambda _: any(t.text == "Open..." for t in hmi.items()), "ActionRouter PDF actions")
    hmi.wait_idle(from_now=True)
    actions = [t.text for t in hmi.items()]
    assert "Open..." in actions, actions
    assert "Save to Folder..." in actions, actions
    hmi.shot("incoming-03-actionrouter-pdf")

    # Open in PDF Viewer!
    hmi.select(r"^Open\.\.\.$")
    hmi.wait_for_screen("PdfViewerScreen", timeout_s=20)
    time.sleep(1.5)
    hmi.wait_idle(from_now=True)
    hmi.shot("incoming-04-pdf-viewer-opened")

    # 2. Car club folder -> "Spring meet in Regina" (3 PNG photo attachments)
    hmi.go("MailScreen")
    hmi.wait_for(lambda _: any("Car club" in t.text for t in hmi.items()), "Car club folder")
    hmi.select(r"Car club")
    hmi.wait_for_screen("MessageListScreen")
    hmi.select(r"Spring meet in Regina")
    hmi.wait_for_screen("MessageReaderScreen")
    hmi.wait_for(lambda _: any("e39-lineup.png" in t.text for t in hmi.texts()), "Reader body with PNGs")
    hmi.wait_idle(from_now=True)

    hmi.press()
    hmi.wait_idle(from_now=True)
    hmi.select(r"^☰$")
    hmi.wait_for(lambda s: s.side_pane_open, "Actions menu")
    hmi.select(r"^Attachments \(3\)\.\.\.$")
    hmi.wait_for(lambda _: any("e39-lineup.png" in t.text for t in hmi.items()), "3 photo attachments")
    hmi.wait_idle(from_now=True)
    hmi.shot("incoming-05-attachments-pane-3-photos")

    hmi.select(r"e39-lineup\.png")
    hmi.wait_for(lambda _: any(t.text == "Open..." for t in hmi.items()), "ActionRouter image actions")
    hmi.wait_idle(from_now=True)
    hmi.shot("incoming-06-actionrouter-image")

    hmi.select(r"^Open\.\.\.$")
    hmi.wait_for_screen("ImageViewerScreen", timeout_s=20)
    hmi.wait_idle(from_now=True)
    hmi.shot("incoming-07-image-viewer-opened")

    # 3. Multi-photo email: Picture Grid View + Slideshow via ActionRouter
    hmi.select(r"^Close$")
    hmi.wait_for_screen("MessageReaderScreen")
    hmi.wait_idle(from_now=True)
    # MessageReaderScreen re-enters in scroll mode; press once for toolbar, then open ☰
    hmi.press()
    hmi.wait_idle(from_now=True)
    hmi.select(r"^☰$")
    hmi.wait_for(lambda s: s.side_pane_open, "Multi-photo actions menu")
    hmi.wait_idle(from_now=True)
    hmi.expect_text(r"^View Pictures \(3\)\.\.\.$")
    hmi.expect_text(r"^Play Slideshow \(3\)\.\.\.$")
    hmi.shot("incoming-08-multiphoto-actions-menu")

    # Open Picture Grid View (PhotoCollectionGridScreen)
    hmi.select(r"^View Pictures \(3\)\.\.\.$")
    hmi.wait_for_screen("PhotoCollectionGridScreen", timeout_s=20)
    hmi.wait_for(lambda _: any("e39-lineup.png" in t.text for t in hmi.texts()), "3 photo tiles loaded")
    time.sleep(0.5)
    hmi.wait_idle(from_now=True)
    hmi.shot("incoming-09-photo-grid")

    # Open tile #2 (touring-parked.png) in paged-sequence ImageViewerScreen -> Prev/Next + 2/3 counter
    hmi.select(r"touring-parked\.png")
    hmi.wait_for_screen("ImageViewerScreen", timeout_s=20)
    hmi.wait_for(lambda _: any("2/3" in t.text for t in hmi.texts()), "Paged sequence 2/3")
    hmi.wait_idle(from_now=True)
    hmi.shot("incoming-10-grid-paged-viewer")

    # Back to grid -> launch Slideshow of all 3 email pictures in AutoSlideshowScreen!
    hmi.select(r"^Close$")
    hmi.wait_for_screen("PhotoCollectionGridScreen")
    hmi.wait_idle(from_now=True)
    hmi.select(r"Slideshow")
    hmi.wait_for_screen("AutoSlideshowScreen", timeout_s=20)
    time.sleep(0.8)
    hmi.wait_idle(from_now=True)
    hmi.shot("incoming-11-email-slideshow")
