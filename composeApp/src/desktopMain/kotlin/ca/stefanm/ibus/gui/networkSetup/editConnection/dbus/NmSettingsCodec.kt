package ca.stefanm.ibus.gui.networkSetup.editConnection.dbus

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
import org.freedesktop.dbus.types.UInt16
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.UUID

/**
 * Pure bidirectional codec between strongly typed [ConnectionProfile] domain models and
 * NetworkManager's `a{sa{sv}}` (`Map<String, Map<String, Variant<*>>>`) D-Bus settings map (#166).
 *
 * Uses modern `address-data` / `route-data` for IPv4 & IPv6, encodes `ipv4.dns` (`au` network-byte-order
 * uint32s) and `ipv6.dns` (`aay` 16-byte arrays), and preserves unrecognized sections and keys from
 * [ConnectionProfile.rawSettings] across round-trips.
 */
object NmSettingsCodec {

    const val SETTING_CONNECTION = "connection"
    const val SETTING_WIFI = "802-11-wireless"
    const val SETTING_WIFI_SECURITY = "802-11-wireless-security"
    const val SETTING_802_1X = "802-1x"
    const val SETTING_ETHERNET = "802-3-ethernet"
    const val SETTING_VLAN = "vlan"
    const val SETTING_BRIDGE = "bridge"
    const val SETTING_BOND = "bond"
    const val SETTING_WIREGUARD = "wireguard"
    const val SETTING_PPPOE = "pppoe"
    const val SETTING_IPV4 = "ipv4"
    const val SETTING_IPV6 = "ipv6"

    val SECRET_SECTIONS = listOf(SETTING_WIFI_SECURITY, SETTING_802_1X, SETTING_WIREGUARD, SETTING_PPPOE)

    fun decode(
        path: String?,
        settings: Map<String, Map<String, Variant<*>>>,
        activeDeviceName: String? = null,
    ): ConnectionProfile {
        val rawCopy = settings.mapValues { (_, inner) -> inner.toMap() }
        val conn = settings[SETTING_CONNECTION].orEmpty()
        val rawType = conn.str("type") ?: ConnectionType.ETHERNET.nmType
        val type = ConnectionType.fromNmType(rawType)
        val perms = conn.strList("permissions")
        val ownerUser = perms.firstOrNull { it.startsWith("user:") }
            ?.removePrefix("user:")
            ?.substringBefore(':')
            ?.takeIf { it.isNotEmpty() }

        val general = GeneralConnectionConfig(
            id = conn.str("id") ?: path ?: "Unnamed connection",
            uuid = conn.str("uuid") ?: UUID.randomUUID().toString(),
            rawType = rawType,
            interfaceName = conn.str("interface-name")?.takeIf { it.isNotBlank() },
            autoconnect = conn.bool("autoconnect") ?: true,
            autoconnectPriority = conn.int("autoconnect-priority") ?: 0,
            availableToAllUsers = perms.isEmpty(),
            ownerUser = ownerUser,
            metered = MeteredOption.fromNmValue(conn.int("metered")),
        )

        return ConnectionProfile(
            path = path,
            general = general,
            wifi = if (type == ConnectionType.WIFI) decodeWifi(settings) else null,
            ethernet = if (type == ConnectionType.ETHERNET) decodeEthernet(settings) else null,
            vlan = if (type == ConnectionType.VLAN) decodeVlan(settings) else null,
            bridge = if (type == ConnectionType.BRIDGE) decodeBridge(settings) else null,
            bond = if (type == ConnectionType.BOND) decodeBond(settings) else null,
            wireGuard = if (type == ConnectionType.WIREGUARD) decodeWireGuard(settings) else null,
            dsl = if (type == ConnectionType.DSL) decodeDsl(settings) else null,
            ipv4 = decodeIpv4(settings[SETTING_IPV4].orEmpty()),
            ipv6 = decodeIpv6(settings[SETTING_IPV6].orEmpty()),
            activeDeviceName = activeDeviceName,
            rawSettings = rawCopy,
        )
    }

