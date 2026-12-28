"""Headless HMI UI tests for HMI Security Lock (#70):
boot redirect to LockCheckScreen, PIN entry & invalid-attempt log, Continue Locked
partition gating, Lock Now back-stack eviction, and BMW door-unlock transition.
"""

import pytest


def _enter_pin(hmi, pin: str):
    """Enters a numeric PIN on either CardputerZero physical keyboard or on-screen numeric keyboard."""
    if hmi.state().machine_type == "CARDPUTER_ZERO":
        for ch in pin:
            hmi.send_hardware_key(ch, wait_for_idle=False)
        hmi.send_hardware_key("ENTER")
        hmi.wait_for(lambda s: not s.keyboard_open, "the keyboard to close")
    else:
        hmi.type_text(pin)


@pytest.mark.security_lock
def test_01_boot_redirect_wrong_pin_and_attempt_history(hmi):
    is_bmw = hmi.state().machine_type == "E39"
    hmi.set_security_lock(
        lock_enabled=True,
        pin="1234",
        skip_lock_check=False,
        clear_attempts=True,
    )
    # Navigating to root (EmptyMenu) redirects straight to LockCheckScreen
    hmi.go_root()
    hmi.wait_for_screen("LockCheckScreen")
    hmi.expect_text(r"^HMI LOCKED$")
    hmi.expect_text(r"Enter PIN\.\.\.")
    if is_bmw:
        hmi.expect_text(r"Unlock car doors")
    else:
        hmi.expect_text(r"Enter PIN to unlock personal data")
        assert all("car door" not in t.text.lower() for t in hmi.texts())
    hmi.shot("boot-locked")

    # Wrong PIN stays locked, switches Snoot to denied art, and logs the attempt
    hmi.select(r"^Enter PIN\.\.\.$")
    hmi.wait_for(lambda s: s.keyboard_open, "numeric PIN keyboard")
    _enter_pin(hmi, "9999")
    hmi.wait_for(lambda s: s.security_lock.invalid_attempt_count == 1, "invalid attempt recorded")
    hmi.clear_notification()
    hmi.expect_text(r"Incorrect PIN")
    assert hmi.state().screen == "LockCheckScreen"
    assert hmi.state().security_lock.is_locked
    hmi.shot("wrong-pin-denied")

    # Valid PIN unlocks immediately into BMWMainMenu (no flash screen)
    hmi.select(r"^Enter PIN\.\.\.$")
    hmi.wait_for(lambda s: s.keyboard_open, "numeric PIN keyboard")
    _enter_pin(hmi, "1234")
    hmi.wait_for_screen("BMWMainMenu")
    hmi.clear_notification()
    assert not hmi.state().security_lock.is_locked
    hmi.expect_text(r"^Lock Now$")
    hmi.shot("unlocked-main-menu")

    # Settings -> Security -> Invalid PIN Attempts shows the recorded attempt and clears it
    hmi.select(r"^Settings$")
    hmi.wait_for_screen("SettingsRootMenu")
    hmi.select(r"^Security$")
    hmi.wait_for_screen("SecuritySettingsScreen")
    hmi.expect_text(r"^Invalid PIN Attempts \(1\)\.\.\.$")
    if not is_bmw:
        assert all("car door" not in t.text.lower() for t in hmi.texts())
    hmi.shot("security-settings")

    hmi.select(r"^Invalid PIN Attempts \(1\)\.\.\.$")
    hmi.wait_for_screen("PinAttemptHistoryScreen")
    hmi.expect_text(r"LockCheckScreen")
    hmi.shot("attempt-history")

    hmi.select(r"^Clear Attempt Log\.\.\.$")
    hmi.wait_for(lambda s: s.side_pane_open, "clear attempt confirmation pane")
    hmi.select(r"^Clear Log$")
    hmi.wait_for(lambda s: not s.side_pane_open, "confirmation pane closed")
    hmi.clear_notification()
    hmi.expect_text(r"^No invalid PIN attempts recorded$")
    assert hmi.state().security_lock.invalid_attempt_count == 0


