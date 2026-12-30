"""pytest setup for the HMI's UI tests: which HMI (--target), input path, mail data.

See README.md. Each test gets `hmi` (e39ui.hmi.Hmi): the mail app reset,
overlays closed, on the root screen, screenshots going to
out/<run>/<test>/.
"""

import datetime
import os
import re
import socket

import pytest

from e39ui.hmi import Hmi
from e39ui.ibus import IBusWriter
from e39ui.targets.local import LocalTarget
from e39ui.targets.remote import RemoteTarget, qemu_state

UITEST = os.path.dirname(os.path.abspath(__file__))


def pytest_addoption(parser):
    g = parser.getgroup("e39ui", "e39-rpi HMI UI tests")
    g.addoption("--target", choices=["local", "qemu", "device"], default="local",
                help="local: the jar on a hidden X display (default); qemu: a running run-qemu.sh; device: a Pi over ssh")
    g.addoption("--input", choices=["probe", "ibus"], default="probe",
                help="probe: input through the test probe (default, waits for the HMI between events); "
                     "ibus: real IBus packets (a pty locally, QEMU's IBus socket)")
    g.addoption("--mail", choices=["fake", "bridge"], default="fake",
                help="local target: sample mail and contacts (default) or the PIM bridge's (--bridge)")
    g.addoption("--bridge", default="localhost:50052", help="the PIM bridge for --mail bridge (host:port)")
    g.addoption("--bridge-maildir", default=None,
                help="--mail bridge: the bridge's Local Folders maildir on this machine (e.g. "
                     "~/.local/share/e39pim-dev/share/local-mail), for tests that deliver mail into it")
    g.addoption("--maps-backend", default="localhost:50051",
                help="local target: the maps backend's gRPC API (e39-rpi-maps run_grpc_server), for routes and POIs")
    g.addoption("--geocode", choices=["fake", "backend"], default="fake",
                help="local target: sample geocoder (default) or the maps backend's GeocodeService (--maps-backend)")
    g.addoption("--music", choices=["fake", "mpd"], default="fake",
                help="local target: sample music library (default) or live MPD (--mpd)")
    g.addoption("--mpd", default="localhost:6600",
                help="live MPD daemon (host:port) for --music mpd and @pytest.mark.mpd tests")
    g.addoption("--jar", default=None, help="local target: the HMI uber jar (default: the newest in composeApp/build/compose/jars)")
    g.addoption("--display", choices=["e39", "volvo-p2", "cardputer-zero", "hdmi-720p", "hdmi-1080p", "surface-rt"], default="e39",
                help="local target: display profile preset (default: e39 @ 2x dev zoom = 800x468)")
    g.addoption("--machine-type", choices=["e39", "volvo-p2", "cardputer-zero", "surface-rt"], default="e39",
                help="local target: CarPlatformConfiguration.MachineType (default: e39)")
    g.addoption("--dev-zoom", type=float, default=None,
                help="local target: desktop dev zoom multiplier (default: preset's defaultDevZoom)")
    g.addoption("--show", action="store_true", help="local target: on this display instead of a hidden one")
    g.addoption("--probe-capture", choices=["skia", "x11"], default="skia",
                help="screenshot capture backend in TestProbe (E39_TEST_PROBE_CAPTURE): "
                     "skia (default, direct SkiaLayer capture — avoids Pi X11/DRI3 staleness #86); "
                     "x11 (X11/Xvfb Robot.createScreenCapture — checks real display/WM clipping)")
    g.addoption("--qemu-state", default=None, help="qemu target: run-qemu.sh's state file (default: the only one)")
    g.addoption("--device", default=None, help="device target: the Pi's host name or address")
    g.addoption("--ssh-port", type=int, default=None, help="device/qemu: ssh port (default 22 / 2222)")
    g.addoption("--probe-port", type=int, default=50199, help="device/qemu: the probe's port on the device")
    g.addoption("--no-restart", action="store_true", help="device/qemu: don't restart the HMI (it already runs with the probe)")
    g.addoption("--pico", choices=["none", "fake", "real"], default="none",
                help="the Pico config tests (tests/pico): none: skipped (default); fake: a fake Pico on the "
                     "local target's IBus pty, and the tests check what reached it; real: the target's Pico "
                     "(qemu/device), checked through the screens")
    g.addoption("--out", default=None, help="where screenshots and logs go (default: uitest/out/<date-time>)")