    fun encode(profile: ConnectionProfile): MutableMap<String, MutableMap<String, Variant<*>>> {
        // Preserve any unrecognized sections & keys from original D-Bus settings.
        val out: MutableMap<String, MutableMap<String, Variant<*>>> = profile.rawSettings
            .mapValues { (_, inner) -> inner.toMutableMap() }
            .toMutableMap()

        // 1. connection section
        val conn = out.getOrPut(SETTING_CONNECTION) { mutableMapOf() }
        conn["id"] = Variant(profile.general.id.trim())
        conn["uuid"] = Variant(profile.general.uuid.ifBlank { UUID.randomUUID().toString() })
        conn["type"] = Variant(profile.general.rawType)
        conn["autoconnect"] = Variant(profile.general.autoconnect)
        if (profile.general.autoconnectPriority != 0) {
            conn["autoconnect-priority"] = Variant(profile.general.autoconnectPriority)
        } else {
            conn.remove("autoconnect-priority")
        }
        val iface = profile.general.interfaceName?.trim()?.takeIf { it.isNotEmpty() }
        if (iface != null) {
            conn["interface-name"] = Variant(iface)
        } else {
            conn.remove("interface-name")
        }
        if (profile.general.availableToAllUsers) {
            conn.remove("permissions")
        } else {
            val user = profile.general.ownerUser?.takeIf { it.isNotBlank() }
                ?: System.getProperty("user.name", "root")
            conn["permissions"] = Variant(listOf("user:$user:"), "as")
        }
        if (profile.general.metered != MeteredOption.AUTOMATIC) {
            conn["metered"] = Variant(profile.general.metered.nmValue)
        } else {
            conn.remove("metered")
        }

        // 2. Type-specific sections
        when (profile.connectionType) {
            ConnectionType.WIFI -> profile.wifi?.let { encodeWifi(out, it) }
            ConnectionType.ETHERNET -> profile.ethernet?.let { encodeEthernet(out, it) }
            ConnectionType.VLAN -> profile.vlan?.let { encodeVlan(out, it) }
            ConnectionType.BRIDGE -> profile.bridge?.let { encodeBridge(out, it) }
            ConnectionType.BOND -> profile.bond?.let { encodeBond(out, it) }
            ConnectionType.WIREGUARD -> profile.wireGuard?.let { encodeWireGuard(out, it) }
            ConnectionType.DSL -> profile.dsl?.let { encodeDsl(out, it) }
            else -> {}
        }

        // 3. IPv4 & IPv6 sections
        encodeIpv4(out.getOrPut(SETTING_IPV4) { mutableMapOf() }, profile.ipv4)
        encodeIpv6(out.getOrPut(SETTING_IPV6) { mutableMapOf() }, profile.ipv6)

        return out
    }

    // ---- Wi-Fi ----

    private fun decodeWifi(settings: Map<String, Map<String, Variant<*>>>): WifiConfig {
        val w = settings[SETTING_WIFI].orEmpty()
        val sec = settings[SETTING_WIFI_SECURITY].orEmpty()
        val eap = settings[SETTING_802_1X].orEmpty()
        val securityType = WifiSecurityType.fromNmKeyMgmt(sec.str("key-mgmt"))
        return WifiConfig(
            ssid = bytesToUtf8(w["ssid"]?.value).orEmpty(),
            mode = WifiMode.fromNmValue(w.str("mode")),
            bssid = bytesToMac(w["bssid"]?.value),
            band = WifiBand.fromNmValue(w.str("band")),
            channel = w.int("channel")?.takeIf { it > 0 },
            clonedMacAddress = w.str("cloned-mac-address")?.takeIf { it.isNotBlank() },
            mtu = w.int("mtu")?.takeIf { it > 0 },
            hidden = w.bool("hidden") ?: false,
            security = securityType,
            password = sec.str("psk").orEmpty(),
            wepKey = sec.str("wep-key0").orEmpty(),
            eapIdentity = eap.str("identity").orEmpty(),
            eapMethod = eap.strList("eap").firstOrNull() ?: "peap",
            eapPassword = eap.str("password").orEmpty(),
        )
    }

