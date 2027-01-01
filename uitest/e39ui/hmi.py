"""Driving the HMI through its test probe (and, optionally, real IBus packets)."""

import os
import re
import time
import warnings

import grpc

from . import ibus
from .proto import load

pb2, pb2_grpc = load()


class HmiError(AssertionError):
    pass


CHECKBOX_CHECKED = "\U0001f5f9"   # 🗹 (TextMenuItem.CHECKBOX_CHECKED)
CHECKBOX_UNCHECKED = "\u2610"     # ☐ (TextMenuItem.CHECKBOX_UNCHECKED)


def checkbox_label(title: str, checked: bool) -> str:
    """Exact trimmed label of a CheckBoxMenuItem as returned by `hmi.selected()`."""
    glyph = CHECKBOX_CHECKED if checked else CHECKBOX_UNCHECKED
    return f"{glyph} {title}"


def checkbox(title: str, checked=None) -> str:
    """Regex matching a CheckBoxMenuItem row for `title` (`checked=None` matches either state)."""
    glyph = {
        None: f"[{re.escape(CHECKBOX_CHECKED + CHECKBOX_UNCHECKED)}]",
        True: re.escape(CHECKBOX_CHECKED),
        False: re.escape(CHECKBOX_UNCHECKED),
    }[checked]
    return rf"^\s*{glyph} {re.escape(title)}$"


