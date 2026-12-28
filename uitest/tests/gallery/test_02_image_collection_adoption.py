"""ActionSubject.ImageCollection adoption across File Manager, Immich, and Photo Booth (#255).

Exercises:
1. File Manager FolderSidebar on a photo folder -> View Pictures (3)... -> PhotoCollectionGridScreen
   -> Play Slideshow -> AutoSlideshowScreen (lazy playback + knob turn to 2 / 3).
2. Immich Album -> Menu -> Play Slideshow (4)... -> AutoSlideshowScreen (lazy playback from
   FakeImmichClient + knob turn to 2 / 4).
3. Photo Booth -> capture 2 photos -> Options menu (View Pictures (2)... / Play Slideshow (2)...)
   -> Gallery -> PhotoCollectionGridScreen.
"""

import os
import struct
import time
import zlib


def _write_png(path: str, rgb: tuple[int, int, int], width: int = 320, height: int = 200):
    """Write a crisp solid-with-border RGB PNG using only Python stdlib (zlib + struct)."""
    r, g, b = rgb
    raw = bytearray()
    for y in range(height):
        raw.append(0)  # filter byte
        border_y = y < 12 or y >= height - 12
        stripe = (height // 2 - 18) <= y <= (height // 2 + 18)
        for x in range(width):
            border_x = x < 12 or x >= width - 12
            if border_x or border_y:
                raw.extend((235, 240, 245))
            elif stripe and (width // 6 <= x <= width - width // 6):
                raw.extend((min(255, r + 55), min(255, g + 55), min(255, b + 55)))
            else:
                raw.extend((r, g, b))

    def chunk(tag: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(bytes(raw), level=6))
        + chunk(b"IEND", b"")
    )
    with open(path, "wb") as f:
        f.write(png)


def _skip_oobe_if_needed(hmi):
    if hmi.state().screen.startswith("Oobe"):
        hmi.go("BMWMainMenu")
        hmi.wait_idle(from_now=True)


def test_image_collection_file_manager_immich_and_photobooth(hmi, target):
    _skip_oobe_if_needed(hmi)

    # 1. File Manager: FolderSidebar on an isolated photo folder -> Grid -> Lazy Slideshow
    photo_dir = os.path.join(target.files_dir, "RoadTripPhotos")
    os.makedirs(photo_dir, exist_ok=True)
    _write_png(os.path.join(photo_dir, "01-alps.png"), (28, 72, 132))
    _write_png(os.path.join(photo_dir, "02-banff.png"), (26, 108, 74))
    _write_png(os.path.join(photo_dir, "03-regina.png"), (120, 44, 68))

    hmi.go("FileManagerScreen")
    hmi.wait_for(lambda _: any("RoadTripPhotos" in t.text for t in hmi.items()), "RoadTripPhotos folder visible")
    hmi.wait_idle(from_now=True)
    if not any(t.selected for t in hmi.items()):
        hmi.right(1)
        hmi.wait_idle(from_now=True)
    hmi.select(r"RoadTripPhotos")
    hmi.wait_for(lambda s: s.side_pane_open, "FolderSidebar opened for RoadTripPhotos")
    hmi.wait_idle(from_now=True)
    hmi.expect_text(r"^View Pictures \(3\)\.\.\.$")
    hmi.expect_text(r"^Play Slideshow \(3\)\.\.\.$")
    hmi.shot("fm-01-folder-sidebar-actions")

    hmi.select(r"^View Pictures \(3\)\.\.\.$")
    hmi.wait_for_screen("PhotoCollectionGridScreen", timeout_s=15)
    hmi.wait_for(lambda _: any("01-alps.png" in t.text for t in hmi.texts()), "3 folder photo tiles")
    time.sleep(0.4)
    hmi.wait_idle(from_now=True)
    hmi.shot("fm-02-folder-photo-grid")

    hmi.select(r"Slideshow")
    hmi.wait_for_screen("AutoSlideshowScreen", timeout_s=15)
    hmi.wait_for(lambda _: any("1 / 3" in t.text for t in hmi.texts()), "Folder slideshow slide 1 / 3")
    time.sleep(0.4)
    hmi.wait_idle(from_now=True)
    hmi.shot("fm-03-folder-slideshow-slide1")

    # Turn knob right -> steps lazily to 2 / 3
    hmi.right(1)
    hmi.wait_for(lambda _: any("2 / 3" in t.text for t in hmi.texts()), "Folder slideshow stepped to 2 / 3")
    time.sleep(0.4)
    hmi.wait_idle(from_now=True)
    hmi.shot("fm-04-folder-slideshow-slide2")

    # 2. Immich: Album -> Menu -> Play Slideshow (4)... -> AutoSlideshowScreen (lazy playback)
    hmi.go("SnootPhoneMainMenu")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Immich$")
    hmi.wait_for_screen("ImmichClientHomeScreen")
    hmi.wait_for(lambda _: any("Albums (3)" in t.text for t in hmi.items()), "Immich albums ready")
    hmi.select(r"^Albums \(3\)$")
    hmi.wait_for_screen("ImmichAlbumsScreen")
    hmi.wait_for(lambda _: any("Banff" in t.text for t in hmi.items()), "Banff album listed")
    hmi.select(r"Banff")
    hmi.wait_for_screen("ImmichPhotoGridScreen")
    hmi.wait_for(lambda _: any("4 photo" in t.text for t in hmi.texts()), "Banff 4 photos loaded")
    hmi.select(r"^Menu$")
    hmi.wait_for(lambda s: s.side_pane_open, "Immich Grid menu opened")
    hmi.wait_idle(from_now=True)
    # Banff album has 3 images + 1 video -> slideshow filters to the 3 images cleanly
    hmi.expect_text(r"^Play Slideshow \(3\)\.\.\.$")
    hmi.shot("immich-05-album-menu-slideshow")

    hmi.select(r"^Play Slideshow \(3\)\.\.\.$")
    hmi.wait_for_screen("AutoSlideshowScreen", timeout_s=15)
    hmi.wait_for(lambda _: any("1 / 3" in t.text for t in hmi.texts()), "Immich slideshow slide 1 / 3")
    time.sleep(0.5)
    hmi.wait_idle(from_now=True)
    hmi.shot("immich-06-album-slideshow-slide1")

    hmi.right(1)
    hmi.wait_for(lambda _: any("2 / 3" in t.text for t in hmi.texts()), "Immich slideshow stepped to 2 / 3")
    time.sleep(0.5)
    hmi.wait_idle(from_now=True)
    hmi.shot("immich-07-album-slideshow-slide2")

    # 3. Photo Booth: Capture 2 shots -> Options shows View Pictures (2)... & Play Slideshow (2)... -> Gallery Grid
    hmi.go("SnootPhoneMainMenu")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Photo Booth$")
    hmi.wait_for_screen("PhotoBoothScreen")
    hmi.wait_for(lambda _: any("Simulated Cardputer Cam" in t.text for t in hmi.texts()), "PhotoBooth live viewfinder")
    for _ in range(2):
        hmi.select(r"^Snap")
        hmi.wait_for(lambda _: any(t.text == "Keep" for t in hmi.items()), "Post-capture review")
        hmi.select(r"^Keep$")
        hmi.wait_for(lambda _: any(t.text.startswith("Snap") for t in hmi.items()), "Back to live viewfinder")
        time.sleep(1.1)  # distinct second timestamp

    hmi.select(r"^(Opts|Options)$")
    hmi.wait_for(lambda s: s.side_pane_open, "Photo Booth Options side pane")
    hmi.wait_idle(from_now=True)
    hmi.expect_text(r"^View Pictures \(2\)\.\.\.$")
    hmi.expect_text(r"^Play Slideshow \(2\)\.\.\.$")
    hmi.shot("photobooth-08-options-collection-actions")

    hmi.select(r"^View Pictures \(2\)\.\.\.$")
    hmi.wait_for_screen("PhotoCollectionGridScreen", timeout_s=15)
    hmi.wait_for(lambda _: any("IMG_" in t.text for t in hmi.texts()), "Photo Booth captures in grid")
    time.sleep(0.4)
    hmi.wait_idle(from_now=True)
    hmi.shot("photobooth-09-captures-grid")

    # 4. Storage & Caches settings: verify Immich slideshow populated e39CacheFolder/immich,
    #    seed matrix/mail cache entries, inspect sizes, confirm Clear All, verify 0 B + disk empty.
    immich_cache = os.path.join(target.cache_dir, "immich", "slideshow")
    assert os.path.isdir(immich_cache) and len(os.listdir(immich_cache)) >= 2, (
        f"Expected Immich slideshow files in {immich_cache}, got {os.listdir(immich_cache) if os.path.isdir(immich_cache) else 'missing'}"
    )
    os.makedirs(os.path.join(target.cache_dir, "matrix", "card-images"), exist_ok=True)
    with open(os.path.join(target.cache_dir, "matrix", "card-images", "sample.png"), "wb") as f:
        f.write(b"\x89PNG" + b"0" * 4092)
    os.makedirs(os.path.join(target.cache_dir, "mail", "attachments", "msg1"), exist_ok=True)
    with open(os.path.join(target.cache_dir, "mail", "attachments", "msg1", "policy.pdf"), "wb") as f:
        f.write(b"%PDF-1.4" + b"0" * 2040)

    hmi.go("SettingsRootMenu")
    hmi.wait_for(lambda _: any("Storage & Caches" in t.text for t in hmi.items()), "Storage & Caches in Settings")
    hmi.select(r"^Storage & Caches$")
    hmi.wait_for_screen("CacheSettingsScreen")
    hmi.wait_for(lambda _: any("Clear Immich Cache" in t.text for t in hmi.items()), "Cache buckets loaded")
    hmi.wait_idle(from_now=True)
    hmi.expect_text(r"Clear Matrix & Newsreader Cache \([0-9.]+ [KMG]?B, [1-9][0-9]* files?\)")
    hmi.expect_text(r"Clear Mail Attachments Cache \([0-9.]+ [KMG]?B, [1-9][0-9]* files?\)")
    hmi.shot("cache-10-storage-settings")

    hmi.select(r"^Clear All Caches")
    hmi.wait_for(lambda s: s.side_pane_open, "Clear All Caches confirmation side pane")
    hmi.wait_idle(from_now=True)
    hmi.shot("cache-11-confirm-clear")

    hmi.select(r"^Clear All$")
    hmi.wait_for(lambda s: not s.side_pane_open, "Confirmation side pane closed")
    hmi.wait_for(lambda _: any("Total cached: 0 B (0 files)" in t.text for t in hmi.texts()), "Caches cleared to 0 B")
    hmi.wait_idle(from_now=True)
    hmi.shot("cache-12-cleared")

    for sub in ("immich", "matrix", "mail"):
        p = os.path.join(target.cache_dir, sub)
        remaining = [name for _, _, files in os.walk(p) for name in files] if os.path.isdir(p) else []
        assert remaining == [], f"Expected {p} to be empty after Clear All, found {remaining}"
