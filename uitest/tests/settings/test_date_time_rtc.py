"""CardputerZero Hardware RTC (RX8130CE) & Date & Time Settings (#152):
- DateTimeScreen displays 'Hardware clock: RX8130 (synced)' when an RTC is present
  (capability-driven from ClockSettingsRepository).
- Manual time setting updates FakeClockSettingsRepository cleanly and disables NTP.
- ClockDebugWindow ('Clock & RTC') inspects & simulates RTC/NTP presets live.
- E39 (400x234) without a hardware RTC omits the Hardware clock row cleanly.
"""

import pytest

CLOCK_WINDOW = "Clock & RTC"


def test_cardputer_date_time_shows_hardware_rtc_and_manual_set(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")

    assert hmi.state().fake_clock, "local uitest should run with useFakeClock=true"
    hmi.reset_fake_clock()
    try:
        # 1. Open DateTimeScreen with simulated synced RX8130 hardware RTC at 320x170.
        hmi.set_fake_clock(
            ntp_enabled=True, ntp_synchronized=True, rtc_present=True,
            rtc_name="rtc-rx8130", rtc_epoch_seconds=-1, can_change=True,
        )
        hmi.go("DateTimeScreen")
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert any("Hardware clock: RX8130 (synced)" in text for text in texts), texts
        assert any("Internet time: synchronized" in text for text in texts), texts
        hmi.shot("date-time-rtc-synced-320x170")

        # 2. Set by hand -> turns NTP off and records manual time.
        hmi.select(r"Set by hand")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Set the clock:")
        hmi.wait_for(lambda state: not state.clock.ntp_enabled and bool(state.clock.last_manual_time), "manual time set")
        hmi.clear_notification()
        hmi.wait_idle(from_now=True)

        # 3. ClockDebugWindow presets update live state.
        hmi.open_debug_window(CLOCK_WINDOW)
        hmi.wait_idle(from_now=True)
        hmi.click(CLOCK_WINDOW, "PL031 Synced")
        hmi.wait_for(lambda state: state.clock.rtc_name == "rtc-pl031" and state.clock.rtc_synced, "PL031 preset applied")
        hmi.shot("clock-debug-window", window=CLOCK_WINDOW)
        hmi.close_debug_window(CLOCK_WINDOW)
    finally:
        hmi.clear_notification()
        hmi.reset_fake_clock()


def test_e39_date_time_without_hardware_rtc(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")

    hmi.set_fake_clock(
        ntp_enabled=True, ntp_synchronized=True, rtc_present=False,
        rtc_name="", rtc_epoch_seconds=0, can_change=True,
    )
    try:
        hmi.go("DateTimeScreen")
        hmi.wait_idle(from_now=True)
        texts = [node.text for node in hmi.texts()]
        assert not any("Hardware clock:" in text for text in texts), texts
        assert any("Internet time: synchronized" in text for text in texts), texts
        hmi.shot("date-time-no-rtc-e39-400x234")
    finally:
        hmi.reset_fake_clock()