class Hmi:
    """One HMI with a test probe at `address` ("127.0.0.1:port").

    Input goes through the probe (default: each event waits until the HMI
    has settled) or, with `ibus_writer`, as IBus packets (the car's path;
    the HMI may drop turns while it redraws, see TODO.md).
    """

    def __init__(self, address, ibus_writer=None, timeout_s=15):
        self.address = address
        self.channel = grpc.insecure_channel(address)
        self.stub = pb2_grpc.HmiTestProbeStub(self.channel)
        self.ibus = ibus_writer
        self.timeout_s = timeout_s
        self.out_dir = None
        self._shots = 0

    # --- state -----------------------------------------------------------

    def state(self):
        return self.stub.GetState(pb2.GetStateRequest(), timeout=self.timeout_s)

    def wait_idle(self, quiet_ms=300, timeout_ms=10000, from_now=False):
        return self.stub.WaitForIdle(pb2.WaitForIdleRequest(quiet_ms=quiet_ms, timeout_ms=timeout_ms, from_now=from_now),
                                     timeout=timeout_ms / 1000 + 5)

    def wait_for(self, check, what, timeout_s=10):
        """Polls the state until check(state) is true; HmiError with the last state otherwise."""
        deadline = time.time() + timeout_s
        while True:
            s = self.state()
            if check(s):
                return s
            if time.time() > deadline:
                raise HmiError(f"Timed out waiting for {what}; now on {s.screen} "
                               f"(notification: {s.notification.top_text!r} visible={s.notification.visible}, "
                               f"side pane={s.side_pane_open}, keyboard={s.keyboard_open})")
            time.sleep(0.1)

    def wait_for_screen(self, screen, timeout_s=10):
        s = self.wait_for(lambda s: s.screen == screen, f"screen {screen}", timeout_s)
        return self.wait_idle()

    def expect_screen(self, screen):
        s = self.state()
        if s.screen != screen:
            raise HmiError(f"Expected screen {screen}, but on {s.screen}")
        return s

    def wait_for_notification(self, top_text_pattern, timeout_s=10, clear=True):
        """Waits for a notification whose top text matches; then hides it (`clear`), since it
        covers the top of the screen until it times out. Returns the state with it."""
        s = self.wait_for(lambda s: s.notification.visible and re.search(top_text_pattern, s.notification.top_text),
                          f"a notification matching {top_text_pattern!r}", timeout_s)
        if clear:
            self.clear_notification()
        return s

    def clear_notification(self):
        self.stub.ClearNotification(pb2.ClearNotificationRequest(), timeout=self.timeout_s)
        return self.wait_idle(from_now=True)

    # --- input -------------------------------------------------------------

    def _send(self, events, ibus_packets):
        if self.ibus:
            self.wait_idle()
            self.ibus.send(ibus_packets)
            return self.wait_idle(from_now=True)
        r = self.stub.SendInput(pb2.SendInputRequest(events=events, wait_for_idle=True), timeout=self.timeout_s * 4)
        if r.dropped:
            raise HmiError(f"{r.dropped} input(s) lost (nothing listening) on {r.state.screen}")
        return r.state

    def right(self, clicks=1):
        return self._turn(True, clicks)

    def left(self, clicks=1):
        return self._turn(False, clicks)

    def _turn(self, right, clicks):
        d = pb2.KnobTurn.RIGHT if right else pb2.KnobTurn.LEFT
        state = None
        for _ in range(clicks):
            state = self._send([pb2.InputEvent(knob_turn=pb2.KnobTurn(direction=d, clicks=1))], ibus.knob_turn(right, 1))
        return state

    def press(self):
        return self._send([pb2.InputEvent(knob_press=pb2.Empty())], ibus.KNOB_PRESS)

    def next_track(self):
        return self._send([pb2.InputEvent(next_track=pb2.Empty())], ibus.NEXT_TRACK)

    def prev_track(self):
        return self._send([pb2.InputEvent(prev_track=pb2.Empty())], ibus.PREV_TRACK)

    def menu(self):
        return self._send([pb2.InputEvent(menu=pb2.Empty())], ibus.MENU)

    def select(self, position):
        """Turns right `position` clicks from where the knob is, then presses."""
        if position:
            self.right(position)
        return self.press()

    # --- what's on screen ---------------------------------------------------

    def texts(self, window=""):
        """Everything with text on screen, top to bottom (ScreenText: text, x, y, width, height, clickable, selected).
        `window`: an open debug window's title instead of the HMI window."""
        return list(self.stub.GetTexts(pb2.GetTextsRequest(window=window), timeout=self.timeout_s).texts)

    def described(self, pattern, window=""):
        """What on screen has a description (Compose's contentDescription) matching the regex
        `pattern` (ignoring case), e.g. "^Today$" on the month view's day. ScreenTexts, top to bottom."""
        return [t for t in self.texts(window) if t.description and re.search(pattern, t.description, re.I)]

    @staticmethod
    def inside(outer, texts):
        """Of `texts`, those whose middle is within `outer`'s bounds (e.g. the label in a described cell)."""
        return [t for t in texts
                if outer.x <= t.x + t.width / 2 <= outer.x + outer.width
                and outer.y <= t.y + t.height / 2 <= outer.y + outer.height]

    def items(self):
        """The knob's positions: clickable texts, in order. With an overlay open (side pane,
        keyboard, modal menu), only its items: the top layer's."""
        items = [t for t in self.texts() if t.clickable]
        state = self.state()
        if items and (state.side_pane_open or state.keyboard_open or state.modal_menu_open):
            top = max(t.layer for t in items)
            items = [t for t in items if t.layer == top]
        return items

    def selected(self):
        """The text of the knob's current item, or None."""
        sel = [t.text for t in self.items() if t.selected]
        return sel[0] if sel else None

    def screen_text(self):
        return "\n".join(t.text for t in self.texts())

    def expect_text(self, pattern, present=True):
        """Asserts that some text on screen matches the regex `pattern`, ignoring case (or that none does)."""
        texts = [t.text for t in self.texts()]
        found = [t for t in texts if re.search(pattern, t, re.I)]
        if present and not found:
            raise HmiError(f"No text matching {pattern!r} on {self.state().screen}; texts: {texts}")
        if not present and found:
            raise HmiError(f"Unexpected {found} on {self.state().screen}")
        return found

    def select(self, pattern, press=True, ignore_case=True):
        """Moves the knob to the item whose text matches the regex `pattern` (ignoring case; the
        first one), then presses.

        Turns by the distance in screen order, then checks which item is highlighted; where the
        knob's order isn't the screen's (e.g. the main menu's quadrants), steps one click at a
        time until it is."""
        def where():
            items = self.items()
            names = [t.text for t in items]
            flags = re.I if ignore_case else 0
            target = next((i for i, t in enumerate(names) if re.search(pattern, t, flags)), None)
            if target is None:
                raise HmiError(f"No item matching {pattern!r} on {self.state().screen}; items: {names}")
            current = next((i for i, t in enumerate(items) if t.selected), None)
            if current is None:
                state = self.state()
                if state.notification.visible:
                    raise HmiError(f"No item is highlighted on {state.screen}: a notification "
                                   f"({state.notification.top_text!r}) covers the screen (wait_for_notification "
                                   f"or clear_notification first); items: {names}")
                raise HmiError(f"No item is highlighted on {state.screen}; items: {names}")
            return items, target, current


        items, target, current = where()
        if current != target:
            delta = target - current
            # The loop wraps: go the short way round.
            if abs(delta) > len(items) / 2:
                delta = delta - len(items) if delta > 0 else delta + len(items)
            self.right(delta) if delta > 0 else self.left(-delta)
            items, target, current = where()
        steps = 0
        while current != target:
            if steps > len(items) + 2:
                raise HmiError(f"Couldn't get the knob to {pattern!r}; it's on {items[current].text!r}")
            self.right()
            steps += 1
            items, target, current = where()
        return self.press() if press else self.state()

    def type_text(self, text, submit=True):
        """Types `text` on the open on-screen keyboard (QWERTY, or a grid like the telephone
        keyboard's) with the knob, then Return (`submit`).

        Starts from an empty or prefilled field: clear it first with clear_text() if needed."""
        from .keyboard import key_for
        if not self.state().keyboard_open:
            raise HmiError("The keyboard isn't open")
        for c in text:
            if c == " ":
                # The space bar has no label.
                self.select(r"^$", ignore_case=False)
                continue
            keys = self.items()
            if any(t.text == c for t in keys):
                # A key shows exactly this (digits, the telephone keyboard's keys).
                self.select("^" + re.escape(c) + "$", ignore_case=False)
                continue
            label, upper = key_for(c)
            showing_upper = any(t.text == "Q" for t in keys)
            if upper != showing_upper:
                self.select(r"^Shift$", ignore_case=False)
            self.select("^" + re.escape(label) + "$", ignore_case=False)
        if submit:
            self.select(r"^Return$", ignore_case=False)
            self.wait_for(lambda s: not s.keyboard_open, "the keyboard to close")
        return self.wait_idle(from_now=True)

    def clear_text(self, length):
        """Deletes `length` characters before the keyboard's cursor (Backspace)."""
        for _ in range(length):
            self.select(r"^Backspace$", ignore_case=False)

    # --- navigation and app state -----------------------------------------------------

    def go(self, screen):
        self.stub.Navigate(pb2.NavigateRequest(screen=screen), timeout=self.timeout_s)
        return self.wait_for_screen(screen)

    def go_root(self):
        self.stub.Navigate(pb2.NavigateRequest(root=pb2.Empty()), timeout=self.timeout_s)
        return self.wait_idle(from_now=True)

    def back(self):
        self.stub.Navigate(pb2.NavigateRequest(back=pb2.Empty()), timeout=self.timeout_s)
        return self.wait_idle(from_now=True)

    def list_screens(self):
        """(registered, unregistered): full class names of the screens the navigator knows, and of
        @AutoDiscover screens missing from Navigator.kt."""
        r = self.stub.ListScreens(pb2.ListScreensRequest(), timeout=self.timeout_s)
        return list(r.registered), list(r.unregistered)

    def reopen_window(self, still_s=1.0, timeout_s=20):
        """Closes the HMI window and opens it again (a theme's window size needs a new window), then
        waits for it to stay put (it moves once after opening) and settle."""
        self.stub.ReopenHmiWindow(pb2.ReopenHmiWindowRequest(), timeout=self.timeout_s)
        deadline = time.time() + timeout_s
        last, since = None, time.time()
        while time.time() < deadline:
            s = self.state()
            where = (s.window_x, s.window_y)
            if where != last:
                last, since = where, time.time()
            elif time.time() - since >= still_s:
                break
            time.sleep(0.2)
        return self.wait_idle(from_now=True)

    def close_overlays(self):
        self.stub.CloseOverlays(pb2.CloseOverlaysRequest(), timeout=self.timeout_s)
        return self.wait_idle(from_now=True)

    def reset_mail_app(self):
        self.stub.ResetMailApp(pb2.ResetMailAppRequest(), timeout=self.timeout_s)

    def reset_accounts(self):
        self.stub.ResetAccounts(pb2.ResetAccountsRequest(), timeout=self.timeout_s)

    def reset_contacts_app(self):
        self.stub.ResetContactsApp(pb2.ResetContactsAppRequest(), timeout=self.timeout_s)

    def reset_music_app(self):
        self.stub.ResetMusicApp(pb2.ResetMusicAppRequest(), timeout=self.timeout_s)

    def set_fake_geocoding(self, no_geocoding_data=False):
        """The sample geocoder: no_geocoding_data=True makes it answer as a map without geocoding data."""
        self.stub.SetFakeGeocoding(pb2.SetFakeGeocodingRequest(no_geocoding_data=no_geocoding_data),
                                   timeout=self.timeout_s)

    def navigate_to_address(self, query="", *, street="", house_number="", locality="", region="",
                            postal_code="", country=""):
        """Starts NavigateToAddress through the HMI's configured GeocodeRepository (real maps backend
        when mapConfig.geocode.useFakeData is off), without needing fake contacts."""
        return self.stub.NavigateToAddress(
            pb2.NavigateToAddressRequest(
                query=query, street=street, house_number=house_number, locality=locality,
                region=region, postal_code=postal_code, country=country),
            timeout=self.timeout_s)

    def reset_guidance(self):
        """No guidance and no route: stops guidance if it runs, clears the session."""
        self.stub.ResetGuidance(pb2.ResetGuidanceRequest(), timeout=self.timeout_s)

    def guidance(self):
        """The guidance session in memory (`.session`), as saved and read back (`.stored`),
        and the last route calculation (GuidanceState in probe.proto)."""
        return self.stub.GetGuidance(pb2.GetGuidanceRequest(), timeout=self.timeout_s)

    def set_position(self, lat, lng):
        """The car is at (lat, lng): through the HMI's FakeLocationService into its LocationRepository,
        as a location service would; returns the guidance state once guidance has handled it."""
        return self.stub.SetPosition(pb2.SetPositionRequest(position=pb2.GeoPoint(latitude=lat, longitude=lng)),
                                     timeout=self.timeout_s)

    def crash_hmi(self):
        """Makes the HMI window throw, as a bug would; returns once it has."""
        self.stub.CrashHmi(pb2.CrashHmiRequest(), timeout=self.timeout_s)

    # --- debug windows -------------------------------------------------------

    def open_debug_window(self, title):
        """Opens a debug window (the Debug Launchpad's, by title, e.g. "Theme Designer"); returns once it shows."""
        self.stub.OpenDebugWindow(pb2.OpenDebugWindowRequest(title=title), timeout=self.timeout_s)

    def close_debug_window(self, title):
        self.stub.CloseDebugWindow(pb2.CloseDebugWindowRequest(title=title), timeout=self.timeout_s)

    def click(self, window, text, index=0):
        """Clicks the item whose text is exactly `text` in the open debug window `window` (the nth with `index`)."""
        self.stub.ClickText(pb2.ClickTextRequest(window=window, text=text, index=index), timeout=self.timeout_s)

    def window_text(self, window):
        """An open debug window's texts, one per line."""
        return "\n".join(t.text for t in self.texts(window))

    def deliver_mail(self, subject="", text="", from_name="", from_email=""):
        self.stub.DeliverFakeMail(pb2.DeliverFakeMailRequest(
            subject=subject, text=text, from_name=from_name, from_email=from_email), timeout=self.timeout_s)

    # --- bottom bar status chips (#142) --------------------------------------

    def set_debug_status_chip(self, chip_id, label="", tone="NORMAL", priority=50,
                              icon="", description="", remove=False):
        return self.stub.SetDebugStatusChip(pb2.SetDebugStatusChipRequest(
            id=chip_id, label=label, tone=tone, priority=priority,
            icon=icon, description=description, remove=remove,
        ), timeout=self.timeout_s)

    def clear_debug_status_chips(self):
        return self.stub.ClearDebugStatusChips(pb2.ClearDebugStatusChipsRequest(), timeout=self.timeout_s)

    def set_debug_bottom_bar_center(self, mode="DATE_TIME", text=""):
        return self.stub.SetDebugBottomBarCenter(
            pb2.SetDebugBottomBarCenterRequest(mode=mode, text=text), timeout=self.timeout_s)

    # --- external HDMI / TV presentation (#150) ------------------------------

    def set_fake_external_display(self, hdmi_connected=False, active_output="", width_px=0,
                                  height_px=0, policy="", sync_display_preview=False):
        return self.stub.SetFakeExternalDisplay(pb2.SetFakeExternalDisplayRequest(
            hdmi_connected=hdmi_connected, active_output=active_output,
            width_px=width_px, height_px=height_px, policy=policy,
            sync_display_preview=sync_display_preview,
        ), timeout=self.timeout_s)

    def reset_fake_external_display(self):
        return self.stub.ResetFakeExternalDisplay(pb2.ResetFakeExternalDisplayRequest(), timeout=self.timeout_s)

    def open_image_viewer(self, file_path):
        return self.stub.OpenImageViewer(pb2.OpenImageViewerRequest(file_path=file_path), timeout=self.timeout_s)

    # --- power menu (#143) -------------------------------------------------

    def reset_fake_power(self):
        return self.stub.ResetFakePower(pb2.ResetFakePowerRequest(), timeout=self.timeout_s)

    def set_fake_power_capabilities(self, can_power_control=True, can_restart_hmi=True):
        return self.stub.SetFakePowerCapabilities(pb2.SetFakePowerCapabilitiesRequest(
            can_power_control=can_power_control,
            can_restart_hmi=can_restart_hmi,
        ), timeout=self.timeout_s)

    # --- battery monitor & diagnostics (#128, #151) ------------------------

    def set_fake_battery(self, present=True, capacity_percent=82, charge_state="DISCHARGING",
                         voltage_mv=0, current_ma=0, temp_decic=0, charge_now_mah=0,
                         charge_full_mah=0, cycle_count=0, health="", technology="",
                         device_name="", omit_optional_telemetry=False):
        return self.stub.SetFakeBattery(pb2.SetFakeBatteryRequest(
            present=present, capacity_percent=capacity_percent, charge_state=charge_state,
            voltage_mv=voltage_mv, current_ma=current_ma, temp_decic=temp_decic,
            charge_now_mah=charge_now_mah, charge_full_mah=charge_full_mah,
            cycle_count=cycle_count, health=health, technology=technology,
            device_name=device_name, omit_optional_telemetry=omit_optional_telemetry,
        ), timeout=self.timeout_s)

    def reset_fake_battery(self):
        return self.stub.ResetFakeBattery(pb2.ResetFakeBatteryRequest(), timeout=self.timeout_s)

    # --- cardputer physical keyboard (#147) ----------------------------------

    def send_hardware_key(self, key, released=False, wait_for_idle=True, quiet_ms=0, timeout_ms=0):
        return self.stub.SendHardwareKey(pb2.SendHardwareKeyRequest(
            key=key, released=released, wait_for_idle=wait_for_idle,
            quiet_ms=quiet_ms, timeout_ms=timeout_ms,
        ), timeout=self.timeout_s)

    def set_fake_keyboard_modifiers(self, fn_active=False, sym_active=False, caps_lock=False, shift_active=False):
        return self.stub.SetFakeKeyboardModifiers(pb2.SetFakeKeyboardModifiersRequest(
            fn_active=fn_active, sym_active=sym_active, caps_lock=caps_lock, shift_active=shift_active,
        ), timeout=self.timeout_s)

    def set_physical_keyboard_attached(self, attached=True, clear_override=False):
        return self.stub.SetPhysicalKeyboardAttached(pb2.SetPhysicalKeyboardAttachedRequest(
            attached=attached, clear_override=clear_override,
        ), timeout=self.timeout_s)

    def reset_cardputer_keyboard(self):
        return self.stub.ResetCardputerKeyboard(pb2.ResetCardputerKeyboardRequest(), timeout=self.timeout_s)

    # --- audio outputs & hardware volume (#146) ----------------------------

    def set_fake_audio_outputs(self, outputs=None, can_change=True):
        specs = [
            pb2.FakeAudioSinkSpec(
                id=output["id"], name=output["name"], description=output["description"],
                volume_percent=output.get("volume_percent", 60), muted=output.get("muted", False),
                is_default=output.get("is_default", False), kind=output.get("kind", "OTHER"),
            )
            for output in (outputs or [])
        ]
        return self.stub.SetFakeAudioOutputs(pb2.SetFakeAudioOutputsRequest(
            outputs=specs, can_change=can_change,
        ), timeout=self.timeout_s)

    def trigger_volume_key(self, action):
        return self.stub.TriggerVolumeKey(pb2.TriggerVolumeKeyRequest(action=action), timeout=self.timeout_s)

    def reset_fake_audio(self):
        return self.stub.ResetFakeAudio(pb2.ResetFakeAudioRequest(), timeout=self.timeout_s)

    # --- hardware backlight & idle screen timeout (#145) -------------------

    def set_fake_backlight(self, present=True, percent=75, screen_on=True, dimmed=False,
                           timeout_seconds=60, max_brightness=100, can_control=True,
                           device_name="fake_backlight"):
        return self.stub.SetFakeBacklight(pb2.SetFakeBacklightRequest(
            present=present, percent=percent, screen_on=screen_on, dimmed=dimmed,
            timeout_seconds=timeout_seconds, max_brightness=max_brightness,
            can_control=can_control, device_name=device_name,
        ), timeout=self.timeout_s)

    def trigger_idle_blank(self, action="BLANK"):
        return self.stub.TriggerIdleBlank(pb2.TriggerIdleBlankRequest(action=action), timeout=self.timeout_s)

    def reset_fake_backlight(self):
        return self.stub.ResetFakeBacklight(pb2.ResetFakeBacklightRequest(), timeout=self.timeout_s)

    # --- radio power & airplane mode (#149) --------------------------------

    def set_fake_radio_power(self, wifi_available=True, wifi_enabled=True, bt_available=True,
                             bt_enabled=True, permission_error=False):
        return self.stub.SetFakeRadioPower(pb2.SetFakeRadioPowerRequest(
            wifi_available=wifi_available, wifi_enabled=wifi_enabled,
            bt_available=bt_available, bt_enabled=bt_enabled,
            permission_error=permission_error,
        ), timeout=self.timeout_s)

    def reset_fake_radio_power(self):
        return self.stub.ResetFakeRadioPower(pb2.ResetFakeRadioPowerRequest(), timeout=self.timeout_s)

    # --- clock & hardware RTC (#152) ---------------------------------------

    def set_fake_clock(self, ntp_enabled=True, ntp_synchronized=True, rtc_present=True,
                       rtc_name="rtc-rx8130", rtc_epoch_seconds=-1, can_change=True):
        return self.stub.SetFakeClock(pb2.SetFakeClockRequest(
            ntp_enabled=ntp_enabled, ntp_synchronized=ntp_synchronized,
            rtc_present=rtc_present, rtc_name=rtc_name,
            rtc_epoch_seconds=rtc_epoch_seconds, can_change=can_change,
        ), timeout=self.timeout_s)

    def reset_fake_clock(self):
        return self.stub.ResetFakeClock(pb2.ResetFakeClockRequest(), timeout=self.timeout_s)

    # --- USB Host / Gadget mode (#144) -------------------------------------

    def set_fake_usb_mode(self, mode="HOST", usb0_ip="", can_change=True):
        return self.stub.SetFakeUsbMode(pb2.SetFakeUsbModeRequest(
            mode=mode, usb0_ip=usb0_ip, can_change=can_change,
        ), timeout=self.timeout_s)

    def reset_fake_usb_mode(self):
        return self.stub.ResetFakeUsbMode(pb2.ResetFakeUsbModeRequest(), timeout=self.timeout_s)

    # --- Grove & EXT 5V expansion ports (#148) -----------------------------

    def set_fake_expansion_ports(self, switches=None, permission_error=False):
        return self.stub.SetFakeExpansionPorts(pb2.SetFakeExpansionPortsRequest(
            switches=dict(switches or {}),
            permission_error=permission_error,
        ), timeout=self.timeout_s)

    def reset_fake_expansion_ports(self):
        return self.stub.ResetFakeExpansionPorts(pb2.ResetFakeExpansionPortsRequest(), timeout=self.timeout_s)

    # --- weather (#171, #174) ----------------------------------------------

    def set_fake_weather(self, site_id="on-118", preset="", temperature_c=None,
                         icon_code=None, condition_text="", alert_headline="",
                         simulated_error="", clear_error=False):
        return self.stub.SetFakeWeather(pb2.SetFakeWeatherRequest(
            site_id=site_id,
            preset=preset,
            has_temperature_c=temperature_c is not None,
            temperature_c=float(temperature_c) if temperature_c is not None else 0.0,
            has_icon_code=icon_code is not None,
            icon_code=int(icon_code) if icon_code is not None else 0,
            condition_text=condition_text,
            alert_headline=alert_headline,
            simulated_error=simulated_error,
            clear_error=clear_error,
        ), timeout=self.timeout_s)

    def reset_fake_weather(self):
        return self.stub.ResetFakeWeather(pb2.ResetFakeWeatherRequest(), timeout=self.timeout_s)

    def reset_fake_network_connections(self):
        return self.stub.ResetFakeNetworkConnections(pb2.ResetFakeNetworkConnectionsRequest(), timeout=self.timeout_s)

    def set_security_lock(
        self,
        lock_enabled=None,
        unlock_on_car_unlock=None,
        skip_lock_check=None,
        pin=None,
        clear_attempts=False,
        trigger_lock_now=False,
        trigger_car_door_unlock=False,
    ):
        return self.stub.SetSecurityLock(pb2.SetSecurityLockRequest(
            has_lock_enabled=lock_enabled is not None,
            lock_enabled=bool(lock_enabled) if lock_enabled is not None else False,
            has_unlock_on_car_unlock=unlock_on_car_unlock is not None,
            unlock_on_car_unlock=bool(unlock_on_car_unlock) if unlock_on_car_unlock is not None else False,
            has_skip_lock_check=skip_lock_check is not None,
            skip_lock_check=bool(skip_lock_check) if skip_lock_check is not None else False,
            set_pin=pin is not None,
            pin=pin or "",
            clear_attempts=clear_attempts,
            trigger_lock_now=trigger_lock_now,
            trigger_car_door_unlock=trigger_car_door_unlock,
        ), timeout=self.timeout_s)

    def reset_security_lock(self, skip_lock_check=True):
        return self.stub.ResetSecurityLock(
            pb2.ResetSecurityLockRequest(skip_lock_check=skip_lock_check),
            timeout=self.timeout_s,
        )

    # --- screenshots -------------------------------------------------------

    def screenshot_png(self, window=""):
        return self.stub.Screenshot(pb2.ScreenshotRequest(window=window), timeout=self.timeout_s).png

    def shot(self, name, window=""):
        """Saves a screenshot (of the HMI, or the open debug window `window`) as NN-name.png in this
        test's output folder; returns its path."""
        self._shots += 1
        path = os.path.join(self.out_dir or ".", f"{self._shots:02d}-{name}.png")
        with open(path, "wb") as f:
            f.write(self.screenshot_png(window))
        return path

    def start_test(self, out_dir):
        self.out_dir = out_dir
        self._shots = 0
        os.makedirs(out_dir, exist_ok=True)

    def close(self):
        if self.ibus:
            self.ibus.close()
        self.channel.close()
