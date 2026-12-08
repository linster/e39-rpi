"""The map following the GPS (GpsMapCenterProvider), seen as the user sees it: where the cyan GPS
dot is on the map.

Following, the map stays put while the dot moves around inside it and re-centres on the dot when it
gets within EDGE_MARGIN_DP of an edge; a zoom keeps following (and re-centres if the dot is now near
the edge), a pan stops it. Following is started by Map Settings -> Follow GPS (which also follows
from startup: that part is in the unit tests, the HMI isn't restarted here) or, in guidance, by
"Re-center map on current location".

The HMI uses canonical 1x dp (400x234 baseline) scaled by LocalDensity (#133): 2.0 on the default
800x468 local desktop window and 1.0 on a 400x234 Pi/QEMU screen. Map offsets are in dp (256 dp
tiles), so a 1 dp offset moves by `density` pixels on the screenshot.

The test runs at 2x (800x468) and 1x (400x234) on the local target via Display & Screen, and at 1x
on QEMU or a Pi.
"""

import io
import math

import pytest
from PIL import Image

from _guidance import clear_notifications, fresh, set_up_route

EDGE_MARGIN_DP = 40.0  # GpsMapCenterProvider.EDGE_MARGIN_DP
EDGE_MARGIN_FRACTION = 0.12
MIN_EDGE_MARGIN_DP = 12.0


def edge_margin_dp(width_dp, height_dp):
    return max(MIN_EDGE_MARGIN_DP, min(EDGE_MARGIN_DP, min(width_dp, height_dp) * EDGE_MARGIN_FRACTION))
ZOOM = {"1.6 km": 13, "800 m": 14}  # MapScale.mapZoomLevel
TOLERANCE_DP = 4.0

START = (45.3470, -75.9190)  # Kanata, on the default map.
DISPLAY_WINDOW = "Display & Screen"


def at(point, dx, dy, zoom=ZOOM["1.6 km"]):
    """The point dx dp right and dy dp down of point on the map at zoom (inverse Web Mercator)."""
    world = 256.0 * 2 ** zoom
    lat, lng = point
    x = (lng + 180.0) / 360.0 * world + dx
    r = math.radians(lat)
    y = (1.0 - math.log(math.tan(r) + 1.0 / math.cos(r)) / math.pi) / 2.0 * world + dy
    return (math.degrees(math.atan(math.sinh(math.pi * (1.0 - 2.0 * y / world)))), x / world * 360.0 - 180.0)


def gps_dot(hmi):
    """Where the GPS dot is in the screenshot (x, y, img_w, img_h), or None if it isn't on screen."""
    img = Image.open(io.BytesIO(hmi.screenshot_png())).convert("RGB")
    xs, ys = [], []
    px = img.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b = px[x, y]
            if r < 60 and g > 220 and b > 220:  # Color.Cyan, the dot's anti-aliased edge aside
                xs.append(x)
                ys.append(y)
    if len(xs) < 12:
        return None
    return (sum(xs) / len(xs), sum(ys) / len(ys), img.width, img.height)


class Map:
    """The map on screen, measured from the dot when it's centred on it (in canonical dp)."""

    def __init__(self, hmi, density=None):
        hmi.wait_idle()
        dot = gps_dot(hmi)
        if dot is None:
            hmi.shot("no-dot")
        assert dot is not None, "following: no GPS dot on the map"
        self.cx, self.cy, self.img_w, self.img_h = dot
        state = hmi.state()
        self.density = density if density is not None else (state.effective_density or (self.img_w / 400.0))
        self.half_w = self.cx / self.density
        self.half_h = self.cy / self.density

    def offset_dp(self, dot):
        return ((dot[0] - self.cx) / self.density, (dot[1] - self.cy) / self.density)

    def expect_dot(self, hmi, dx, dy, what):
        hmi.wait_idle()
        dot = gps_dot(hmi)
        ok = dot is not None and all(abs(o - e) <= TOLERANCE_DP for o, e in zip(self.offset_dp(dot), (dx, dy)))
        if not ok:
            hmi.shot("dot-wrong")
        assert dot is not None, f"{what}: no GPS dot on the map"
        ox, oy = self.offset_dp(dot)
        assert ok, f"{what}: the dot is at {ox:.1f}, {oy:.1f} dp from the centre, expected {dx:.1f}, {dy:.1f}"


def drive(hmi, point):
    hmi.set_position(*point)
    hmi.wait_idle()


def set_follow_by_default(hmi, on):
    hmi.go("MapFollowGpsSettingsScreen")
    texts = [t.text for t in hmi.texts()]
    if ("✓ Follow GPS by default" in texts) != on:
        hmi.select(r"Follow GPS by default$")
        hmi.wait_idle()
    hmi.expect_text(r"^✓ Follow GPS by default$", present=on)


def screenshot_size(hmi):
    img = Image.open(io.BytesIO(hmi.screenshot_png()))
    return img.width, img.height


def wait_size(hmi, expected, timeout_s=10):
    hmi.wait_for(lambda _s: screenshot_size(hmi) == expected, f"HMI size {expected}", timeout_s=timeout_s)
    hmi.wait_idle(from_now=True)