    private fun encodeWifi(out: MutableMap<String, MutableMap<String, Variant<*>>>, wifi: WifiConfig) {
        val w = out.getOrPut(SETTING_WIFI) { mutableMapOf() }
        w["ssid"] = Variant(wifi.ssid.toByteArray(Charsets.UTF_8))
        w["mode"] = Variant(wifi.mode.nmValue)
        val bssidBytes = wifi.bssid?.let(::macToBytes)
        if (bssidBytes != null) w["bssid"] = Variant(bssidBytes) else w.remove("bssid")
        if (wifi.band.nmValue != null) w["band"] = Variant(wifi.band.nmValue) else w.remove("band")
        if (wifi.channel != null && wifi.channel > 0) w["channel"] = Variant(UInt32(wifi.channel.toLong())) else w.remove("channel")
        val cloned = wifi.clonedMacAddress?.trim()?.takeIf { it.isNotEmpty() }
        if (cloned != null) w["cloned-mac-address"] = Variant(cloned) else w.remove("cloned-mac-address")
        if (wifi.mtu != null && wifi.mtu > 0) w["mtu"] = Variant(UInt32(wifi.mtu.toLong())) else w.remove("mtu")
        if (wifi.hidden) w["hidden"] = Variant(true) else w.remove("hidden")

        when (wifi.security) {
            WifiSecurityType.NONE -> {
                out.remove(SETTING_WIFI_SECURITY)
                out.remove(SETTING_802_1X)
            }
            WifiSecurityType.WPA_PSK, WifiSecurityType.SAE -> {
                val sec = out.getOrPut(SETTING_WIFI_SECURITY) { mutableMapOf() }
                sec["key-mgmt"] = Variant(wifi.security.nmKeyMgmt!!)
                sec.remove("wep-key0")
                sec.remove("wep-key-type")
                if (wifi.password.isNotEmpty()) {
                    sec["psk"] = Variant(wifi.password)
                    sec["psk-flags"] = Variant(UInt32(0))
                }
                out.remove(SETTING_802_1X)
            }
            WifiSecurityType.WEP -> {
                val sec = out.getOrPut(SETTING_WIFI_SECURITY) { mutableMapOf() }
                sec["key-mgmt"] = Variant("none")
                sec.remove("psk")
                sec.remove("psk-flags")
                if (wifi.wepKey.isNotEmpty()) {
                    sec["wep-key0"] = Variant(wifi.wepKey)
                    sec["wep-key-type"] = Variant(UInt32(1))
                    sec["wep-key-flags"] = Variant(UInt32(0))
                }
                out.remove(SETTING_802_1X)
            }
            WifiSecurityType.WPA_EAP -> {
                val sec = out.getOrPut(SETTING_WIFI_SECURITY) { mutableMapOf() }
                sec["key-mgmt"] = Variant("wpa-eap")
                sec.remove("psk")
                sec.remove("wep-key0")
                val eap = out.getOrPut(SETTING_802_1X) { mutableMapOf() }
                eap["eap"] = Variant(listOf(wifi.eapMethod.ifBlank { "peap" }), "as")
                if (wifi.eapIdentity.isNotBlank()) eap["identity"] = Variant(wifi.eapIdentity) else eap.remove("identity")
                if (wifi.eapPassword.isNotEmpty()) {
                    eap["password"] = Variant(wifi.eapPassword)
                    eap["password-flags"] = Variant(UInt32(0))
                }
            }
        }
    }

    // ---- Ethernet ----

    private fun decodeEthernet(settings: Map<String, Map<String, Variant<*>>>): EthernetConfig {
        val e = settings[SETTING_ETHERNET].orEmpty()
        val autoNeg = e.bool("auto-negotiate")
        val speed = e.int("speed")?.takeIf { it > 0 }
        val duplex = EthernetDuplex.fromNmValue(e.str("duplex"))
        val linkNeg = when {
            autoNeg == true -> LinkNegotiation.AUTOMATIC
            speed != null || duplex != EthernetDuplex.AUTOMATIC -> LinkNegotiation.MANUAL
            else -> LinkNegotiation.IGNORE
        }
        return EthernetConfig(
            macAddress = bytesToMac(e["mac-address"]?.value),
            clonedMacAddress = e.str("cloned-mac-address")?.takeIf { it.isNotBlank() },
            mtu = e.int("mtu")?.takeIf { it > 0 },
            linkNegotiation = linkNeg,
            speedMbps = speed,
            duplex = duplex,
            wakeOnLan = WakeOnLanOption.fromNmValue(e.int("wake-on-lan")),
        )
    }

