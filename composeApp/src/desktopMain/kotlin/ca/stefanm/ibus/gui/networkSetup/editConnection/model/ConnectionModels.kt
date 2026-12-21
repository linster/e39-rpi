package ca.stefanm.ibus.gui.networkSetup.editConnection.model

import org.freedesktop.dbus.types.Variant
import java.util.UUID

/**
 * Strongly typed NetworkManager connection types covering `nmtui-edit` parity (#166).
 */
enum class ConnectionType(
    val nmType: String,
    val label: String,
    val creatable: Boolean = true,
) {
    WIFI("802-11-wireless", "Wi-Fi", creatable = true),
    ETHERNET("802-3-ethernet", "Ethernet", creatable = true),
    WIREGUARD("wireguard", "WireGuard", creatable = true),
    VLAN("vlan", "VLAN", creatable = true),
    BRIDGE("bridge", "Bridge", creatable = true),
    BOND("bond", "Bond", creatable = true),
    DSL("pppoe", "DSL / PPPoE", creatable = true),
    BLUETOOTH("bluetooth", "Bluetooth", creatable = false),
    VPN("vpn", "VPN", creatable = false),
    GSM("gsm", "Mobile (GSM)", creatable = false),
    CDMA("cdma", "Mobile (CDMA)", creatable = false),
    LOOPBACK("loopback", "Loopback", creatable = false),
    OTHER("generic", "Other", creatable = false);

    companion object {
        val CREATABLE: List<ConnectionType> = entries.filter { it.creatable }

        fun fromNmType(raw: String): ConnectionType =
            entries.firstOrNull { it.nmType.equals(raw.trim(), ignoreCase = true) } ?: OTHER

        fun prettyLabel(raw: String): String {
            val known = entries.firstOrNull { it.nmType.equals(raw.trim(), ignoreCase = true) }
            return known?.label ?: raw
        }
    }
}

enum class MeteredOption(val nmValue: Int, val label: String) {
    AUTOMATIC(0, "Automatic"),
    YES(1, "Yes"),
    NO(2, "No");

    companion object {
        fun fromNmValue(v: Int?): MeteredOption =
            entries.firstOrNull { it.nmValue == v } ?: AUTOMATIC
    }
}

enum class WifiMode(val nmValue: String, val label: String) {
    INFRASTRUCTURE("infrastructure", "Client"),
    AP("ap", "Access Point"),
    ADHOC("adhoc", "Ad-Hoc");

    companion object {
        fun fromNmValue(v: String?): WifiMode =
            entries.firstOrNull { it.nmValue.equals(v, ignoreCase = true) } ?: INFRASTRUCTURE
    }
}

enum class WifiBand(val nmValue: String?, val label: String) {
    AUTOMATIC(null, "Automatic"),
    BAND_5GHZ("a", "5 GHz (a)"),
    BAND_24GHZ("bg", "2.4 GHz (b/g)");

    companion object {
        fun fromNmValue(v: String?): WifiBand =
            entries.firstOrNull { it.nmValue != null && it.nmValue.equals(v, ignoreCase = true) } ?: AUTOMATIC
    }
}

enum class WifiSecurityType(val nmKeyMgmt: String?, val label: String) {
    NONE(null, "None"),
    WPA_PSK("wpa-psk", "WPA & WPA2 Personal"),
    SAE("sae", "WPA3 Personal (SAE)"),
    WEP("none", "WEP"),
    WPA_EAP("wpa-eap", "WPA/WPA2/WPA3 Enterprise");

    val needsPassword: Boolean
        get() = this == WPA_PSK || this == SAE || this == WEP || this == WPA_EAP

    companion object {
        fun fromNmKeyMgmt(v: String?): WifiSecurityType = when (v?.lowercase()) {
            null, "" -> NONE
            "wpa-psk" -> WPA_PSK
            "sae" -> SAE
            "none" -> WEP
            "wpa-eap" -> WPA_EAP
            else -> WPA_PSK
        }
    }
}

enum class LinkNegotiation(val label: String) {
    IGNORE("Ignore"),
    AUTOMATIC("Automatic"),
    MANUAL("Manual"),
}

