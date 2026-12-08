"""Shared helpers for music player UI tests."""

import re

from e39ui.hmi import HmiError


def select_described(hmi, pattern, press=True):
    """Moves the knob to the clickable item whose contentDescription matches `pattern`, then presses."""
    def find():
        items = hmi.items()
        target = next((i for i, t in enumerate(items) if t.description and re.search(pattern, t.description, re.I)), None)
        if target is None:
            descs = [t.description or t.text for t in items]
            raise HmiError(f"No clickable item with description matching {pattern!r} on {hmi.state().screen}; items: {descs}")
        current = next((i for i, t in enumerate(items) if t.selected), None)
        if current is None:
            raise HmiError(f"No item highlighted on {hmi.state().screen}")
        return items, target, current

    items, target, current = find()
    steps = 0
    while current != target:
        if steps > len(items) + 2:
            raise HmiError(f"Couldn't reach description {pattern!r}")
        delta = target - current
        if abs(delta) > len(items) / 2:
            delta = delta - len(items) if delta > 0 else delta + len(items)
        hmi.right() if delta > 0 else hmi.left()
        steps += 1
        items, target, current = find()
    return hmi.press() if press else hmi.state()
