"""MusicLibraryScreen Search & A-Z alphabet jump toolbar (#215):
- Verifies A-Z toolbar button on Artists & Albums jumps knob selection directly to the chosen letter.
- Verifies Search... toolbar button filters Artists via HMI keyboard (rotary on E39, physical keyboard
  on CardputerZero), updates header with active query/count, and Clear restores the full list.
- Captures screenshots on both E39 (400x234) and CardputerZero (320x170).
"""

import pytest


def _selected_item_text(hmi) -> str:
    selected = [t.text for t in hmi.items() if t.selected]
    assert len(selected) == 1, f"Expected 1 selected item, got {selected}"
    return selected[0]


def _exercise_library_search_and_az(hmi, suffix: str):
    hmi.go("MusicPlayerScreen")
    hmi.select(r"^Library$")
    hmi.wait_for_screen("MusicLibraryScreen")

    # 1. Artists -> A-Z jump to K (Kraftwerk)
    hmi.select(r"^Artists$")
    hmi.wait_for(lambda _: any(t.text == "Kraftwerk" for t in hmi.texts()), "Artists list")
    hmi.expect_text(r"^Search\.\.\.$")
    hmi.expect_text(r"^A-Z$")

    hmi.select(r"^A-Z$")
    hmi.wait_for(lambda _: any(t.text.startswith("K (") for t in hmi.texts()), "A-Z side pane")
    hmi.shot(f"music-library-az-pane-{suffix}")

    hmi.select(r"^K \(")
    hmi.wait_for(lambda _: any("ARTISTS · K+" in t.text for t in hmi.texts()), "jumped Artists header")
    hmi.wait_idle(from_now=True)
    # ContactsScreen-style A-Z jump: list starts directly at K (Kraftwerk), hiding earlier letters.
    jumped_items = [t.text for t in hmi.items()]
    assert "Kraftwerk" in jumped_items, jumped_items
    assert "Daft Punk" not in jumped_items, jumped_items
    hmi.shot(f"music-library-after-az-{suffix}")

    # Jump back to top via A-Z -> Back to Top
    hmi.select(r"^A-Z$")
    hmi.wait_for(lambda _: any(t.text == "Back to Top" for t in hmi.items()), "A-Z Back to Top")
    hmi.select(r"^Back to Top$")
    hmi.wait_for(lambda _: any(t.text == "Daft Punk" for t in hmi.items()), "full Artists list restored")
    hmi.wait_idle(from_now=True)

    # 2. Search... -> filter for "daft" -> verify only Daft Punk matches -> Clear restores full list
    hmi.select(r"^Search\.\.\.$")
    hmi.wait_idle(from_now=True)
    if hmi.state().machine_type == "CARDPUTER_ZERO":
        for ch in ("D", "A", "F", "T"):
            hmi.send_hardware_key(ch, wait_for_idle=False)
        hmi.send_hardware_key("ENTER")
    else:
        hmi.type_text("daft")
    hmi.wait_for(lambda _: any('ARTISTS: "DAFT" (1)' in t.text for t in hmi.texts()), "filtered Artists header")
    hmi.wait_idle(from_now=True)
    item_texts = [t.text for t in hmi.items()]
    assert "Daft Punk" in item_texts, item_texts
    assert "Kraftwerk" not in item_texts, item_texts
    assert "Clear" in item_texts, item_texts
    hmi.shot(f"music-library-search-filtered-{suffix}")

    # Clear filter -> full Artists list restored
    hmi.select(r"^Clear$")
    hmi.wait_for(lambda _: any(t.text == "Kraftwerk" for t in hmi.texts()), "restored Artists list")
    hmi.wait_idle(from_now=True)
    assert any(t.text == "A-Z" for t in hmi.items())

    # 3. Verify All Albums also exposes Search... & A-Z jump
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "MUSIC LIBRARY" for t in hmi.texts()), "back to root")
    hmi.select(r"^Albums$")
    hmi.wait_for(lambda _: any(t.text == "Autobahn" for t in hmi.texts()), "All Albums list")
    hmi.expect_text(r"^Search\.\.\.$")
    hmi.expect_text(r"^A-Z$")

    # 4. Root-level Search across artists, albums, and tracks via MPD `search any`
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "MUSIC LIBRARY" for t in hmi.texts()), "back to root for search")
    hmi.expect_text(r"^Search\.\.\.$")
    hmi.select(r"^Search\.\.\.$")
    hmi.wait_idle(from_now=True)
    if hmi.state().machine_type == "CARDPUTER_ZERO":
        for ch in ("A", "U", "T", "O"):
            hmi.send_hardware_key(ch, wait_for_idle=False)
        hmi.send_hardware_key("ENTER")
    else:
        hmi.type_text("auto")
    hmi.wait_for(lambda _: any('SEARCH: "AUTO"' in t.text for t in hmi.texts()), "Root search results header")
    hmi.wait_idle(from_now=True)
    root_search_items = [t.text for t in hmi.items()]
    assert "[Album] Autobahn" in root_search_items, root_search_items
    assert "Play All" in root_search_items, root_search_items
    hmi.shot(f"music-library-root-search-{suffix}")
    hmi.select(r"^Back$")
    hmi.wait_for(lambda _: any(t.text == "MUSIC LIBRARY" for t in hmi.texts()), "back to root after search")


@pytest.mark.fake_music
def test_library_search_and_az_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_library_search_and_az(hmi, suffix="e39-400x234")


@pytest.mark.fake_music
def test_library_search_and_az_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_library_search_and_az(hmi, suffix="cardputer-320x170")