enum class EthernetDuplex(val nmValue: String?, val label: String) {
    AUTOMATIC(null, "Automatic"),
    FULL("full", "Full"),
    HALF("half", "Half");

    companion object {
        fun fromNmValue(v: String?): EthernetDuplex =
            entries.firstOrNull { it.nmValue != null && it.nmValue.equals(v, ignoreCase = true) } ?: AUTOMATIC
    }
}

enum class WakeOnLanOption(val nmValue: Int, val label: String) {
    DEFAULT(1, "Default"),
    IGNORE(32768, "Ignore"),
    MAGIC(64, "Magic Packet");

    companion object {
        fun fromNmValue(v: Int?): WakeOnLanOption = when (v) {
            null, 1 -> DEFAULT
            32768 -> IGNORE
            64 -> MAGIC
            else -> if ((v and 64) != 0) MAGIC else DEFAULT
        }
    }
}

enum class BondMode(val nmValue: String, val label: String) {
    BALANCE_RR("balance-rr", "Round-Robin (0)"),
    ACTIVE_BACKUP("active-backup", "Active-Backup (1)"),
    BALANCE_XOR("balance-xor", "XOR (2)"),
    BROADCAST("broadcast", "Broadcast (3)"),
    IEEE_802_3AD("802.3ad", "802.3ad LACP (4)"),
    BALANCE_TLB("balance-tlb", "Adaptive TLB (5)"),
    BALANCE_ALB("balance-alb", "Adaptive ALB (6)");

    companion object {
        fun fromNmValue(v: String?): BondMode =
            entries.firstOrNull { it.nmValue.equals(v, ignoreCase = true) } ?: BALANCE_RR
    }
}

enum class IpFamily(val label: String) {
    IPV4("IPv4"),
    IPV6("IPv6"),
}

enum class Ipv4Method(val nmValue: String, val label: String) {
    AUTO("auto", "Automatic (DHCP)"),
    MANUAL("manual", "Manual"),
    LINK_LOCAL("link-local", "Link-Local"),
    SHARED("shared", "Shared"),
    DISABLED("disabled", "Disabled");

    companion object {
        fun fromNmValue(v: String?): Ipv4Method =
            entries.firstOrNull { it.nmValue.equals(v, ignoreCase = true) } ?: AUTO
    }
}

enum class Ipv6Method(val nmValue: String, val label: String) {
    AUTO("auto", "Automatic"),
    DHCP("dhcp", "DHCP"),
    MANUAL("manual", "Manual"),
    LINK_LOCAL("link-local", "Link-Local"),
    SHARED("shared", "Shared"),
    IGNORE("ignore", "Ignore"),
    DISABLED("disabled", "Disabled");

    companion object {
        fun fromNmValue(v: String?): Ipv6Method =
            entries.firstOrNull { it.nmValue.equals(v, ignoreCase = true) } ?: AUTO
    }
}

enum class Ipv6Privacy(val nmValue: Int, val label: String) {
    DEFAULT(-1, "Default"),
    DISABLED(0, "Disabled"),
    PREFER_PUBLIC(1, "Enabled (prefer public)"),
    PREFER_TEMP(2, "Enabled (prefer temporary)");

    companion object {
        fun fromNmValue(v: Int?): Ipv6Privacy =
            entries.firstOrNull { it.nmValue == v } ?: DEFAULT
    }
}

data class IpAddressCidr(
    val address: String,
    val prefix: Int,
) {
    fun toCidrString(): String = "$address/$prefix"
}

data class IpRoute(
    val dest: String,
    val prefix: Int,
    val nextHop: String? = null,
    val metric: Long? = null,
) {
    fun toDisplayString(): String = buildString {
        append("$dest/$prefix")
        if (!nextHop.isNullOrBlank()) append(" via $nextHop")
        if (metric != null) append(" metric $metric")
    }
}

