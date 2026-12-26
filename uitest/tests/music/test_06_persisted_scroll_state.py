"""PersistedKnobStateHandle (#217):
- MusicLibraryScreen retains knob selection per LibraryLocation when drilling into an
  artist/album and going Back, and across Navigator push/pop to MusicPlayerScreen.
- MusicQueueScreen retains knob selection across visits to MusicPlayerScreen.
"""

import pytest


def _selected_item_text(hmi) -> str:
    selected = [t.text for t in hmi.items() if t.selected]
    assert len(selected) == 1, f"Expected 1 selected item, got {selected} (all={[t.text for t in hmi.items()]})"
    return selected[0]


@pytest.mark.fake_music
def test_music_library_and_queue_persist_knob_state_across_navigation(hmi):
    # 1. Open MusicLibraryScreen -> drill into Artists -> drill into Kraftwerk (non-first artist)
    hmi.go("MusicPlayerScreen")
    hmi.select(r"^Library$")
    hmi.wait_for_screen("MusicLibraryScreen")

    hmi.select(r"^Artists$")
    hmi.wait_for(lambda _: any(t.text == "Kraftwerk" for t in hmi.texts()), "Artists list")
    hmi.select(r"^Kraftwerk$")
    hmi.wait_for(lambda _: any(t.text == "Autobahn" for t in hmi.texts()), "Kraftwerk albums")

    # 2. Go Back from Kraftwerk -> Artists: Kraftwerk MUST still be highlighted!
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "ARTISTS" for t in hmi.texts()), "back to Artists")
    hmi.wait_idle(from_now=True)
    assert _selected_item_text(hmi) == "Kraftwerk", (
        f"Expected Kraftwerk to remain highlighted after Back, got {_selected_item_text(hmi)!r}"
    )

    # 3. Go Back from Artists -> Root -> MusicPlayerScreen, then re-open Library:
    #    Root should remember "Artists" (wait: we clicked Back on Artists, so Artists saved "Back",
    #    let's first re-highlight Kraftwerk via turning, then check Root remembers Artists!).
    #    First go Back from Artists -> Root and verify "Artists" is still highlighted on Root.
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "MUSIC LIBRARY" for t in hmi.texts()), "back to Root")
    hmi.wait_idle(from_now=True)
    assert _selected_item_text(hmi) == "Artists", (
        f"Expected Artists to remain highlighted on Root, got {_selected_item_text(hmi)!r}"
    )

    # Highlight "Folders" on Root without clicking, leave via Back -> MusicPlayerScreen -> re-enter Library
    hmi.select(r"^Folders$")
    hmi.wait_for(lambda _: any(t.text == "[DIR] USB" for t in hmi.texts()), "Folders")
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "MUSIC LIBRARY" for t in hmi.texts()), "back to Root")
    hmi.wait_idle(from_now=True)
    assert _selected_item_text(hmi) == "Folders"

    # 4. Also verify MusicQueueScreen persists selection across leaving to MusicPlayerScreen and returning.
    hmi.go("MusicPlayerScreen")
    hmi.select(r"^Queue")
    hmi.wait_for_screen("MusicQueueScreen")
    queue_items = [t.text for t in hmi.items()]
    track_items = [t for t in queue_items if t.startswith("2.") or t.startswith("> 2.")]
    assert track_items, f"Expected at least 2 queue items, got {queue_items}"
    target_track = track_items[0]

    # Select track 2 -> opens Track Actions side pane -> close side pane -> leave via navigator -> return
    hmi.select(r"2\.")
    hmi.wait_for(lambda _: any("Play Now" in t.text for t in hmi.texts()), "track actions pane")
    hmi.select(r"^Cancel$")
    hmi.wait_idle(from_now=True)
    assert _selected_item_text(hmi) == target_track

    # Navigate away to MusicPlayerScreen and come back to MusicQueueScreen -> track 2 still highlighted!
    hmi.go("MusicPlayerScreen")
    hmi.select(r"^Queue")
    hmi.wait_for_screen("MusicQueueScreen")
    hmi.wait_idle(from_now=True)
    assert _selected_item_text(hmi) == target_track, (
        f"Expected {target_track!r} to remain highlighted on MusicQueueScreen, got {_selected_item_text(hmi)!r}"
    )