def pytest_configure(config):
    config.addinivalue_line("markers", "fake_mail: needs sample mail (skipped otherwise)")
    config.addinivalue_line("markers", "bridge_mail: needs the PIM bridge's mail (skipped otherwise)")
    config.addinivalue_line("markers", "fake_contacts: needs sample contacts (skipped otherwise)")
    config.addinivalue_line("markers", "fake_accounts: needs sample accounts (skipped otherwise)")
    config.addinivalue_line("markers", "fake_geocode: needs the sample geocoder (skipped otherwise)")
    config.addinivalue_line("markers", "real_geocode: needs the real maps backend geocoder (mapConfig.geocode.useFakeData=false)")
    config.addinivalue_line("markers", "pico: needs a Pico, real or fake (--pico; skipped otherwise)")
    config.addinivalue_line("markers", "maps_backend: needs the maps backend (local target: --maps-backend reachable)")
    config.addinivalue_line("markers", "pim_bridge: needs the PIM bridge (--bridge reachable), e.g. for calendar data")
    config.addinivalue_line("markers", "fake_music: needs sample music data (mpdConfig.useFakeData)")
    config.addinivalue_line("markers", "mpd: needs a live MPD daemon (--music mpd / --mpd reachable)")
    config.addinivalue_line("markers", "security_lock: HMI security lock tests (#70)")


@pytest.fixture(scope="session")
def out_dir(pytestconfig):
    out = pytestconfig.getoption("--out") or os.path.join(
        UITEST, "out", datetime.datetime.now().strftime("%Y%m%d-%H%M%S"))
    os.makedirs(out, exist_ok=True)
    return out


@pytest.fixture(scope="session")
def bridge_maildir(pytestconfig):
    """The bridge's Local Folders maildir (--bridge-maildir), or the test is skipped."""
    path = pytestconfig.getoption("--bridge-maildir")
    if not path:
        pytest.skip("needs --bridge-maildir")
    path = os.path.expanduser(path)
    if not os.path.isdir(os.path.join(path, "inbox")):
        pytest.fail(f"--bridge-maildir {path}: no inbox/ there")
    return path


@pytest.fixture(scope="session")
def target(pytestconfig, out_dir):
    opt = pytestconfig.getoption
    kind = opt("--target")
    if kind == "local":
        t = LocalTarget(out_dir, jar=opt("--jar"), fake_mail=opt("--mail") == "fake", bridge=opt("--bridge"),
                        # The fake Pico talks to the HMI over the IBus pty, so it needs the serial services too.
                        ibus=opt("--input") == "ibus" or opt("--pico") == "fake",
                        show=opt("--show"), maps_backend=opt("--maps-backend"),
                        fake_geocode=opt("--geocode") == "fake",
                        fake_music=opt("--music") == "fake", mpd=opt("--mpd"),
                        display=opt("--display"), dev_zoom=opt("--dev-zoom"),
                        machine_type=opt("--machine-type"), capture=opt("--probe-capture"))
    elif kind == "qemu":
        state = qemu_state(opt("--qemu-state"))
        t = RemoteTarget(out_dir, "localhost", ssh_port=opt("--ssh-port") or 2222, probe_port=opt("--probe-port"),
                         restart=not opt("--no-restart"), ibus_socket=state.get("IBUS"),
                         capture=opt("--probe-capture"))
    else:
        if not opt("--device"):
            pytest.exit("--target device needs --device HOST")
        t = RemoteTarget(out_dir, opt("--device"), ssh_port=opt("--ssh-port") or 22, probe_port=opt("--probe-port"),
                         restart=not opt("--no-restart"), capture=opt("--probe-capture"))
    t.start()
    yield t
    t.stop()


@pytest.fixture(scope="session")
def pico_session(pytestconfig, target):
    """--pico fake: the FakePico on the local target's IBus pty; --pico real: None (the target's own Pico)."""
    kind = pytestconfig.getoption("--pico")
    if kind == "none":
        pytest.skip("needs a Pico: --pico fake (local target) or --pico real (qemu/device with a Pico)")
    if kind == "real":
        yield None
        return
    if pytestconfig.getoption("--target") != "local" or not target.ibus_path:
        pytest.exit("--pico fake needs the local target (it sits on the HMI's IBus pty)")
    from e39ui.fake_pico import FakePico  # generates the Pico protos: only when asked for
    fake = FakePico(target.ibus_path)
    fake.start()
    yield fake
    fake.stop()


@pytest.fixture
def pico(pico_session):
    """The FakePico, reset (default config, nothing recorded) for this test; None with --pico real."""
    if pico_session is not None:
        pico_session.reset()
    return pico_session


@pytest.fixture(scope="session")
def hmi_session(pytestconfig, target):
    writer = None
    if pytestconfig.getoption("--input") == "ibus":
        if not target.ibus_path:
            pytest.exit("--input ibus: this target has no IBus to write to")
        writer = IBusWriter(target.ibus_path, is_socket=pytestconfig.getoption("--target") == "qemu")
    h = Hmi(target.address, ibus_writer=writer)
    target.wait_ready(h)
    h.wait_idle(timeout_ms=60000)
    yield h
    h.close()