    private fun encodeEthernet(out: MutableMap<String, MutableMap<String, Variant<*>>>, eth: EthernetConfig) {
        val e = out.getOrPut(SETTING_ETHERNET) { mutableMapOf() }
        val macBytes = eth.macAddress?.let(::macToBytes)
        if (macBytes != null) e["mac-address"] = Variant(macBytes) else e.remove("mac-address")
        val cloned = eth.clonedMacAddress?.trim()?.takeIf { it.isNotEmpty() }
        if (cloned != null) e["cloned-mac-address"] = Variant(cloned) else e.remove("cloned-mac-address")
        if (eth.mtu != null && eth.mtu > 0) e["mtu"] = Variant(UInt32(eth.mtu.toLong())) else e.remove("mtu")
        when (eth.linkNegotiation) {
            LinkNegotiation.IGNORE -> {
                e.remove("auto-negotiate")
                e.remove("speed")
                e.remove("duplex")
            }
            LinkNegotiation.AUTOMATIC -> {
                e["auto-negotiate"] = Variant(true)
                e.remove("speed")
                e.remove("duplex")
            }
            LinkNegotiation.MANUAL -> {
                e["auto-negotiate"] = Variant(false)
                if (eth.speedMbps != null && eth.speedMbps > 0) {
                    e["speed"] = Variant(UInt32(eth.speedMbps.toLong()))
                } else {
                    e.remove("speed")
                }
                if (eth.duplex.nmValue != null) {
                    e["duplex"] = Variant(eth.duplex.nmValue)
                } else {
                    e.remove("duplex")
                }
            }
        }
        if (eth.wakeOnLan != WakeOnLanOption.DEFAULT) {
            e["wake-on-lan"] = Variant(UInt32(eth.wakeOnLan.nmValue.toLong()))
        } else {
            e.remove("wake-on-lan")
        }
    }

    // ---- VLAN / Bridge / Bond / WireGuard / DSL ----

    private fun decodeVlan(settings: Map<String, Map<String, Variant<*>>>): VlanConfig {
        val v = settings[SETTING_VLAN].orEmpty()
        return VlanConfig(
            parent = v.str("parent").orEmpty(),
            id = v.int("id") ?: 1,
            flags = v.int("flags") ?: 1,
        )
    }

    private fun encodeVlan(out: MutableMap<String, MutableMap<String, Variant<*>>>, vlan: VlanConfig) {
        val v = out.getOrPut(SETTING_VLAN) { mutableMapOf() }
        v["parent"] = Variant(vlan.parent.trim())
        v["id"] = Variant(UInt32(vlan.id.coerceIn(0, 4094).toLong()))
        v["flags"] = Variant(UInt32(vlan.flags.coerceAtLeast(0).toLong()))
    }

    private fun decodeBridge(settings: Map<String, Map<String, Variant<*>>>): BridgeConfig {
        val b = settings[SETTING_BRIDGE].orEmpty()
        return BridgeConfig(
            stp = b.bool("stp") ?: true,
            priority = b.int("priority") ?: 32768,
            forwardDelay = b.int("forward-delay") ?: 15,
            helloTime = b.int("hello-time") ?: 2,
            maxAge = b.int("max-age") ?: 20,
            agingTime = b.int("ageing-time") ?: 300,
            slaves = b.strList("x-e39-slaves"),
        )
    }

    private fun encodeBridge(out: MutableMap<String, MutableMap<String, Variant<*>>>, bridge: BridgeConfig) {
        val b = out.getOrPut(SETTING_BRIDGE) { mutableMapOf() }
        b["stp"] = Variant(bridge.stp)
        b["priority"] = Variant(UInt32(bridge.priority.coerceAtLeast(0).toLong()))
        b["forward-delay"] = Variant(UInt32(bridge.forwardDelay.coerceAtLeast(2).toLong()))
        b["hello-time"] = Variant(UInt32(bridge.helloTime.coerceAtLeast(1).toLong()))
        b["max-age"] = Variant(UInt32(bridge.maxAge.coerceAtLeast(6).toLong()))
        b["ageing-time"] = Variant(UInt32(bridge.agingTime.coerceAtLeast(0).toLong()))
        if (bridge.slaves.isNotEmpty()) {
            b["x-e39-slaves"] = Variant(bridge.slaves, "as")
        } else {
            b.remove("x-e39-slaves")
        }
    }

