"""Standalone Immich Client App (Grid View & Album Viewer):
- Launches ImmichClientHomeScreen from SnootPhoneMainMenu -> Immich.
- Exercises All Photos -> ImmichPhotoGridScreen -> ImmichAssetViewerScreen (Next, Info side pane).
- Exercises Albums -> ImmichAlbumsScreen -> Album Grid -> Back.
- Exercises Settings -> ImmichSettingsScreen -> Test Connection.
- Captures verified screenshots at E39 (400x234) and CardputerZero (320x170).
"""

import pytest


def _exercise_immich_app(hmi, suffix: str):
    # 1. Open ImmichClientHomeScreen via SnootPhoneMainMenu -> Immich
    hmi.go("SnootPhoneMainMenu")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Immich$")
    hmi.wait_for_screen("ImmichClientHomeScreen")
    hmi.wait_for(lambda _: any("Connected" in t.text for t in hmi.texts()), "Immich connected status")
    hmi.wait_for(lambda _: any("Albums (3)" in t.text for t in hmi.items()), "Demo albums count visible")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-home-{suffix}")

    # 2. All Photos -> ImmichPhotoGridScreen -> focus first photo tile -> open ImageViewerScreen
    hmi.select(r"^All Photos$")
    hmi.wait_for_screen("ImmichPhotoGridScreen")
    hmi.wait_for(lambda _: any("Photos (8)" in t.text for t in hmi.texts()), "All photos grid loaded")
    # ImmichGridNorthBar puts server pages at start: 0 (⏵), 1 (⏴), 2 (Menu); first photo tile is index 3
    hmi.right(3)
    hmi.wait_for(lambda _: any("E39_Banff_Overlook.jpg" in t.text for t in hmi.texts()), "First tile focused")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-grid-{suffix}")

    # Press knob on highlighted photo tile to open shared ImageViewerScreen in PagedSequence mode
    hmi.press()
    hmi.wait_for_screen("ImageViewerScreen")
    hmi.wait_for(lambda _: any("1/8" in t.text and "E39_Banff_Overlook.jpg" in t.text for t in hmi.texts()), "Viewer showing photo 1/8 with info bar")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-viewer-{suffix}")

    # Step to next photo (2/8) via ➡ and open Photo Info side pane via Info*
    hmi.select(r"➡")
    hmi.wait_for(lambda _: any("2/8" in t.text and "Icefields_Parkway.jpg" in t.text for t in hmi.texts()), "Viewer showing photo 2/8")
    hmi.select(r"^Info\*$")
    hmi.wait_for(lambda s: s.side_pane_open, "Photo Info side pane")
    hmi.wait_for(lambda _: any("52.8737" in t.text for t in hmi.texts()), "GPS coordinates in side pane")
    hmi.wait_for(lambda _: any("Map Preview" in t.text for t in hmi.items()), "Map Preview action in side pane")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-viewer-info-{suffix}")

    # Open unmodified LatLngDetailSidePanelMenu via Map Preview... then Show on Map -> MapScreen
    hmi.select(r"^Map Preview")
    hmi.wait_for(lambda s: s.side_pane_open, "LatLngDetailSidePanelMenu map preview")
    hmi.wait_for(lambda _: any("Show on Map" in t.text for t in hmi.items()), "Show on Map in LatLngDetailSidePanelMenu")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-viewer-map-preview-{suffix}")

    hmi.select(r"^Show on Map$")
    hmi.wait_for_screen("MapScreen", timeout_s=15)
    hmi.wait_for(lambda _: any("Icefields_Parkway.jpg" in t.text for t in hmi.texts()), "Labeled POI on MapScreen")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-photo-map-{suffix}")
    hmi.back()
    hmi.wait_for_screen("ImageViewerScreen", timeout_s=10)
    hmi.wait_idle(from_now=True)

    # Verify Info does both: Hide Info Bar dismisses side pane and hides bottom PhotoInfoBar, then Info brings it back
    hmi.select(r"^Info\*$")
    hmi.wait_for(lambda s: s.side_pane_open, "Photo Info side pane (2nd open)")
    hmi.select(r"^Hide Info Bar$")
    hmi.wait_for(lambda s: not s.side_pane_open, "Photo Info side pane closed")
    hmi.wait_for(lambda _: not any("E39_Banff_Overlook.jpg" in t.text for t in hmi.texts()), "Bottom info bar hidden")
    hmi.select(r"^Info$")
    hmi.wait_for(lambda _: any("E39_Banff_Overlook.jpg" in t.text for t in hmi.texts()), "Bottom info bar restored")

    # Step forward to demo-asset-4 (4/8: Tunnel_Pass_Clip.mp4, VIDEO) in sequence viewer ->
    # verify Play Video badge & ▶ Play toolbar button -> launch VideoPlayerScreen -> exit cleanly
    hmi.select(r"➡")
    hmi.wait_for(lambda _: any("2/8" in t.text for t in hmi.texts()), "Stepped to 2/8")
    hmi.select(r"➡")
    hmi.wait_for(lambda _: any("3/8" in t.text for t in hmi.texts()), "Stepped to 3/8")
    hmi.select(r"➡")
    hmi.wait_for(
        lambda _: any("4/8" in t.text and "Tunnel_Pass_Clip.mp4" in t.text for t in hmi.texts()),
        "Viewer stepped onto video item 4/8",
    )
    hmi.wait_for(lambda _: any("Play Video" in t.text for t in hmi.texts()), "Play Video badge visible on video preview")
    hmi.wait_for(lambda _: any("▶ Play" in t.text for t in hmi.items()), "▶ Play toolbar button available")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-viewer-video-preview-{suffix}")

    hmi.select(r"▶ Play")
    hmi.wait_for_screen("VideoPlayerScreen", timeout_s=15)
    hmi.wait_idle(from_now=True)
    # Press knob to reveal VideoPlayerScreen controls overlay and verify title + exit cleanly
    hmi.press()
    hmi.wait_for(lambda _: any("tunnel_pass_clip.mp4" in t.text.lower() for t in hmi.texts()), "VideoPlayerScreen overlay shows video filename", timeout_s=10)
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-video-player-{suffix}")
    hmi.select(r"⏏")
    hmi.wait_for_screen("ImageViewerScreen", timeout_s=10)
    hmi.wait_idle(from_now=True)

    # Close back to grid -> NorthButtonRow Menu -> Go Back to ImmichClientHomeScreen
    hmi.select(r"^Close$")
    hmi.wait_for_screen("ImmichPhotoGridScreen")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Menu$")
    hmi.wait_for(lambda s: s.side_pane_open, "Immich Grid menu side pane")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-grid-menu-{suffix}")
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("ImmichClientHomeScreen")
    hmi.wait_idle(from_now=True)

    # 3. Albums -> ImmichAlbumsScreen -> open Road Trip album grid
    hmi.select(r"^Albums \(3\)$")
    hmi.wait_for_screen("ImmichAlbumsScreen")
    hmi.wait_for(lambda _: any("Road Trip" in t.text for t in hmi.texts()), "Albums list loaded")
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-albums-{suffix}")

    hmi.select(r"Road Trip")
    hmi.wait_for_screen("ImmichPhotoGridScreen")
    hmi.wait_for(lambda _: any("Road Trip" in t.text for t in hmi.texts()), "Album grid loaded")
    # Album mode omits server paging buttons: index 0 is Menu, indices 1..4 are tiles (tile 4 is VIDEO Tunnel_Pass_Clip.mp4)
    hmi.right(1)
    hmi.wait_idle(from_now=True)
    hmi.shot(f"immich-album-grid-{suffix}")

    # Clicking the VIDEO tile directly in ImmichPhotoGridScreen opens VideoPlayerScreen (not ImageViewerScreen),
    # streams the demo clip via ImmichVideoLoopbackProxy, and returns cleanly to the Album grid on playback end.
    hmi.right(3)
    hmi.wait_for(lambda _: any("Tunnel_Pass_Clip.mp4" in t.text and "▶ 0:18" in t.text for t in hmi.texts()), "Focused video tile with duration badge in footer")
    hmi.press()
    hmi.wait_for_screen("VideoPlayerScreen", timeout_s=15)
    # Wait for playback to complete and auto-return to the Road Trip album grid (preserving Album params)
    hmi.wait_for_screen("ImmichPhotoGridScreen", timeout_s=20)
    hmi.wait_for(lambda _: any("Road Trip" in t.text for t in hmi.texts()), "Returned to Road Trip album grid after video ended")
    hmi.wait_idle(from_now=True)

    # NorthButtonRow Menu -> Go Back -> ImmichAlbumsScreen -> Go Back -> ImmichClientHomeScreen
    hmi.select(r"^Menu$")
    hmi.wait_for(lambda s: s.side_pane_open, "Album Grid menu side pane")
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("ImmichAlbumsScreen")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("ImmichClientHomeScreen")
    hmi.wait_idle(from_now=True)

    # 4. Settings -> ImmichSettingsScreen -> Test Connection -> Go Back
    hmi.select(r"^Settings$")
    hmi.wait_for_screen("ImmichSettingsScreen")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Test Connection$")
    hmi.wait_idle(from_now=True)
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("ImmichClientHomeScreen")
    hmi.wait_idle(from_now=True)

    # 5. Return to SnootPhoneMainMenu
    hmi.select(r"^Go Back$")
    hmi.wait_for_screen("SnootPhoneMainMenu")
    hmi.wait_idle(from_now=True)


def test_immich_app_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_immich_app(hmi, suffix="e39-400x234")


def test_immich_app_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_immich_app(hmi, suffix="cardputer-320x170")