@pytest.hookimpl(hookwrapper=True)
def pytest_runtest_makereport(item, call):
    outcome = yield
    report = outcome.get_result()
    setattr(item, "rep_" + report.when, report)
    # With --out, each failure's traceback goes to <out>/failures.log as it happens, so a long
    # run can be read while it's going (pytest prints them only at the end).
    out = item.config.getoption("--out")
    if report.failed and out:
        os.makedirs(out, exist_ok=True)
        with open(os.path.join(out, "failures.log"), "a") as f:
            f.write(f"===== {report.nodeid} ({report.when}) {datetime.datetime.now():%H:%M:%S}\n"
                    f"{report.longreprtext}\n\n")


@pytest.fixture
def calendar_bridge(pytestconfig):
    """The PIM bridge's calendar API (e39ui/pim_bridge.py), for making events; deletes the ones the
    test made afterwards. Skipped when the bridge (--bridge) isn't reachable."""
    address = pytestconfig.getoption("--bridge")
    host, _, port = address.partition(":")
    try:
        socket.create_connection((host, int(port or 50052)), timeout=2).close()
    except OSError as e:
        pytest.skip(f"needs the PIM bridge at {address} ({e}): e39-rpi-pim scripts/run-dev.sh --test-calendar")
    from e39ui.pim_bridge import CalendarBridge
    bridge = CalendarBridge(address)
    try:
        yield bridge
    finally:
        bridge.delete_created()
        bridge.close()


@pytest.fixture
def mpd(pytestconfig):
    """Live MPD daemon test helper (e39ui/mpd.py). Skips when --mpd isn't reachable; restores queue/state afterwards."""
    address = pytestconfig.getoption("--mpd")
    host, _, port = address.partition(":")
    from e39ui.mpd import MpdTestClient, MpdTestError
    client = MpdTestClient(host, int(port or 6600))
    try:
        client.connect()
    except (OSError, MpdTestError) as e:
        pytest.skip(f"needs live MPD at {address} ({e})")
    snap = client.save_state()
    try:
        yield client
    finally:
        try:
            client.restore_state(snap)
        finally:
            client.close()


@pytest.fixture
def hmi(request, hmi_session, out_dir):
    """The HMI, reset for this test: overlays closed, the mail app as on a fresh start, on the root screen."""
    h = hmi_session
    name = re.sub(r"[^A-Za-z0-9_.-]+", "_", request.node.nodeid.replace("tests/", ""))
    h.start_test(os.path.join(out_dir, name))
    state = h.state()
    if request.node.get_closest_marker("fake_mail") and not state.fake_mail:
        pytest.skip("needs sample mail (useFakeData)")
    if request.node.get_closest_marker("bridge_mail") and state.fake_mail:
        pytest.skip("needs the PIM bridge's mail (--mail bridge)")
    if request.node.get_closest_marker("fake_contacts") and not state.fake_contacts:
        pytest.skip("needs sample contacts (useFakeData)")
    if request.node.get_closest_marker("fake_geocode") and not state.fake_geocode:
        pytest.skip("needs the sample geocoder (mapConfig.geocode.useFakeData)")
    if request.node.get_closest_marker("real_geocode") and state.fake_geocode:
        pytest.skip("needs the real maps backend geocoder (mapConfig.geocode.useFakeData=false, e.g. --target qemu or --geocode backend)")
    if request.node.get_closest_marker("fake_accounts") and not state.fake_accounts:
        pytest.skip("needs sample accounts (useFakeData)")
    if request.node.get_closest_marker("fake_music") and not state.fake_music:
        pytest.skip("needs sample music (mpdConfig.useFakeData)")
    if request.node.get_closest_marker("mpd") and state.fake_music:
        pytest.skip("needs live MPD (--music mpd)")
    if request.node.get_closest_marker("maps_backend") and request.config.getoption("--target") == "local":
        host, _, port = request.config.getoption("--maps-backend").partition(":")
        try:
            socket.create_connection((host, int(port or 50051)), timeout=2).close()
        except OSError as e:
            pytest.skip(f"needs the maps backend at {host}:{port} ({e}): e39-rpi-maps scripts/run-backend.sh")
    h.close_overlays()
    h.reset_security_lock(skip_lock_check=True)
    h.clear_debug_status_chips()
    h.set_debug_bottom_bar_center("DATE_TIME")
    if state.fake_external_display:
        h.reset_fake_external_display()
    h.reset_cardputer_keyboard()
    h.go_root()
    h.reset_mail_app()
    h.reset_contacts_app()
    h.reset_accounts()
    if state.fake_music:
        h.reset_music_app()
    if state.fake_geocode:
        h.set_fake_geocoding(no_geocoding_data=False)
    yield h
    rep = getattr(request.node, "rep_call", None)
    if rep is not None and rep.failed:
        try:
            h.shot("failure")
            with open(os.path.join(h.out_dir, "failure-state.txt"), "w") as f:
                f.write(str(h.state()))
        except Exception as e:
            print(f"Couldn't record the failure: {e}")