    private fun decodeBond(settings: Map<String, Map<String, Variant<*>>>): BondConfig {
        val b = settings[SETTING_BOND].orEmpty()
        val opts = (b["options"]?.value as? Map<*, *>)
            ?.entries
            ?.mapNotNull { (k, v) -> (k as? String)?.let { ks -> (v as? String)?.let { vs -> ks to vs } } }
            ?.toMap()
            .orEmpty()
        return BondConfig(
            mode = BondMode.fromNmValue(opts["mode"]),
            miimon = opts["miimon"]?.toIntOrNull() ?: 100,
            updelay = opts["updelay"]?.toIntOrNull() ?: 0,
            downdelay = opts["downdelay"]?.toIntOrNull() ?: 0,
            slaves = b.strList("x-e39-slaves"),
        )
    }

    private fun encodeBond(out: MutableMap<String, MutableMap<String, Variant<*>>>, bond: BondConfig) {
        val b = out.getOrPut(SETTING_BOND) { mutableMapOf() }
        val opts = linkedMapOf(
            "mode" to bond.mode.nmValue,
            "miimon" to bond.miimon.coerceAtLeast(0).toString(),
        )
        if (bond.updelay > 0) opts["updelay"] = bond.updelay.toString()
        if (bond.downdelay > 0) opts["downdelay"] = bond.downdelay.toString()
        b["options"] = Variant(opts, "a{ss}")
        if (bond.slaves.isNotEmpty()) {
            b["x-e39-slaves"] = Variant(bond.slaves, "as")
        } else {
            b.remove("x-e39-slaves")
        }
    }