@pytest.mark.security_lock
@pytest.mark.fake_contacts
def test_02_continue_locked_gates_sensitive_screens_and_resumes_on_unlock(hmi):
    hmi.set_security_lock(
        lock_enabled=True,
        pin="2468",
        skip_lock_check=False,
        clear_attempts=True,
    )
    hmi.go_root()
    hmi.wait_for_screen("LockCheckScreen")

    # Continue Locked lets non-sensitive screens work normally
    hmi.select(r"^Continue Locked$")
    hmi.wait_for_screen("BMWMainMenu")
    assert hmi.state().security_lock.is_locked
    hmi.expect_text(r"^Unlock HMI\.\.\.$")

    # Non-sensitive screen (SettingsRootMenu) opens freely while locked,
    # and SecuritySettingsScreen guards settings changes while locked
    hmi.select(r"^Settings$")
    hmi.wait_for_screen("SettingsRootMenu")
    hmi.select(r"^Security$")
    hmi.wait_for_screen("SecuritySettingsScreen")
    hmi.expect_text(r"^Unlock HMI\.\.\.$")
    hmi.shot("security-settings-locked-guard")
    hmi.back()
    hmi.wait_for_screen("SettingsRootMenu")
    hmi.back()
    hmi.wait_for_screen("BMWMainMenu")

    # Sensitive screen (Contacts) redirects to LockCheckScreen
    hmi.select(r"^Contacts$")
    hmi.wait_for_screen("LockCheckScreen")
    hmi.expect_text(r"^Go Back$")
    assert hmi.state().security_lock.is_locked
    hmi.shot("redirected-from-contacts")

    # Entering valid PIN unlocks and resumes straight into ContactsScreen
    hmi.select(r"^Enter PIN\.\.\.$")
    hmi.wait_for(lambda s: s.keyboard_open, "numeric PIN keyboard")
    _enter_pin(hmi, "2468")
    hmi.wait_for_screen("ContactsScreen")
    hmi.clear_notification()
    assert not hmi.state().security_lock.is_locked
    assert "Sensitive" in list(hmi.state().security_lock.current_partitions)

    # Pressing Go Back returns to BMWMainMenu (LockCheckScreen was popped)
    hmi.back()
    hmi.wait_for_screen("BMWMainMenu")


@pytest.mark.security_lock
@pytest.mark.fake_contacts
def test_03_lock_now_evicts_sensitive_screen_from_back_stack(hmi):
    hmi.set_security_lock(
        lock_enabled=True,
        pin="1357",
        skip_lock_check=False,
        clear_attempts=True,
    )
    hmi.go_root()
    hmi.wait_for_screen("LockCheckScreen")

    # Unlock and enter a sensitive screen (ContactsScreen)
    hmi.select(r"^Enter PIN\.\.\.$")
    hmi.wait_for(lambda s: s.keyboard_open, "numeric PIN keyboard")
    _enter_pin(hmi, "1357")
    hmi.wait_for_screen("BMWMainMenu")
    hmi.clear_notification()

    hmi.select(r"^Contacts$")
    hmi.wait_for_screen("ContactsScreen")
    assert "Sensitive" in list(hmi.state().security_lock.current_partitions)

    # Trigger Lock Now while on a sensitive screen: evicts ContactsScreen back to BMWMainMenu
    hmi.set_security_lock(trigger_lock_now=True)
    hmi.wait_for_screen("BMWMainMenu")
    state = hmi.state()
    assert state.security_lock.is_locked
    assert "ContactsScreen" not in list(state.back_stack)


@pytest.mark.security_lock
def test_04_bmw_car_door_unlock_transitions_lock_screen(hmi):
    hmi.set_security_lock(
        lock_enabled=True,
        unlock_on_car_unlock=True,
        skip_lock_check=False,
        clear_attempts=True,
    )
    hmi.go_root()
    hmi.wait_for_screen("LockCheckScreen")
    assert hmi.state().security_lock.is_locked

    # Simulated car door unlock immediately unlocks and transitions to BMWMainMenu
    hmi.set_security_lock(trigger_car_door_unlock=True)
    hmi.wait_for_screen("BMWMainMenu")
    assert not hmi.state().security_lock.is_locked