def set_e39_zoom(hmi, zoom_label, expected_size):
    hmi.open_debug_window(DISPLAY_WINDOW)
    hmi.click(DISPLAY_WINDOW, "E39 BMBT (400×234)")
    hmi.click(DISPLAY_WINDOW, zoom_label)
    wait_size(hmi, expected_size)
    hmi.close_debug_window(DISPLAY_WINDOW)


def revert_display(hmi, expected_size):
    hmi.open_debug_window(DISPLAY_WINDOW)
    hmi.click(DISPLAY_WINDOW, "Revert to saved")
    wait_size(hmi, expected_size)
    hmi.close_debug_window(DISPLAY_WINDOW)


def map_menu(hmi, item):
    hmi.press()
    hmi.wait_for(lambda s: s.modal_menu_open, "the map's menu to open")
    hmi.wait_idle()
    hmi.select(item)
    hmi.wait_for(lambda s: not s.modal_menu_open, "the map's menu to close")
    hmi.wait_idle()


@pytest.mark.parametrize("scale", ["2x", "1x"])
def test_follow_gps_on_the_map(request, hmi, scale):
    is_local = request.config.getoption("--target") == "local"
    if scale == "2x" and not is_local:
        pytest.skip("no 2x dev zoom on QEMU or a Pi (400x234 screen)")
    fresh(hmi)
    initial_size = screenshot_size(hmi) if is_local else None
    try:
        if is_local:
            if scale == "2x":
                set_e39_zoom(hmi, "2.0×", (800, 468))
                density = 2.0
            else:
                set_e39_zoom(hmi, "1.0×", (400, 234))
                density = 1.0
        else:
            density = 1.0

        drive(hmi, START)
        set_follow_by_default(hmi, True)
        hmi.go("MapScreen")
        m = Map(hmi, density=density)
        hmi.shot("centred")
        # Where the provider re-centres: past this from the centre.
        margin = edge_margin_dp(2 * m.half_w, 2 * m.half_h)
        edge_x, edge_y = m.half_w - margin, m.half_h - margin

        # Inside the margin the map stays and the dot moves.
        x_in, y_in = edge_x * 0.7, edge_y * 0.7
        for dx, dy in [(x_in, 0), (-x_in, 0), (0, -y_in), (x_in, y_in)]:
            drive(hmi, at(START, dx, dy))
            m.expect_dot(hmi, dx, dy, f"inside the margin ({dx:.0f}, {dy:.0f})")
        hmi.shot("inside-the-margin")

        # Near the edge: the map re-centres on the car.
        car = at(START, edge_x + 10, 0)
        drive(hmi, car)
        m.expect_dot(hmi, 0, 0, "near the right edge: re-centred")
        hmi.shot("recentred")

        # Zoom in: inside at 1.6 km, twice as far out at 800 m, near the edge: re-centred.
        d = edge_x * 0.6
        drive(hmi, at(car, d, 0))
        m.expect_dot(hmi, d, 0, "before zooming")
        map_menu(hmi, r"^Zoom$")
        hmi.left()
        hmi.press()
        hmi.wait_for(lambda s: not s.modal_menu_open, "zooming to end")
        m.expect_dot(hmi, 0, 0, "zoomed in: re-centred")
        hmi.shot("zoomed-in-recentred")
        car = at(car, d, 0)

        # Pan: following stops; the car can drive off the map.
        map_menu(hmi, r"^Pan ⬌$")
        hmi.right()
        hmi.press()
        hmi.wait_for(lambda s: not s.modal_menu_open, "panning to end")
        hmi.wait_idle()
        panned = gps_dot(hmi)
        assert panned is None or abs(m.offset_dp(panned)[0]) > 20, f"the pan moved the map: dot at {panned}"
        drive(hmi, at(car, 0, -(m.half_h + 100), zoom=ZOOM["800 m"]))
        assert gps_dot(hmi) is None, "panned: the map doesn't follow the car off it"
        hmi.shot("panned-not-following")
    finally:
        set_follow_by_default(hmi, False)
        if is_local:
            revert_display(hmi, initial_size)


@pytest.mark.maps_backend
def test_recenter_from_guidance(hmi):
    """In guidance, "Re-center map on current location" goes back to the map, centred on the car and
    following it."""
    set_follow_by_default(hmi, False)
    fresh(hmi)
    set_up_route(hmi, pan_right=12)
    hmi.select(r"^Start Guidance$")
    hmi.wait_for_screen("InGuidanceSubScreen")
    g = hmi.guidance()
    car = (g.session.start.latitude, g.session.start.longitude)
    drive(hmi, car)

    clear_notifications(hmi)
    hmi.select(r"^Re-center map on current location$")
    hmi.wait_for_screen("MapScreen")
    m = Map(hmi)
    # Centred on the car: the dot is in the middle of the map, whatever the map's size.
    assert abs(m.cx - m.img_w / 2) <= TOLERANCE_DP * m.density, f"re-centred: the dot is at x {m.cx}, not mid-width"
    hmi.shot("recentred-from-guidance")

    # And following: near the left edge, the map re-centres again.
    margin = edge_margin_dp(2 * m.half_w, 2 * m.half_h)
    car = at(car, -(m.half_w - margin + 10), 0)
    drive(hmi, car)
    m.expect_dot(hmi, 0, 0, "following after Re-center")
