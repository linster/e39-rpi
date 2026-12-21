"""Automatic photo-frame / screensaver slideshow mode (#200):
- Exercises SlideShowAppHomeScreen -> AutoSlideshowSettingsScreen (persistent folder,
  trigger mode, overlays, keep-screen-awake) -> AutoSlideshowScreen:
  1. Graceful empty / missing folder fallback UI ("Photo Frame — Waiting for Media").
  2. Live recursive photo-frame playback with vivid PNG slides, Clock/Date + Weather +
     Filename corner overlays, knob next/prev stepping, and photo-frame controls toolbar.
- Verified at E39 (400x234) and CardputerZero (320x170).
"""

import os
import shutil
import struct
import zlib

import pytest


def _write_gradient_png(path: str, width: int, height: int, rgb_top, rgb_bottom):
    """Writes a valid RGB PNG gradient image with zero external dependencies."""
    def chunk(tag: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    raw_rows = bytearray()
    for y in range(height):
        raw_rows.append(0)  # filter byte None
        t = y / max(1, height - 1)
        r = int(rgb_top[0] * (1 - t) + rgb_bottom[0] * t)
        g = int(rgb_top[1] * (1 - t) + rgb_bottom[1] * t)
        b = int(rgb_top[2] * (1 - t) + rgb_bottom[2] * t)
        raw_rows.extend(bytes([r, g, b]) * width)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(bytes(raw_rows), 6))
        + chunk(b"IEND", b"")
    )
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def _send_hw_text(hmi, text: str):
    for ch in text:
        if ch == " ":
            hmi.send_hardware_key("SPACE", wait_for_idle=False)
        elif ch.isalpha() and ch.isupper():
            hmi.set_fake_keyboard_modifiers(shift_active=True)
            hmi.send_hardware_key(ch.upper(), wait_for_idle=False)
            hmi.set_fake_keyboard_modifiers(shift_active=False)
        else:
            hmi.send_hardware_key(ch.upper() if ch.isalpha() else ch, wait_for_idle=False)
    hmi.send_hardware_key("ENTER")


def _clear_and_enter_text(hmi, existing_len: int, text: str):
    if hmi.state().machine_type == "CARDPUTER_ZERO":
        for _ in range(existing_len):
            hmi.send_hardware_key("BACKSPACE", wait_for_idle=False)
        _send_hw_text(hmi, text)
    else:
        if existing_len > 0:
            hmi.clear_text(existing_len)
        hmi.type_text(text)
    hmi.wait_idle(from_now=True)


def _exercise_auto_slideshow(hmi, suffix: str):
    media_root = "/tmp/opencode/ss200"
    shutil.rmtree(media_root, ignore_errors=True)
    os.makedirs(media_root, exist_ok=True)
    try:
        # 1. Start at SlideShowAppHomeScreen -> open Auto-Slideshow Settings
        hmi.go("SlideShowAppHomeScreen")
        hmi.wait_for_screen("SlideShowAppHomeScreen")
        hmi.wait_idle(from_now=True)
        hmi.shot(f"slideshow-home-{suffix}")

        hmi.select(r"^Auto-Slideshow Settings")
        hmi.wait_for_screen("AutoSlideshowSettingsScreen")
        hmi.wait_idle(from_now=True)

        # Configure Trigger Mode -> Idle screensaver & enable Filename overlay
        hmi.select(r"^Trigger mode")
        hmi.wait_for(lambda s: s.side_pane_open, "trigger mode pane")
        hmi.select(r"Idle screensaver")
        hmi.wait_idle(from_now=True)

        hmi.select(r"^Filename overlay")
        hmi.wait_idle(from_now=True)

        # Point folder to our empty scratch dir first -> verify graceful fallback screen!
        hmi.select(r"^Folders")
        hmi.wait_for(lambda s: s.side_pane_open, "folders pane")
        hmi.select(r"^Enter Folder Path")
        hmi.wait_for(lambda s: s.keyboard_open, "folder path keyboard")
        _clear_and_enter_text(hmi, len("/home/hmi/media"), media_root)
        hmi.shot(f"slideshow-settings-{suffix}")

        # Launch Photo Frame with empty folder -> shows graceful Waiting for Media screen
        hmi.select(r"^Start Photo Frame Now$")
        hmi.wait_for_screen("AutoSlideshowScreen")
        hmi.wait_idle(from_now=True)
        empty_texts = [n.text for n in hmi.texts()]
        assert any("No matching media files found" in t for t in empty_texts), empty_texts
        hmi.shot(f"slideshow-empty-fallback-{suffix}")

        # 2. Populate root + nested subdirectory with real PNG images -> press Rescan Now!
        _write_gradient_png(
            os.path.join(media_root, "01-alpine-sunset.png"),
            320,
            180,
            (25, 45, 110),
            (235, 120, 45),
        )
        _write_gradient_png(
            os.path.join(media_root, "trip", "02-emerald-lake.png"),
            320,
            180,
            (15, 75, 95),
            (55, 185, 130),
        )

        hmi.select(r"^Rescan Now$")
        hmi.wait_idle(from_now=True)
        frame_texts = [n.text for n in hmi.texts()]
        assert any("01-alpine-sunset.png" in t or "02-emerald-lake.png" in t for t in frame_texts), frame_texts
        assert any("Ottawa" in t for t in frame_texts), frame_texts
        hmi.shot(f"slideshow-photo-frame-{suffix}")

        # Step to next photo via knob turn, then press knob to reveal photo-frame controls toolbar
        hmi.right()
        hmi.wait_idle(from_now=True)
        hmi.press()
        hmi.wait_idle(from_now=True)
        ctrl_texts = [n.text for n in hmi.texts()]
        assert any(t == "Pause" for t in ctrl_texts), ctrl_texts
        assert any(t == "Exit" for t in ctrl_texts), ctrl_texts
        hmi.shot(f"slideshow-controls-{suffix}")

        # Exit photo frame cleanly back to settings
        hmi.select(r"^Exit$")
        hmi.wait_for_screen("AutoSlideshowSettingsScreen")
        hmi.wait_idle(from_now=True)
    finally:
        shutil.rmtree(media_root, ignore_errors=True)


def test_auto_slideshow_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_auto_slideshow(hmi, suffix="e39-400x234")


def test_auto_slideshow_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_auto_slideshow(hmi, suffix="cardputer-320x170")