data class Ipv4Config(
    val method: Ipv4Method = Ipv4Method.AUTO,
    val addresses: List<IpAddressCidr> = emptyList(),
    val gateway: String? = null,
    val dnsServers: List<String> = emptyList(),
    val dnsSearch: List<String> = emptyList(),
    val routes: List<IpRoute> = emptyList(),
    val ignoreAutoDns: Boolean = false,
    val ignoreAutoRoutes: Boolean = false,
    val neverDefault: Boolean = false,
    val requireIpv4: Boolean = false,
) {
    fun summaryLabel(): String = buildString {
        append(method.label)
        if (addresses.isNotEmpty()) {
            append(" (${addresses.first().toCidrString()}")
            if (addresses.size > 1) append(" +${addresses.size - 1}")
            append(")")
        }
    }
}

data class Ipv6Config(
    val method: Ipv6Method = Ipv6Method.AUTO,
    val addresses: List<IpAddressCidr> = emptyList(),
    val gateway: String? = null,
    val dnsServers: List<String> = emptyList(),
    val dnsSearch: List<String> = emptyList(),
    val routes: List<IpRoute> = emptyList(),
    val ignoreAutoDns: Boolean = false,
    val ignoreAutoRoutes: Boolean = false,
    val neverDefault: Boolean = false,
    val requireIpv6: Boolean = false,
    val ip6Privacy: Ipv6Privacy = Ipv6Privacy.DEFAULT,
) {
    fun summaryLabel(): String = buildString {
        append(method.label)
        if (addresses.isNotEmpty()) {
            append(" (${addresses.first().toCidrString()}")
            if (addresses.size > 1) append(" +${addresses.size - 1}")
            append(")")
        }
    }
}

data class GeneralConnectionConfig(
    val id: String,
    val uuid: String = UUID.randomUUID().toString(),
    val rawType: String,
    val interfaceName: String? = null,
    val autoconnect: Boolean = true,
    val autoconnectPriority: Int = 0,
    val availableToAllUsers: Boolean = true,
    val ownerUser: String? = null,
    val metered: MeteredOption = MeteredOption.AUTOMATIC,
) {
    val connectionType: ConnectionType get() = ConnectionType.fromNmType(rawType)
}

data class WifiConfig(
    val ssid: String = "",
    val mode: WifiMode = WifiMode.INFRASTRUCTURE,
    val bssid: String? = null,
    val band: WifiBand = WifiBand.AUTOMATIC,
    val channel: Int? = null,
    val clonedMacAddress: String? = null,
    val mtu: Int? = null,
    val hidden: Boolean = false,
    val security: WifiSecurityType = WifiSecurityType.NONE,
    val password: String = "",
    val wepKey: String = "",
    val eapIdentity: String = "",
    val eapMethod: String = "peap",
    val eapPassword: String = "",
)

data class EthernetConfig(
    val macAddress: String? = null,
    val clonedMacAddress: String? = null,
    val mtu: Int? = null,
    val linkNegotiation: LinkNegotiation = LinkNegotiation.IGNORE,
    val speedMbps: Int? = null,
    val duplex: EthernetDuplex = EthernetDuplex.AUTOMATIC,
    val wakeOnLan: WakeOnLanOption = WakeOnLanOption.DEFAULT,
)

data class VlanConfig(
    val parent: String = "",
    val id: Int = 1,
    val flags: Int = 1,
)

data class BridgeConfig(
    val stp: Boolean = true,
    val priority: Int = 32768,
    val forwardDelay: Int = 15,
    val helloTime: Int = 2,
    val maxAge: Int = 20,
    val agingTime: Int = 300,
    val slaves: List<String> = emptyList(),
)

data class BondConfig(
    val mode: BondMode = BondMode.BALANCE_RR,
    val miimon: Int = 100,
    val updelay: Int = 0,
    val downdelay: Int = 0,
    val slaves: List<String> = emptyList(),
)

data class WireGuardPeer(
    val publicKey: String,
    val allowedIps: List<String> = emptyList(),
    val endpoint: String? = null,
    val presharedKey: String? = null,
    val persistentKeepalive: Int? = null,
) {
    fun summaryLabel(): String = buildString {
        append(publicKey.take(12))
        if (publicKey.length > 12) append("...")
        if (!endpoint.isNullOrBlank()) append(" @ $endpoint")
    }
}

