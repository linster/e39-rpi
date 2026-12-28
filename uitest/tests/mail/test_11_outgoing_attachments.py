"""Outgoing email attachments — all entry points (#242):
1. Inside MailComposeScreen: Attachments -> Add File... -> FileManagerScreen picker -> attached & sent.
2. From FileManagerScreen: FileSidebar -> Attach to Email... -> MailComposeScreen pre-attached.
3. From FileManagerScreen with an active draft: Attach to Email... -> Add to Current Draft vs Start New Draft -> 2 attachments.
4. From MessageReaderScreen: re-attaching a received email attachment via ActionRouter -> Attach to Email....
"""

import os
import pytest


def _skip_oobe_if_needed(hmi):
    if hmi.state().screen == "OobeWelcomeScreen":
        hmi.select(r"Skip setup")
        hmi.wait_for_screen("BMWMainMenu")


def _select_in_file_manager(hmi, pattern: str):
    """FileManagerScreen can open before its initial knob highlight lands on a visible item."""
    for _ in range(10):
        if any(t.selected for t in hmi.items()):
            break
        hmi.right(1)
        hmi.wait_idle(from_now=True)
    hmi.select(pattern)


@pytest.mark.fake_mail
def test_outgoing_email_attachments_all_ways(hmi, target):
    _skip_oobe_if_needed(hmi)
    files_dir = getattr(target, "files_dir", None)
    if not files_dir:
        pytest.skip("local target only (uses isolated FileManager scratch folder)")

    # Create clean sample files in LocalTarget's isolated FileManager folder.
    notes_file = os.path.join(files_dir, "trip-notes.txt")
    with open(notes_file, "w") as f:
        f.write("Banff -> Jasper route notes.\nStop at Lake Louise.\n")
    flyer_file = os.path.join(files_dir, "car-meet.pdf")
    with open(flyer_file, "wb") as f:
        f.write(b"%PDF-1.4\n%sample\n%%EOF\n")

    # --- WAY 1: From inside MailComposeScreen -> Attachments -> Add File... ---
    hmi.go("MailScreen")
    hmi.select(r"^✉ New Message$")
    hmi.wait_for_screen("MailComposeScreen")
    hmi.wait_idle(from_now=True)

    # Pick recipient so we can send at the end of Way 1
    hmi.select(r"^TO, Add")
    hmi.wait_for(lambda s: s.side_pane_open, "recipients pane")
    hmi.select(r"^Add from Contacts\.\.\.$")
    hmi.wait_for_screen("ContactPickerScreen")
    hmi.select(r"^Anna Kowalski, anna@example\.com · Recent")
    hmi.wait_for_screen("MailComposeScreen")

    # Open Attachments row -> Add File...
    hmi.select(r"^ATTACHMENTS, Add file")
    hmi.wait_for(lambda s: s.side_pane_open, "compose attachments pane")
    hmi.wait_idle(from_now=True)
    hmi.expect_text(r"^Add File\.\.\.$")
    hmi.shot("outgoing-01-compose-attachments-pane")

    hmi.select(r"^Add File\.\.\.$")
    hmi.wait_for_screen("FileManagerScreen")
    hmi.wait_for(lambda _: any("trip-notes.txt" in t.text for t in hmi.items()), "FileManager picker files")
    hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-02-filemanager-picker")

    _select_in_file_manager(hmi, r"trip-notes\.txt")
    hmi.wait_for(lambda s: s.side_pane_open, "FileSidebar in SELECT_FILE mode")
    hmi.select(r"^Select this file$")
    hmi.wait_for_screen("MailComposeScreen")
    hmi.wait_for(lambda _: any("trip-notes.txt" in t.text for t in hmi.texts()), "attached file shown on compose")
    # Scroll down so ATTACHMENTS (1) row is clearly highlighted in the screenshot
    while not (hmi.selected() or "").startswith("ATTACHMENTS (1)"):
        hmi.right(1)
        hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-03-compose-with-1-attachment")

    # Send the email with attachment!
    hmi.select(r"^Send$")
    hmi.wait_for_screen("MailScreen")
    hmi.wait_for_notification(r"^Mail sent$")

    # --- WAY 2: From FileManagerScreen (ActionRouter -> Attach to Email...) ---
    hmi.go("FileManagerScreen")
    hmi.wait_for(lambda _: any("car-meet.pdf" in t.text for t in hmi.items()), "FileManager browse")
    _select_in_file_manager(hmi, r"car-meet\.pdf")
    hmi.wait_for(lambda s: s.side_pane_open, "FileSidebar")
    hmi.wait_for(lambda _: any(t.text == "Attach to Email..." for t in hmi.items()), "Attach to Email action")
    hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-04-filemanager-attach-to-email")

    hmi.select(r"^Attach to Email\.\.\.$")
    hmi.wait_for_screen("MailComposeScreen", timeout_s=20)
    hmi.wait_for(lambda _: any("car-meet.pdf" in t.text for t in hmi.texts()), "car-meet.pdf attached in new draft")
    while not (hmi.selected() or "").startswith("ATTACHMENTS (1)"):
        hmi.right(1)
        hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-05-compose-from-filemanager")

    # --- WAY 3: Attach a 2nd file while draft is ALREADY open -> Add to Draft prompt ---
    hmi.go("FileManagerScreen")
    hmi.wait_for(lambda _: any("trip-notes.txt" in t.text for t in hmi.items()), "FileManager browse 2")
    _select_in_file_manager(hmi, r"trip-notes\.txt")
    hmi.wait_for(lambda s: s.side_pane_open, "FileSidebar 2")
    hmi.select(r"^Attach to Email\.\.\.$")
    hmi.wait_for(lambda _: any(t.text == "Add to Draft" for t in hmi.items()), "Existing draft prompt")
    hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-06-add-to-current-draft-prompt")

    hmi.select(r"^Add to Draft$")
    hmi.wait_for_screen("MailComposeScreen", timeout_s=20)
    hmi.wait_for(lambda _: any("2 files" in t.text for t in hmi.texts()), "2 files attached")
    while not (hmi.selected() or "").startswith("ATTACHMENTS (2)"):
        hmi.right(1)
        hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-07-compose-with-2-attachments")

    # Also open the Attachments (2) side pane showing remove buttons
    hmi.select(r"^ATTACHMENTS \(2\), ")
    hmi.wait_for(lambda _: any("✕ car-meet.pdf" in t.text for t in hmi.items()), "remove attachment options")
    hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-08-compose-manage-2-attachments")
    hmi.select(r"^Go Back$")
    hmi.wait_for(lambda s: not s.side_pane_open, "closed attachments pane")

    # --- WAY 4: Re-attach a received email attachment via MessageReaderScreen -> ActionRouter ---
    hmi.go("MailScreen")
    hmi.wait_for(lambda _: any("Inbox" in t.text for t in hmi.items()), "Inbox")
    hmi.select(r"Inbox")
    hmi.wait_for_screen("MessageListScreen")
    hmi.select(r"Insurance documents")
    hmi.wait_for_screen("MessageReaderScreen")
    hmi.wait_for(lambda _: any("policy.pdf" in t.text for t in hmi.texts()), "Insurance documents body")
    hmi.press()
    hmi.wait_idle(from_now=True)
    hmi.select(r"^☰$")
    hmi.wait_for(lambda s: s.side_pane_open, "reader actions")
    hmi.select(r"^Attachments \(1\)\.\.\.$")
    hmi.wait_for(lambda _: any("policy.pdf" in t.text for t in hmi.items()), "reader attachments")
    hmi.select(r"policy\.pdf")
    hmi.wait_for(lambda _: any(t.text == "Attach to Email..." for t in hmi.items()), "Attach to Email on received attachment")
    hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-09-reattach-received-attachment")

    hmi.select(r"^Attach to Email\.\.\.$")
    hmi.wait_for(lambda _: any(t.text == "New Draft" for t in hmi.items()), "Draft prompt for received attachment")
    hmi.select(r"^New Draft$")
    hmi.wait_for_screen("MailComposeScreen", timeout_s=20)
    hmi.wait_for(lambda _: any("policy.pdf" in t.text for t in hmi.texts()), "policy.pdf attached to new draft")
    while not (hmi.selected() or "").startswith("ATTACHMENTS (1)"):
        hmi.right(1)
        hmi.wait_idle(from_now=True)
    hmi.shot("outgoing-10-compose-with-reattached-pdf")
