"""NetworkManager Edit Connection full nmtui-edit parity (#166):
- Exercises EditConnectionScreen (list + Add a connection... + Cancel-default Delete confirmation),
  ConnectionEditorScreen (General, Wi-Fi/Ethernet link & security, Save & Reapply),
  ConnectionIpConfigScreen (IPv4 & IPv6 method, CIDR addresses, gateway, DNS, flags, IPv6 privacy),
  ConnectionStaticRoutesScreen (Destination/Prefix, Next Hop, Metric), and
  NetworkConnectionsDebugWindow.
- Verified at E39 (400x234) and CardputerZero (320x170).
"""

import pytest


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


def _enter_text(hmi, text: str):
    """Type into the open keyboard using hardware keys on CardputerZero or rotary OSK on E39."""
    if hmi.state().machine_type == "CARDPUTER_ZERO":
        _send_hw_text(hmi, text)
    else:
        hmi.type_text(text)
    hmi.wait_idle(from_now=True)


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


def _exercise_edit_connection(hmi, suffix: str):
    assert hmi.state().fake_network_connections, "local uitest should run with networkConfig.useFakeData=true"
    hmi.reset_fake_network_connections()
    try:
        # 1. Open EditConnectionScreen and verify seeded profiles + Add a connection...
        hmi.go("EditConnectionScreen")
        hmi.wait_for_screen("EditConnectionScreen")
        hmi.wait_idle(from_now=True)
        list_texts = [n.text for n in hmi.texts()]
        assert any("Home Wi-Fi (Wi-Fi)" in t for t in list_texts), list_texts
        assert any("Workshop Ethernet (Ethernet)" in t for t in list_texts), list_texts
        assert any("BMW WireGuard VPN (WireGuard)" in t for t in list_texts), list_texts
        assert any("Add a connection" in t for t in list_texts), list_texts
        hmi.shot(f"nm-list-{suffix}")

        # 2. Edit existing Wi-Fi connection (Home Wi-Fi) -> inspect full editor -> Save & Reapply
        hmi.select(r"Home Wi-Fi \(Wi-Fi\)")
        hmi.wait_for(lambda s: s.side_pane_open, "connection side pane")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Edit Settings")
        hmi.wait_for_screen("ConnectionEditorScreen")
        hmi.wait_idle(from_now=True)
        editor_texts = [n.text for n in hmi.texts()]
        assert any("E39-Garage-5G" in t for t in editor_texts), editor_texts
        assert any("IPv4 Configuration" in t for t in editor_texts), editor_texts
        hmi.shot(f"nm-wifi-editor-{suffix}")

        # Save & Reapply records reapply on FakeNetworkConnectionsRepository
        hmi.select(r"^Save & Reapply")
        hmi.wait_for_screen("EditConnectionScreen")
        hmi.wait_idle(from_now=True)
        hmi.clear_notification()
        assert hmi.state().network_connections.reapply_count == 1

        # 3. Add a new Ethernet connection with Manual IPv4, Gateway, DNS, Static Route & IPv6 privacy
        hmi.select(r"^Add a connection")
        hmi.wait_for(lambda s: s.side_pane_open, "new connection type pane")
        hmi.wait_idle(from_now=True)
        hmi.shot(f"nm-add-type-{suffix}")
        hmi.select(r"^Ethernet$")
        hmi.wait_for_screen("ConnectionEditorScreen")
        hmi.wait_idle(from_now=True)

        # Rename new profile to "Track LAN"
        hmi.select(r"^Profile name")
        hmi.wait_for(lambda s: s.keyboard_open, "profile name keyboard")
        _clear_and_enter_text(hmi, len("Ethernet connection 1"), "Track LAN")

        # Open IPv4 Configuration
        hmi.select(r"^IPv4 Configuration")
        hmi.wait_for_screen("ConnectionIpConfigScreen")
        hmi.wait_idle(from_now=True)

        # Switch Method -> Manual
        hmi.select(r"^Method")
        hmi.wait_for(lambda s: s.side_pane_open, "ipv4 method pane")
        hmi.select(r"Manual")
        hmi.wait_idle(from_now=True)

        # Add CIDR address 192.168.55.10/24
        hmi.select(r"^Addresses")
        hmi.wait_for(lambda s: s.side_pane_open, "ipv4 addresses pane")
        hmi.select(r"^Add Address")
        hmi.wait_for(lambda s: s.keyboard_open, "cidr keyboard")
        _enter_text(hmi, "192.168.55.10/24")

        # Set Gateway 192.168.55.1
        hmi.select(r"^Gateway")
        hmi.wait_for(lambda s: s.keyboard_open, "gateway keyboard")
        _enter_text(hmi, "192.168.55.1")

        # Add DNS server 1.1.1.1
        hmi.select(r"^DNS servers")
        hmi.wait_for(lambda s: s.side_pane_open, "dns pane")
        hmi.select(r"^Add DNS Server")
        hmi.wait_for(lambda s: s.keyboard_open, "dns keyboard")
        _enter_text(hmi, "1.1.1.1")

        # Toggle Require IPv4 addressing
        hmi.select(r"^Require IPv4 addressing")
        hmi.wait_idle(from_now=True)
        hmi.shot(f"nm-ipv4-{suffix}")

        # Open Static Routes and add 10.55.0.0/16 via 192.168.55.1
        hmi.select(r"^Static routes")
        hmi.wait_for_screen("ConnectionStaticRoutesScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Add Static Route")
        hmi.wait_for(lambda s: s.keyboard_open, "route dest keyboard")
        _enter_text(hmi, "10.55.0.0/16")
        hmi.wait_for(lambda s: s.side_pane_open, "route detail pane")
        hmi.select(r"^Edit Next Hop$")
        hmi.wait_for(lambda s: s.keyboard_open, "route hop keyboard")
        _enter_text(hmi, "192.168.55.1")
        hmi.shot(f"nm-static-routes-{suffix}")

        # Back to IPv4 -> Back to ConnectionEditorScreen
        hmi.select(r"^Go Back$")
        hmi.wait_for_screen("ConnectionIpConfigScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Go Back$")
        hmi.wait_for_screen("ConnectionEditorScreen")
        hmi.wait_idle(from_now=True)

        # Open IPv6 Configuration -> set IPv6 privacy -> screenshot -> Back
        hmi.select(r"^IPv6 Configuration")
        hmi.wait_for_screen("ConnectionIpConfigScreen")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^IPv6 privacy")
        hmi.wait_for(lambda s: s.side_pane_open, "ipv6 privacy pane")
        hmi.select(r"prefer temporary")
        hmi.wait_idle(from_now=True)
        hmi.shot(f"nm-ipv6-{suffix}")
        hmi.select(r"^Go Back$")
        hmi.wait_for_screen("ConnectionEditorScreen")
        hmi.wait_idle(from_now=True)

        # Save New Connection
        hmi.select(r"^Save New Connection$")
        hmi.wait_for_screen("EditConnectionScreen")
        hmi.wait_idle(from_now=True)
        hmi.clear_notification()

        profiles = hmi.state().network_connections.profiles
        track = next((p for p in profiles if p.id == "Track LAN"), None)
        assert track is not None, [p.id for p in profiles]
        assert track.ipv4_method == "manual", track
        assert track.ipv4_address_count == 1, track
        assert track.ipv4_route_count == 1, track

        # 4. Delete Track LAN: verify Cancel is default-selected first, then actually delete
        hmi.select(r"Track LAN \(Ethernet\)")
        hmi.wait_for(lambda s: s.side_pane_open, "track lan pane")
        hmi.select(r"^Delete$")
        hmi.wait_idle(from_now=True)
        assert hmi.selected() == "Cancel", f"Delete confirmation must default safely to Cancel, got {hmi.selected()!r}"
        hmi.shot(f"nm-delete-confirm-{suffix}")
        # Press Cancel -> stays on connection pane, Track LAN still exists
        hmi.press()
        hmi.wait_idle(from_now=True)
        assert any(p.id == "Track LAN" for p in hmi.state().network_connections.profiles)

        # Now confirm Delete
        hmi.select(r"^Delete$")
        hmi.wait_idle(from_now=True)
        hmi.select(r"^Delete$")
        hmi.wait_for(lambda s: not s.side_pane_open, "side pane closes after delete")
        hmi.wait_idle(from_now=True)
        hmi.clear_notification()
        assert not any(p.id == "Track LAN" for p in hmi.state().network_connections.profiles)
    finally:
        hmi.reset_fake_network_connections()


def test_edit_connection_full_e39(hmi):
    if hmi.state().machine_type != "E39":
        pytest.skip("runs on default --machine-type e39")
    _exercise_edit_connection(hmi, suffix="e39-400x234")


def test_edit_connection_full_cardputer(hmi):
    if hmi.state().machine_type != "CARDPUTER_ZERO":
        pytest.skip("run with --machine-type cardputer-zero --display cardputer-zero --dev-zoom 1.0")
    _exercise_edit_connection(hmi, suffix="cardputer-320x170")