data class WireGuardConfig(
    val privateKey: String = "",
    val listenPort: Int? = null,
    val mtu: Int? = null,
    val peers: List<WireGuardPeer> = emptyList(),
)

data class DslConfig(
    val username: String = "",
    val password: String = "",
    val service: String? = null,
    val parent: String? = null,
)

/** Summary of a NetworkManager device for the interface picker. */
data class NetworkDeviceSummary(
    val interfaceName: String,
    val deviceType: String,
    val hwAddress: String? = null,
    val isActive: Boolean = false,
)

/**
 * Full editable NetworkManager connection profile (#166).
 * Preserves [rawSettings] so unknown D-Bus sections & keys survive round-trips untouched.
 */
data class ConnectionProfile(
    val path: String? = null,
    val general: GeneralConnectionConfig,
    val wifi: WifiConfig? = null,
    val ethernet: EthernetConfig? = null,
    val vlan: VlanConfig? = null,
    val bridge: BridgeConfig? = null,
    val bond: BondConfig? = null,
    val wireGuard: WireGuardConfig? = null,
    val dsl: DslConfig? = null,
    val ipv4: Ipv4Config = Ipv4Config(),
    val ipv6: Ipv6Config = Ipv6Config(),
    val activeDeviceName: String? = null,
    val rawSettings: Map<String, Map<String, Variant<*>>> = emptyMap(),
) {
    val isNew: Boolean get() = path == null
    val connectionType: ConnectionType get() = general.connectionType
    val prettyType: String get() = ConnectionType.prettyLabel(general.rawType)
    val hasWifiPassword: Boolean
        get() = connectionType == ConnectionType.WIFI &&
            (wifi?.security == WifiSecurityType.WPA_PSK || wifi?.security == WifiSecurityType.SAE)

    companion object {
        /** Create a new unsaved profile with sensible `nmtui`-matching defaults for [type]. */
        fun createDefault(type: ConnectionType, existingNames: Set<String> = emptySet()): ConnectionProfile {
            val baseName = when (type) {
                ConnectionType.WIFI -> "Wi-Fi connection"
                ConnectionType.ETHERNET -> "Ethernet connection"
                ConnectionType.WIREGUARD -> "WireGuard connection"
                ConnectionType.VLAN -> "VLAN connection"
                ConnectionType.BRIDGE -> "Bridge connection"
                ConnectionType.BOND -> "Bond connection"
                ConnectionType.DSL -> "DSL connection"
                else -> "${type.label} connection"
            }
            var idx = 1
            var name = "$baseName $idx"
            while (name in existingNames) {
                idx++
                name = "$baseName $idx"
            }

            return ConnectionProfile(
                path = null,
                general = GeneralConnectionConfig(
                    id = name,
                    uuid = UUID.randomUUID().toString(),
                    rawType = type.nmType,
                    interfaceName = if (type == ConnectionType.WIREGUARD) "wg0" else null,
                    autoconnect = type != ConnectionType.WIREGUARD,
                ),
                wifi = if (type == ConnectionType.WIFI) WifiConfig(security = WifiSecurityType.WPA_PSK) else null,
                ethernet = if (type == ConnectionType.ETHERNET) EthernetConfig() else null,
                vlan = if (type == ConnectionType.VLAN) VlanConfig(parent = "eth0", id = 10) else null,
                bridge = if (type == ConnectionType.BRIDGE) BridgeConfig() else null,
                bond = if (type == ConnectionType.BOND) BondConfig() else null,
                wireGuard = if (type == ConnectionType.WIREGUARD) WireGuardConfig(listenPort = 51820) else null,
                dsl = if (type == ConnectionType.DSL) DslConfig(parent = "eth0") else null,
                ipv4 = Ipv4Config(method = if (type == ConnectionType.WIREGUARD) Ipv4Method.MANUAL else Ipv4Method.AUTO),
                ipv6 = Ipv6Config(method = Ipv6Method.AUTO),
            )
        }
    }
}
