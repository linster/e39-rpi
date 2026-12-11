"""Reusable knob-driven ReorderableListScreen widget (#172):
- Renders scrollable list on both E39 (400x234) and CardputerZero (320x170).
- Picking up an item enters move mode, badges the picked item '[Moving]',
  hides redundant adjacent no-op '↳ Place here' slots, and moves the item cleanly
  to top or bottom using only rotary knob / select interactions.
- Selecting 'Cancel Move' exits move mode without changing item order.
"""

import pytest


def _visible_labels(hmi):
    return [node.text for node in hmi.texts()]


def test_reorderable_list_move_cancel_and_scrolling(hmi):
    machine_tag = "320x170" if hmi.state().machine_type == "CARDPUTER_ZERO" else "400x234"

    hmi.go("ReorderableListTestScreen")
    hmi.wait_for(lambda state: state.screen == "ReorderableListTestScreen", "ReorderableListTestScreen open")
    hmi.wait_idle(from_now=True)

    initial_texts = _visible_labels(hmi)
    assert any("REORDERABLE LIST TEST" in text.upper() for text in initial_texts), initial_texts
    assert any("Alpha" == text for text in initial_texts), initial_texts
    hmi.shot(f"reorder-browse-{machine_tag}")

    # 1. Pick up 'Alpha' (first item) -> enters move mode; redundant top slots hidden.
    hmi.select(r"^Alpha$")
    hmi.wait_for(
        lambda state: any("(MOVING)" in text.upper() for text in _visible_labels(hmi)),
        "move mode header active",
    )
    hmi.wait_idle(from_now=True)
    moving_texts = _visible_labels(hmi)
    assert any("Cancel Move" == text for text in moving_texts), moving_texts
    alpha_idx = next(idx for idx, text in enumerate(moving_texts) if "[Moving]" in text and "Alpha" in text)
    # Because Alpha is index 0, '↳ Place here' must NOT appear immediately before or after Alpha.
    assert moving_texts[alpha_idx - 1] != "↳ Place here", moving_texts
    assert moving_texts[alpha_idx + 1] != "↳ Place here", moving_texts
    hmi.shot(f"reorder-moving-alpha-{machine_tag}")

    # 2. Cancel Move -> exits move mode with Alpha still first.
    hmi.select(r"^Cancel Move$")
    hmi.wait_for(
        lambda state: not any("(MOVING)" in text.upper() for text in _visible_labels(hmi)),
        "move mode exited after cancel",
    )
    hmi.wait_idle(from_now=True)
    after_cancel = _visible_labels(hmi)
    assert after_cancel.index("Alpha") < after_cancel.index("Bravo"), after_cancel

    # 3. Pick up 'Charlie' (index 2) and place it at the top (first '↳ Place here' slot, above Alpha).
    hmi.select(r"^Charlie$")
    hmi.wait_for(
        lambda state: any("(MOVING)" in text.upper() for text in _visible_labels(hmi)),
        "move mode active for Charlie",
    )
    hmi.wait_idle(from_now=True)
    hmi.select(r"^↳ Place here$")
    hmi.wait_for(
        lambda state: not any("(MOVING)" in text.upper() for text in _visible_labels(hmi)),
        "move completed",
    )
    hmi.wait_idle(from_now=True)
    reordered = _visible_labels(hmi)
    assert reordered.index("Charlie") < reordered.index("Alpha"), reordered
    assert reordered.index("Alpha") < reordered.index("Bravo"), reordered
    hmi.shot(f"reorder-after-move-{machine_tag}")


def test_multi_city_editor_screen_reorders_cities(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("MultiCityListEditorScreen smoke test runs on default E39")

    hmi.go("MultiCityListEditorScreen")
    hmi.wait_for(lambda state: state.screen == "MultiCityListEditorScreen", "MultiCityListEditorScreen open")
    hmi.wait_idle(from_now=True)

    texts = _visible_labels(hmi)
    assert any("Ottawa" in text for text in texts), texts
    assert any("Calgary" in text for text in texts), texts
    assert any("Edmonton" in text for text in texts), texts

    # Pick up Edmonton (last city) -> move to top above Ottawa.
    hmi.select(r"Edmonton")
    hmi.wait_for(
        lambda state: any("(MOVING)" in text.upper() for text in _visible_labels(hmi)),
        "move mode active on MultiCityListEditorScreen",
    )
    hmi.wait_idle(from_now=True)
    hmi.select(r"^↳ Place here$")
    hmi.wait_for(
        lambda state: not any("(MOVING)" in text.upper() for text in _visible_labels(hmi)),
        "Edmonton placed at top",
    )
    hmi.wait_idle(from_now=True)
    after_move = _visible_labels(hmi)
    edmonton_pos = next(idx for idx, text in enumerate(after_move) if "Edmonton" in text)
    ottawa_pos = next(idx for idx, text in enumerate(after_move) if "Ottawa" in text)
    assert edmonton_pos < ottawa_pos, after_move
    hmi.shot("multi-city-reordered-400x234")
