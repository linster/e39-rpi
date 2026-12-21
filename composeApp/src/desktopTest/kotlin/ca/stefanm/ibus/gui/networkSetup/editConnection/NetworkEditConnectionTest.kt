package ca.stefanm.ibus.gui.networkSetup.editConnection

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.docs.NetworkScreenDocPartition
import ca.stefanm.ibus.gui.networkSetup.editConnection.dbus.NmSettingsCodec
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.BondConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.BondMode
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.BridgeConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionProfile
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionType
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.DslConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.EthernetConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.EthernetDuplex
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.GeneralConnectionConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpAddressCidr
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpFamily
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpRoute
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpValidators
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv4Config
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv4Method
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv6Config
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv6Method
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv6Privacy
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.LinkNegotiation
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.MeteredOption
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.VlanConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WakeOnLanOption
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiBand
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiMode
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiSecurityType
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WireGuardConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WireGuardPeer
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.FakeNetworkConnectionsRepository
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.ConnectionEditorScreen
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.ConnectionIpConfigScreen
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.ConnectionStaticRoutesScreen
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.EditConnectionScreen
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.test.runTest
import org.freedesktop.dbus.types.Variant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkEditConnectionTest {

    @Test
    fun `NmSettingsCodec round-trips Wi-Fi, IPv4, IPv6, DNS, static routes, and preserves unknown keys`() {
        val originalRaw: Map<String, Map<String, Variant<*>>> = mapOf(
            "connection" to mapOf(
                "timestamp" to Variant(1700000000L),
            ),
            "proxy" to mapOf(
                "method" to Variant(1),
                "pac-url" to Variant("http://proxy.lan/wpad.dat"),
            ),
            "ipv4" to mapOf(
                "dhcp-hostname" to Variant("e39-bmbt"),
            ),
        )

        val profile = ConnectionProfile(
            path = "/org/freedesktop/NetworkManager/Settings/42",
            general = GeneralConnectionConfig(
                id = "Garage 5G",
                uuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                rawType = ConnectionType.WIFI.nmType,
                interfaceName = "wlan0",
                autoconnect = true,
                autoconnectPriority = 25,
                availableToAllUsers = false,
                ownerUser = "stefan",
                metered = MeteredOption.NO,
            ),
            wifi = WifiConfig(
                ssid = "BMW-E39-WiFi",
                mode = WifiMode.INFRASTRUCTURE,
                bssid = "AA:BB:CC:DD:EE:FF",
                band = WifiBand.BAND_5GHZ,
                channel = 36,
                clonedMacAddress = "random",
                mtu = 1480,
                hidden = true,
                security = WifiSecurityType.SAE,
                password = "super-secure-wpa3-password",
            ),
            ipv4 = Ipv4Config(
                method = Ipv4Method.MANUAL,
                addresses = listOf(
                    IpAddressCidr("192.168.50.10", 24),
                    IpAddressCidr("10.10.0.5", 16),
                ),
                gateway = "192.168.50.1",
                dnsServers = listOf("1.1.1.1", "9.9.9.9"),
                dnsSearch = listOf("garage.lan", "home.arpa"),
                routes = listOf(
                    IpRoute("172.16.0.0", 12, nextHop = "192.168.50.254", metric = 150),
                    IpRoute("192.168.99.0", 24),
                ),
                ignoreAutoDns = true,
                ignoreAutoRoutes = true,
                neverDefault = true,
                requireIpv4 = true,
            ),
            ipv6 = Ipv6Config(
                method = Ipv6Method.MANUAL,
                addresses = listOf(IpAddressCidr("fd00:50::10", 64)),
                gateway = "fd00:50::1",
                dnsServers = listOf("2606:4700:4700::1111"),
                dnsSearch = listOf("v6.lan"),
                routes = listOf(IpRoute("fd00:99::", 48, nextHop = "fd00:50::2", metric = 200)),
                ignoreAutoDns = true,
                ignoreAutoRoutes = false,
                neverDefault = false,
                requireIpv6 = true,
                ip6Privacy = Ipv6Privacy.PREFER_TEMP,
            ),
            rawSettings = originalRaw,
        )

        val encoded = NmSettingsCodec.encode(profile)

        // Verify unknown section & keys were preserved
        assertEquals(1700000000L, encoded["connection"]?.get("timestamp")?.value)
        assertEquals("http://proxy.lan/wpad.dat", encoded["proxy"]?.get("pac-url")?.value)
        assertEquals("e39-bmbt", encoded["ipv4"]?.get("dhcp-hostname")?.value)

        // Verify IPv4 DNS uint32 network-byte-order packing (1.2.3.4 -> 0x04030201)
        assertEquals(0x04030201L, NmSettingsCodec.ipv4ToNmUInt32("1.2.3.4")!!.toLong())
        assertEquals("1.2.3.4", NmSettingsCodec.nmUInt32ToIpv4(0x04030201L))

        val decoded = NmSettingsCodec.decode(profile.path, encoded, activeDeviceName = "wlan0")
        assertEquals(profile.general, decoded.general)
        assertEquals(profile.wifi, decoded.wifi)
        assertEquals(profile.ipv4, decoded.ipv4)
        assertEquals(profile.ipv6.method, decoded.ipv6.method)
        assertEquals(profile.ipv6.addresses, decoded.ipv6.addresses)
        assertEquals(profile.ipv6.gateway, decoded.ipv6.gateway)
        assertEquals(profile.ipv6.dnsSearch, decoded.ipv6.dnsSearch)
        assertEquals(profile.ipv6.routes, decoded.ipv6.routes)
        assertEquals(profile.ipv6.ignoreAutoDns, decoded.ipv6.ignoreAutoDns)
        assertEquals(profile.ipv6.requireIpv6, decoded.ipv6.requireIpv6)
        assertEquals(Ipv6Privacy.PREFER_TEMP, decoded.ipv6.ip6Privacy)
        assertEquals(1, decoded.ipv6.dnsServers.size)
        assertEquals("wlan0", decoded.activeDeviceName)
    }

    @Test
    fun `NmSettingsCodec round-trips Ethernet, VLAN, Bridge, Bond, WireGuard, and DSL profiles`() {
        val eth = ConnectionProfile(
            path = "/nm/eth",
            general = GeneralConnectionConfig(id = "Shop LAN", rawType = ConnectionType.ETHERNET.nmType),
            ethernet = EthernetConfig(
                macAddress = "00:11:22:33:44:55",
                clonedMacAddress = "preserve",
                mtu = 9000,
                linkNegotiation = LinkNegotiation.MANUAL,
                speedMbps = 1000,
                duplex = EthernetDuplex.FULL,
                wakeOnLan = WakeOnLanOption.MAGIC,
            ),
        )
        val decodedEth = NmSettingsCodec.decode(eth.path, NmSettingsCodec.encode(eth))
        assertEquals(eth.ethernet, decodedEth.ethernet)

        val vlan = ConnectionProfile(
            path = "/nm/vlan",
            general = GeneralConnectionConfig(id = "VLAN 42", rawType = ConnectionType.VLAN.nmType),
            vlan = VlanConfig(parent = "eth0", id = 42, flags = 1),
        )
        assertEquals(vlan.vlan, NmSettingsCodec.decode(vlan.path, NmSettingsCodec.encode(vlan)).vlan)

        val bridge = ConnectionProfile(
            path = "/nm/br",
            general = GeneralConnectionConfig(id = "br0", rawType = ConnectionType.BRIDGE.nmType),
            bridge = BridgeConfig(stp = true, priority = 4096, forwardDelay = 10, helloTime = 2, maxAge = 18, agingTime = 250, slaves = listOf("eth0", "usb0")),
        )
        assertEquals(bridge.bridge, NmSettingsCodec.decode(bridge.path, NmSettingsCodec.encode(bridge)).bridge)

        val bond = ConnectionProfile(
            path = "/nm/bond",
            general = GeneralConnectionConfig(id = "bond0", rawType = ConnectionType.BOND.nmType),
            bond = BondConfig(mode = BondMode.IEEE_802_3AD, miimon = 200, updelay = 100, downdelay = 100, slaves = listOf("eth0")),
        )
        assertEquals(bond.bond, NmSettingsCodec.decode(bond.path, NmSettingsCodec.encode(bond)).bond)

        val wg = ConnectionProfile(
            path = "/nm/wg",
            general = GeneralConnectionConfig(id = "Road Warrior", rawType = ConnectionType.WIREGUARD.nmType, interfaceName = "wg0"),
            wireGuard = WireGuardConfig(
                privateKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                listenPort = 51820,
                mtu = 1420,
                peers = listOf(
                    WireGuardPeer(
                        publicKey = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
                        allowedIps = listOf("10.0.0.0/24", "fd00::/64"),
                        endpoint = "gw.example.org:51820",
                        presharedKey = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=",
                        persistentKeepalive = 25,
                    )
                ),
            ),
        )
        assertEquals(wg.wireGuard, NmSettingsCodec.decode(wg.path, NmSettingsCodec.encode(wg)).wireGuard)

        val dsl = ConnectionProfile(
            path = "/nm/dsl",
            general = GeneralConnectionConfig(id = "Home DSL", rawType = ConnectionType.DSL.nmType),
            dsl = DslConfig(username = "user@isp", password = "secret", service = "fiber", parent = "eth0"),
        )
        assertEquals(dsl.dsl, NmSettingsCodec.decode(dsl.path, NmSettingsCodec.encode(dsl)).dsl)
    }

    @Test
    fun `IpValidators validates IPv4, IPv6, CIDR, routes, MAC, MTU, VLAN, passwords, and WireGuard keys`() {
        assertTrue(IpValidators.validateIpv4("192.168.1.50").isValid)
        assertFalse(IpValidators.validateIpv4("256.1.1.1").isValid)
        assertFalse(IpValidators.validateIpv4("192.168.01.1").isValid)
        assertFalse(IpValidators.validateIpv4("example.com").isValid)

        assertEquals(IpAddressCidr("192.168.1.50", 24), IpValidators.parseIpv4Cidr("192.168.1.50/24").getOrThrow())
        assertTrue(IpValidators.parseIpv4Cidr("192.168.1.50/33").isFailure)
        assertTrue(IpValidators.parseIpv4Cidr("192.168.1.50").isFailure)

        assertTrue(IpValidators.validateIpv6("fd00::10").isValid)
        assertTrue(IpValidators.validateIpv6("2606:4700:4700::1111").isValid)
        assertFalse(IpValidators.validateIpv6("fd00:::10").isValid)
        assertFalse(IpValidators.validateIpv6("not-an-ip").isValid)

        assertEquals(IpAddressCidr("fd00::10", 64), IpValidators.parseIpv6Cidr("fd00::10/64").getOrThrow())
        assertTrue(IpValidators.parseIpv6Cidr("fd00::10/129").isFailure)

        val r4 = IpValidators.parseRoute(IpFamily.IPV4, "10.0.0.0/8", "192.168.1.1", "100").getOrThrow()
        assertEquals(IpRoute("10.0.0.0", 8, "192.168.1.1", 100L), r4)
        assertTrue(IpValidators.parseRoute(IpFamily.IPV4, "10.0.0.0/8", "bad-hop", "100").isFailure)
        assertTrue(IpValidators.parseRoute(IpFamily.IPV4, "10.0.0.0/8", "192.168.1.1", "-5").isFailure)

        val r6 = IpValidators.parseRoute(IpFamily.IPV6, "fd00:20::/64", "fd00:10::1", "50").getOrThrow()
        assertEquals(IpRoute("fd00:20::", 64, "fd00:10::1", 50L), r6)

        assertTrue(IpValidators.validateMacAddress("AA:BB:CC:DD:EE:FF").isValid)
        assertFalse(IpValidators.validateMacAddress("random", allowClonedKeywords = false).isValid)
        assertTrue(IpValidators.validateMacAddress("random", allowClonedKeywords = true).isValid)

        assertTrue(IpValidators.validateMtu("1500").isValid)
        assertFalse(IpValidators.validateMtu("42").isValid)
        assertTrue(IpValidators.validateVlanId("4094").isValid)
        assertFalse(IpValidators.validateVlanId("4095").isValid)

        assertTrue(IpValidators.validateWifiPassword(WifiSecurityType.WPA_PSK, "12345678").isValid)
        assertFalse(IpValidators.validateWifiPassword(WifiSecurityType.WPA_PSK, "short").isValid)
        assertTrue(IpValidators.validateWifiPassword(WifiSecurityType.SAE, "x").isValid)
        assertTrue(IpValidators.validateWireGuardKey("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=").isValid)
        assertFalse(IpValidators.validateWireGuardKey("too-short").isValid)

        // Manual IPv4 without addresses must fail cross-section validation
        val badManual = ConnectionProfile.createDefault(ConnectionType.ETHERNET).copy(
            ipv4 = Ipv4Config(method = Ipv4Method.MANUAL, addresses = emptyList()),
        )
        assertNotNull(IpValidators.validateProfileForSave(badManual))
        assertNull(IpValidators.validateProfileForSave(badManual.copy(ipv4 = badManual.ipv4.copy(addresses = listOf(IpAddressCidr("192.168.1.2", 24))))))
    }

    @Test
    fun `FakeNetworkConnectionsRepository supports full CRUD, reapply tracking, and reset`() = runTest {
        val fake = FakeNetworkConnectionsRepository(StdOutLogger())
        assertTrue(fake.isFake)
        assertEquals(4, fake.profiles.value.size)

        val created = fake.addProfile(
            ConnectionProfile.createDefault(ConnectionType.ETHERNET).copy(
                general = GeneralConnectionConfig(id = "Test LAN", rawType = ConnectionType.ETHERNET.nmType),
            )
        ).getOrThrow()
        assertNotNull(created.path)
        assertEquals(5, fake.profiles.value.size)

        val updated = fake.updateProfile(
            created.copy(
                ipv4 = Ipv4Config(
                    method = Ipv4Method.MANUAL,
                    addresses = listOf(IpAddressCidr("10.1.2.3", 24)),
                    gateway = "10.1.2.1",
                )
            ),
            reapplyToActiveDevice = true,
        ).getOrThrow()
        assertEquals(Ipv4Method.MANUAL, updated.ipv4.method)
        assertEquals(1, fake.reapplyCount)
        assertEquals(created.path, fake.lastReappliedPath)

        fake.renameProfile(created.path!!, "Renamed LAN").getOrThrow()
        assertEquals("Renamed LAN", fake.getProfile(created.path!!).getOrThrow().general.id)

        fake.setAutoconnect(created.path!!, false).getOrThrow()
        assertFalse(fake.getProfile(created.path!!).getOrThrow().general.autoconnect)

        fake.deleteProfile(created.path!!).getOrThrow()
        assertEquals(4, fake.profiles.value.size)

        fake.reset()
        assertEquals(0, fake.reapplyCount)
        assertNull(fake.lastReappliedPath)
        assertEquals(4, fake.profiles.value.size)
    }

    @Test
    fun `all network edit screens carry ScreenDoc partition and AutoDiscover registration`() {
        val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
        listOf(
            EditConnectionScreen::class.java,
            ConnectionEditorScreen::class.java,
            ConnectionIpConfigScreen::class.java,
            ConnectionStaticRoutesScreen::class.java,
        ).forEach { clazz ->
            assertNotNull("Missing @ScreenDoc on ${clazz.simpleName}", clazz.getAnnotation(ScreenDoc::class.java))
            assertNotNull("Missing @NetworkScreenDocPartition on ${clazz.simpleName}", clazz.getAnnotation(NetworkScreenDocPartition::class.java))
            assertTrue("${clazz.simpleName} missing from AutoDiscoveredNodesRegistry", clazz in discovered)
        }
    }
}