    private fun decodeWireGuard(settings: Map<String, Map<String, Variant<*>>>): WireGuardConfig {
        val wg = settings[SETTING_WIREGUARD].orEmpty()
        val rawPeers = (wg["peers"]?.value as? List<*>).orEmpty()
        val peers = rawPeers.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val typed = m.entries.mapNotNull { (k, v) ->
                (k as? String)?.let { key ->
                    val variant = v as? Variant<*> ?: return@let null
                    key to variant
                }
            }.toMap()
            val pubKey = typed.str("public-key") ?: return@mapNotNull null
            WireGuardPeer(
                publicKey = pubKey,
                allowedIps = typed.strList("allowed-ips"),
                endpoint = typed.str("endpoint")?.takeIf { it.isNotBlank() },
                presharedKey = typed.str("preshared-key")?.takeIf { it.isNotBlank() },
                persistentKeepalive = typed.int("persistent-keepalive")?.takeIf { it > 0 },
            )
        }
        return WireGuardConfig(
            privateKey = wg.str("private-key").orEmpty(),
            listenPort = wg.int("listen-port")?.takeIf { it > 0 },
            mtu = wg.int("mtu")?.takeIf { it > 0 },
            peers = peers,
        )
    }

    private fun encodeWireGuard(out: MutableMap<String, MutableMap<String, Variant<*>>>, wg: WireGuardConfig) {
        val s = out.getOrPut(SETTING_WIREGUARD) { mutableMapOf() }
        if (wg.privateKey.isNotBlank()) {
            s["private-key"] = Variant(wg.privateKey.trim())
            s["private-key-flags"] = Variant(UInt32(0))
        }
        if (wg.listenPort != null && wg.listenPort in 1..65535) {
            s["listen-port"] = Variant(UInt32(wg.listenPort.toLong()))
        } else {
            s.remove("listen-port")
        }
        if (wg.mtu != null && wg.mtu > 0) {
            s["mtu"] = Variant(UInt32(wg.mtu.toLong()))
        } else {
            s.remove("mtu")
        }
        if (wg.peers.isNotEmpty()) {
            val encodedPeers = wg.peers.map { peer ->
                buildMap<String, Variant<*>> {
                    put("public-key", Variant(peer.publicKey.trim()))
                    if (peer.allowedIps.isNotEmpty()) {
                        put("allowed-ips", Variant(peer.allowedIps, "as"))
                    }
                    peer.endpoint?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        put("endpoint", Variant(it))
                    }
                    peer.presharedKey?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        put("preshared-key", Variant(it))
                        put("preshared-key-flags", Variant(UInt32(0)))
                    }
                    peer.persistentKeepalive?.takeIf { it > 0 }?.let {
                        put("persistent-keepalive", Variant(UInt16(it.coerceAtMost(65535))))
                    }
                }
            }
            s["peers"] = Variant(encodedPeers, "aa{sv}")
        } else {
            s.remove("peers")
        }
    }

    private fun decodeDsl(settings: Map<String, Map<String, Variant<*>>>): DslConfig {
        val p = settings[SETTING_PPPOE].orEmpty()
        return DslConfig(
            username = p.str("username").orEmpty(),
            password = p.str("password").orEmpty(),
            service = p.str("service")?.takeIf { it.isNotBlank() },
            parent = p.str("parent")?.takeIf { it.isNotBlank() },
        )
    }

    private fun encodeDsl(out: MutableMap<String, MutableMap<String, Variant<*>>>, dsl: DslConfig) {
        val p = out.getOrPut(SETTING_PPPOE) { mutableMapOf() }
        p["username"] = Variant(dsl.username.trim())
        if (dsl.password.isNotEmpty()) {
            p["password"] = Variant(dsl.password)
            p["password-flags"] = Variant(UInt32(0))
        }
        dsl.service?.trim()?.takeIf { it.isNotEmpty() }?.let { p["service"] = Variant(it) } ?: p.remove("service")
        dsl.parent?.trim()?.takeIf { it.isNotEmpty() }?.let { p["parent"] = Variant(it) } ?: p.remove("parent")
    }

    // ---- IPv4 ----

    private fun decodeIpv4(ip4: Map<String, Variant<*>>): Ipv4Config {
        val addresses = decodeAddressData(ip4["address-data"]?.value)
        val routes = decodeRouteData(ip4["route-data"]?.value)
        val dns = decodeIpv4Dns(ip4["dns"]?.value)
        val mayFail = ip4.bool("may-fail") ?: true
        return Ipv4Config(
            method = Ipv4Method.fromNmValue(ip4.str("method")),
            addresses = addresses,
            gateway = ip4.str("gateway")?.takeIf { it.isNotBlank() },
            dnsServers = dns,
            dnsSearch = ip4.strList("dns-search"),
            routes = routes,
            ignoreAutoDns = ip4.bool("ignore-auto-dns") ?: false,
            ignoreAutoRoutes = ip4.bool("ignore-auto-routes") ?: false,
            neverDefault = ip4.bool("never-default") ?: false,
            requireIpv4 = !mayFail,
        )
    }

    private fun encodeIpv4(s: MutableMap<String, Variant<*>>, cfg: Ipv4Config) {
        s["method"] = Variant(cfg.method.nmValue)
        // Always clear legacy tuples so NetworkManager uses modern address-data / route-data cleanly.
        s.remove("addresses")
        s.remove("routes")

        if (cfg.method == Ipv4Method.DISABLED) {
            s.remove("address-data")
            s.remove("gateway")
            s.remove("dns")
            s.remove("dns-search")
            s.remove("route-data")
            s.remove("ignore-auto-dns")
            s.remove("ignore-auto-routes")
            s.remove("never-default")
            s.remove("may-fail")
            return
        }

        if (cfg.addresses.isNotEmpty()) {
            s["address-data"] = Variant(encodeAddressData(cfg.addresses), "aa{sv}")
        } else {
            s.remove("address-data")
        }
        val gw = cfg.gateway?.trim()?.takeIf { it.isNotEmpty() }
        if (gw != null) s["gateway"] = Variant(gw) else s.remove("gateway")

        val encodedDns = cfg.dnsServers.mapNotNull(::ipv4ToNmUInt32)
        if (encodedDns.isNotEmpty()) {
            s["dns"] = Variant(encodedDns, "au")
        } else {
            s.remove("dns")
        }
        if (cfg.dnsSearch.isNotEmpty()) {
            s["dns-search"] = Variant(cfg.dnsSearch, "as")
        } else {
            s.remove("dns-search")
        }
        if (cfg.routes.isNotEmpty()) {
            s["route-data"] = Variant(encodeRouteData(cfg.routes), "aa{sv}")
        } else {
            s.remove("route-data")
        }
        s["ignore-auto-dns"] = Variant(cfg.ignoreAutoDns)
        s["ignore-auto-routes"] = Variant(cfg.ignoreAutoRoutes)
        s["never-default"] = Variant(cfg.neverDefault)
        s["may-fail"] = Variant(!cfg.requireIpv4)
    }

    // ---- IPv6 ----

    private fun decodeIpv6(ip6: Map<String, Variant<*>>): Ipv6Config {
        val addresses = decodeAddressData(ip6["address-data"]?.value)
        val routes = decodeRouteData(ip6["route-data"]?.value)
        val dns = decodeIpv6Dns(ip6["dns"]?.value)
        val mayFail = ip6.bool("may-fail") ?: true
        return Ipv6Config(
            method = Ipv6Method.fromNmValue(ip6.str("method")),
            addresses = addresses,
            gateway = ip6.str("gateway")?.takeIf { it.isNotBlank() },
            dnsServers = dns,
            dnsSearch = ip6.strList("dns-search"),
            routes = routes,
            ignoreAutoDns = ip6.bool("ignore-auto-dns") ?: false,
            ignoreAutoRoutes = ip6.bool("ignore-auto-routes") ?: false,
            neverDefault = ip6.bool("never-default") ?: false,
            requireIpv6 = !mayFail,
            ip6Privacy = Ipv6Privacy.fromNmValue(ip6.int("ip6-privacy")),
        )
    }

    private fun encodeIpv6(s: MutableMap<String, Variant<*>>, cfg: Ipv6Config) {
        s["method"] = Variant(cfg.method.nmValue)
        s.remove("addresses")
        s.remove("routes")

        if (cfg.method == Ipv6Method.DISABLED || cfg.method == Ipv6Method.IGNORE) {
            s.remove("address-data")
            s.remove("gateway")
            s.remove("dns")
            s.remove("dns-search")
            s.remove("route-data")
            s.remove("ignore-auto-dns")
            s.remove("ignore-auto-routes")
            s.remove("never-default")
            s.remove("may-fail")
            s.remove("ip6-privacy")
            return
        }

        if (cfg.addresses.isNotEmpty()) {
            s["address-data"] = Variant(encodeAddressData(cfg.addresses), "aa{sv}")
        } else {
            s.remove("address-data")
        }
        val gw = cfg.gateway?.trim()?.takeIf { it.isNotEmpty() }
        if (gw != null) s["gateway"] = Variant(gw) else s.remove("gateway")

        val encodedDns = cfg.dnsServers.mapNotNull { IpValidators.ipv6BytesOrNull(it) }
        if (encodedDns.isNotEmpty()) {
            s["dns"] = Variant(encodedDns, "aay")
        } else {
            s.remove("dns")
        }
        if (cfg.dnsSearch.isNotEmpty()) {
            s["dns-search"] = Variant(cfg.dnsSearch, "as")
        } else {
            s.remove("dns-search")
        }
        if (cfg.routes.isNotEmpty()) {
            s["route-data"] = Variant(encodeRouteData(cfg.routes), "aa{sv}")
        } else {
            s.remove("route-data")
        }
        s["ignore-auto-dns"] = Variant(cfg.ignoreAutoDns)
        s["ignore-auto-routes"] = Variant(cfg.ignoreAutoRoutes)
        s["never-default"] = Variant(cfg.neverDefault)
        s["may-fail"] = Variant(!cfg.requireIpv6)
        if (cfg.ip6Privacy != Ipv6Privacy.DEFAULT) {
            s["ip6-privacy"] = Variant(cfg.ip6Privacy.nmValue)
        } else {
            s.remove("ip6-privacy")
        }
    }

    // ---- Shared address-data / route-data / DNS / MAC helpers ----

    private fun decodeAddressData(raw: Any?): List<IpAddressCidr> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val addr = unwrapString(m["address"]) ?: return@mapNotNull null
            val prefix = unwrapInt(m["prefix"]) ?: return@mapNotNull null
            IpAddressCidr(addr, prefix)
        }
    }

    private fun encodeAddressData(addresses: List<IpAddressCidr>): List<Map<String, Variant<*>>> =
        addresses.map { cidr ->
            mapOf(
                "address" to Variant(cidr.address),
                "prefix" to Variant(UInt32(cidr.prefix.toLong())),
            )
        }

    private fun decodeRouteData(raw: Any?): List<IpRoute> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val dest = unwrapString(m["dest"]) ?: return@mapNotNull null
            val prefix = unwrapInt(m["prefix"]) ?: return@mapNotNull null
            val nextHop = unwrapString(m["next-hop"])?.takeIf { it.isNotBlank() }
            val metric = unwrapLong(m["metric"])
            IpRoute(dest = dest, prefix = prefix, nextHop = nextHop, metric = metric)
        }
    }

    private fun encodeRouteData(routes: List<IpRoute>): List<Map<String, Variant<*>>> =
        routes.map { route ->
            buildMap {
                put("dest", Variant(route.dest))
                put("prefix", Variant(UInt32(route.prefix.toLong())))
                route.nextHop?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    put("next-hop", Variant(it))
                }
                route.metric?.takeIf { it >= 0L }?.let {
                    put("metric", Variant(UInt32(it)))
                }
            }
        }

    /**
     * NetworkManager stores `ipv4.dns` as `au` (uint32 in network byte order represented in host
     * little-endian order on x86/ARM, so `a.b.c.d` packs as `a | (b<<8) | (c<<16) | (d<<24)`).
     */
    fun ipv4ToNmUInt32(ip: String): UInt32? {
        val bytes = IpValidators.ipv4BytesOrNull(ip) ?: return null
        val packed = (bytes[0].toLong() and 0xFFL) or
            ((bytes[1].toLong() and 0xFFL) shl 8) or
            ((bytes[2].toLong() and 0xFFL) shl 16) or
            ((bytes[3].toLong() and 0xFFL) shl 24)
        return UInt32(packed)
    }

    fun nmUInt32ToIpv4(value: Long): String {
        val b0 = (value and 0xFFL).toByte()
        val b1 = ((value ushr 8) and 0xFFL).toByte()
        val b2 = ((value ushr 16) and 0xFFL).toByte()
        val b3 = ((value ushr 24) and 0xFFL).toByte()
        return InetAddress.getByAddress(byteArrayOf(b0, b1, b2, b3)).hostAddress
    }

    private fun decodeIpv4Dns(raw: Any?): List<String> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            when (entry) {
                is UInt32 -> nmUInt32ToIpv4(entry.toLong())
                is Number -> nmUInt32ToIpv4(entry.toLong() and 0xFFFFFFFFL)
                is String -> entry.takeIf { IpValidators.validateIpv4(it).isValid }
                else -> null
            }
        }
    }

    private fun decodeIpv6Dns(raw: Any?): List<String> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            val bytes = when (entry) {
                is ByteArray -> entry
                is List<*> -> entry.filterIsInstance<Number>().map { it.toByte() }.toByteArray()
                else -> null
            } ?: return@mapNotNull null
            if (bytes.size != 16) return@mapNotNull null
            runCatching { (InetAddress.getByAddress(bytes) as? Inet6Address)?.hostAddress }.getOrNull()
        }
    }

    fun macToBytes(mac: String): ByteArray? {
        if (!IpValidators.validateMacAddress(mac).isValid) return null
        val trimmed = mac.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(':')
        if (parts.size != 6) return null
        return parts.map { it.toInt(16).toByte() }.toByteArray()
    }

    fun bytesToMac(raw: Any?): String? {
        val bytes = when (raw) {
            is ByteArray -> raw
            is List<*> -> raw.filterIsInstance<Number>().map { it.toByte() }.toByteArray()
            is String -> return raw.takeIf { it.isNotBlank() }
            else -> null
        } ?: return null
        if (bytes.size != 6) return null
        return bytes.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
    }

    private fun bytesToUtf8(raw: Any?): String? = when (raw) {
        is ByteArray -> String(raw, Charsets.UTF_8)
        is List<*> -> String(raw.filterIsInstance<Number>().map { it.toByte() }.toByteArray(), Charsets.UTF_8)
        is String -> raw
        else -> null
    }

    private fun Map<String, Variant<*>>.str(key: String): String? = unwrapString(this[key])
    private fun Map<String, Variant<*>>.bool(key: String): Boolean? = this[key]?.value as? Boolean
    private fun Map<String, Variant<*>>.int(key: String): Int? = unwrapInt(this[key])
    private fun Map<String, Variant<*>>.strList(key: String): List<String> =
        (this[key]?.value as? List<*>)?.filterIsInstance<String>().orEmpty()

    private fun unwrapString(raw: Any?): String? = when (raw) {
        is Variant<*> -> raw.value as? String
        is String -> raw
        else -> null
    }

    private fun unwrapInt(raw: Any?): Int? = when (val v = if (raw is Variant<*>) raw.value else raw) {
        is Number -> v.toInt()
        else -> null
    }

    private fun unwrapLong(raw: Any?): Long? = when (val v = if (raw is Variant<*>) raw.value else raw) {
        is Number -> v.toLong()
        else -> null
    }
}
