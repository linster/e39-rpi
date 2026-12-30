# HMI UI tests (pytest)

Drives the HMI with the knob and checks what it shows, through the HMI's
**test probe**: a gRPC server inside the HMI
(`composeApp/src/desktopMain/proto/e39hmi_test/v1/probe.proto`,
`ca.stefanm.ibus.testprobe.TestProbe`), off unless the HMI is started with
`E39_TEST_PROBE=<port>`, listening on 127.0.0.1 only.

The probe tells the runner the current screen and back stack, the
notification, which overlays and knob listeners are on, every text on
screen with its position (from Compose's accessibility tree) and which item
the knob is on (the theme's highlight in a screenshot); it takes knob input
(waiting for the HMI to settle between events), screenshots, and can jump to
any registered screen (like the HMI Navigator Debug window). For sample
mail, it also resets the mail app and delivers new mail.

## Running

Once:

```sh
sudo apt install xvfb socat python3-pytest python3-grpcio python3-grpc-tools
# or: pip install -r uitest/requirements.txt (plus Xvfb and socat)
```

Each time the HMI changed, build its jar (the local target runs it):

```sh
JAVA_HOME=~/.jdks/corretto-22.0.2 ./gradlew :composeApp:packageUberJarForCurrentOS
```

Then, from `uitest/`:

```sh
JAVA_HOME=~/.jdks/corretto-22.0.2 pytest                    # all tests, this laptop, sample mail
pytest tests/mail/test_03_paging.py                          # one test
pytest -k reader                                             # by name
pytest --show                                                # on your display instead of a hidden one
pytest --display volvo-p2                                    # run against Volvo P2 (800x480); also e39, cardputer-zero, hdmi-720p, hdmi-1080p, surface-rt
pytest --display cardputer-zero --dev-zoom 1.0               # native 320x170 Cardputer Zero preview
pytest --input ibus                                          # knob input as real IBus packets
pytest --mail bridge                                         # the PIM bridge's mail (see "Bridge mode")
pytest --target qemu                                         # a running e39-rpi-yocto scripts/run-qemu.sh
pytest --target device --device e39-rpi.local                # a Pi
pytest --probe-capture x11 tests/map/test_06_viewport_sizes.py  # force X11/Xvfb Robot capture (default is skia)
pytest tests/guidance --maps-backend localhost:50051         # guidance, against this maps backend
pytest tests/geocode --target qemu                           # real-backend libpostal museum geocoding tests (no fake data)
pytest tests/geocode --geocode backend --maps-backend localhost:50051  # same, local HMI against a live maps backend
pytest tests/music                                           # music player, sample MPD library (FakeMpdRepository)
pytest tests/music --music mpd --mpd localhost:6600          # music player against a live MPD daemon (e.g. QEMU)
```

Results: screenshots of each step (`NN-name.png`), on failure
`NN-failure.png` and `failure-state.txt`, and the HMI's log, in
`uitest/out/<date-time>/` (or `--out DIR`); one folder per test.

### Targets

- **local** (default): the newest `composeApp/build/compose/jars/*.jar` (or
  `--jar`) on a hidden Xvfb display, with a scratch configuration folder
  (`E39_CONFIG_DIR`: sample or bridge mail, 800×468, the BMW Blue theme;
  /var/lib/e39 isn't touched) and a socat pty pair standing in for the IBus
  adapter. Starts in about 5 s.
- **qemu / device**: over ssh as root (QEMU: port 2222). The runner adds
  `E39_TEST_PROBE=<--probe-port>` to `/etc/default/e39rpi-hmi`, restarts the
  hmi user's `e39rpi-hmi` service (`--no-restart` to skip) and tunnels the
  probe's port. The HMI on the device must be a build with the probe. Sample
  mail tests are skipped unless the device's config has
  `pimConfig.mail.useFakeData=true`. `--input ibus` on QEMU uses its IBus
  socket (close scripts/qemu-utility.py first: one client at a time).

### Bridge mode

`--mail bridge` (`--bridge host:port`, default `localhost:50052`) runs the
tests marked `bridge_mail` (`test_2x_bridge_*`) against a PIM bridge;
sample-mail tests are skipped. They expect the dev bridge's "Local
Folders" (e39-rpi-pim `scripts/run-dev.sh`: an inbox with six messages)
plus an "e39-list" folder of 250 messages for paging, written by:

```sh
uitest/tools/make-bridge-testmail.py ~/.local/share/e39pim-dev/share/local-mail --sync e39pim-dev
```

(`--sync` asks the bridge container's maildir resource to fetch the new
folder: the bridge only lists what Akonadi has fetched.) The tests undo
what they change (flags, moves), so they can run again. The dev bridge has
no sending account and no trash folder: the tests check that sending and
deleting are refused cleanly. `--bridge-maildir
~/.local/share/e39pim-dev/share/local-mail` also runs `test_24`, which
drops a message into the inbox and waits (the bridge reports new mail after
30 s of quiet) for the notification.

```sh
pytest -m bridge_mail --mail bridge --bridge-maildir ~/.local/share/e39pim-dev/share/local-mail
```

### Pico

The Pico config tests (`tests/pico`, marked `pico`) are skipped unless
`--pico` says which Pico to use:

```sh
pytest tests/pico --pico fake                                # a fake Pico on the local target's IBus pty
pytest tests/pico --pico real --target device --device e39-rpi.local   # the Pi's own Pico
```

- **fake**: `e39ui/fake_pico.py` sits on the runner's end of the IBus pty
  (the local target turns on its SerialInterface services for it), answers
  `ConfigStatusRequest` with its config and, like the firmware, replaces its
  whole config with a `ConfigPush` and reports it back. The tests also
  check what reached it: a push is the whole config with only the chosen
  setting changed. It can play a Pico that doesn't answer
  (`answer_requests = False`) or drops a push (`keep_pushed_config = False`).
  The Pico protos are generated into `.gen/pico/` on first use.
- **real**: checked through the screens only; the tests put back what they
  change. The misbehaving-Pico tests are skipped.

### Probe panel (by hand)

`tools/probe-panel.py` is a Tk window of buttons for the same probe: the
knob, Back/Root/Go to a screen, Crash the HMI (#78), Reopen window, the
resets, a GPS position, typing on the on-screen keyboard, sample mail, debug
windows, and a live picture of the HMI window with its state. It connects
as the remote target does (adding `E39_TEST_PROBE` and tunnelling over ssh);
**Probe off** removes it again and restarts the HMI.

```sh
uitest/tools/probe-panel.py --device e39pi.local      # a Pi, ssh as root
uitest/tools/probe-panel.py --qemu                    # run-qemu.sh's QEMU
uitest/tools/probe-panel.py --address 127.0.0.1:50199 # a probe already reachable
```

### Input

- **probe** (default): events go into the HMI's input stream, one at a time,
  each after the HMI has settled (no UI changes for 300 ms and someone
  listening). Lost events (nothing listening) fail the test.
- **ibus**: the BMBT's IBus packets (same bytes as e39-rpi-yocto's
  scripts/hmi.py), through the serial path the car uses. Turns can be lost
  while the HMI redraws (TODO.md, "KnobListenerService").

## Writing tests

`tests/<app>/test_NN_what.py`, one flow per file. The `hmi` fixture
(conftest.py) gives each test a fresh start: overlays and notification
closed, the mail app reset, on the root screen. `e39ui/hmi.py`:

```python
hmi.go("MailScreen")                    # jump to a registered screen
hmi.select(r"E39 list")                 # turn to the item matching the regex (ignoring case), press
hmi.wait_for_screen("MessageListScreen")
hmi.expect_text(r"· 1–100 of 250$")     # some text on screen matches
hmi.right(3); hmi.left(); hmi.press(); hmi.next_track()
hmi.state()                             # screen, back stack, notification, overlays, knob listeners
hmi.items(); hmi.selected()             # the knob's positions (the top overlay's) and its current one
hmi.type_text("Hi Anna")                # on the open on-screen keyboard, then Return
hmi.wait_for_notification(r"^Mail sent$")   # then hides it (it covers the top of the screen)
hmi.shot("name")                        # screenshot into the test's folder
```

Debug windows (the Debug Launchpad's, by title) can be opened, read,
clicked and screenshotted too. The probe raises a window before a
screenshot or a click, since on the hidden display they open over each other:

```python
hmi.open_debug_window("Theme Designer")
hmi.window_text("Theme Designer")       # its texts, one per line
hmi.click("Theme Designer", "Goose Green")   # the item with exactly that text (index= for the nth)
hmi.shot("designer", window="Theme Designer")
hmi.close_debug_window("Theme Designer")
hmi.state().theme                       # the theme the HMI shows ("ThemeDesignerPreview" while previewing)
```

`hmi.crash_hmi()` makes the HMI window throw, as a bug would. With the
error screen on (#78: `errorScreen=true`, or on the Pi), "E39 HMI Error"
shows, and can be read like a debug window (`hmi.window_text("E39 HMI Error")`).
`tests/errorScreen/` runs an HMI of its own for this, because a second crash
exits it.

Guidance tests (`tests/guidance/`) set up a route with the knob as a user
would (Map -> Guidance -> Setup..., start and end via "Select on Map",
"Calculate Route", "Start Guidance", "Terminate Guidance") and check the
session through the probe: `hmi.guidance()` gives the session in memory and
as saved and read back (what the map draws after a save, and what the HMI
loads at start), and the last route calculation; `hmi.reset_guidance()`
clears it. They're marked `@pytest.mark.maps_backend`: they need the maps
backend's gRPC API (e39-rpi-maps `scripts/run-backend.sh`; `--maps-backend`,
default `localhost:50051`, written into the local target's configuration),
and are skipped when it isn't reachable.

Calendar tests that need events (`tests/calendar/test_02_*`, `test_03_*`) are marked
`@pytest.mark.pim_bridge`: they make their own events in the PIM bridge's
"Test calendar" (e39-rpi-pim `scripts/run-dev.sh --test-calendar`; `--bridge`,
default `localhost:50052`) through `calendar_bridge` (`e39ui/pim_bridge.py`),
which deletes them afterwards, and are skipped when the bridge isn't
reachable. The local HMI reads its calendar from the same bridge.

Mark tests that need sample mail `@pytest.mark.fake_mail`, sample contacts
`@pytest.mark.fake_contacts`, sample accounts `@pytest.mark.fake_accounts`
(`--mail` chooses all three: samples, or the bridge's). Tests live by app:
`tests/mail/`, `tests/contacts/`, `tests/accounts/`. The local HMI's phone
login page (`PhoneLoginRelay`) listens on 127.0.0.1 and a free port; the
accounts tests play the phone with plain HTTP requests.

Highlight detection needs the HMI's window drawn: keep the screen unlocked
while the tests run (a locked screen fails every test with "No item is
highlighted").

## HMI bugs the tests found

- After a list screen laid out again (a notification, changed text, a
  closed side pane), no item was highlighted, and a press could run another
  row's action (`SmoothScroll` slot IDs, `CallWhen`, `AllocatedIdManager`):
  `test_10`, `test_14`. Fixed; `select()` fails when no item is highlighted.
- `EditConnectionScreen` wasn't registered with the navigator (`test_00`).
- The main menu's Mail count, sample mail and notification settings in the
  car platform's services (see the PR that added these tests).
