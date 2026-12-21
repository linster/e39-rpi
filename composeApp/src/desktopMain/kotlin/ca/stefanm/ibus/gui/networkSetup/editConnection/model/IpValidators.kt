package ca.stefanm.ibus.gui.networkSetup.editConnection.model

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.Base64

/**
 * Pure input validators for NetworkManager connection settings (#166):
 * IPv4/IPv6 addresses, CIDR prefixes, gateways, static routes, metrics, MAC addresses,
 * MTU, VLAN IDs, ports, SSIDs, Wi-Fi passwords, and WireGuard keys.
 */
object IpValidators {

    private val IPV4_PATTERN = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
    private val IPV6_CHARS = Regex("""^[0-9a-fA-F:.]+$""")
    private val MAC_PATTERN = Regex("""^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$""")
    private val CLONED_MAC_KEYWORDS = setOf("permanent", "preserve", "random", "stable", "stable-ssid")
    private val HEX_64 = Regex("""^[0-9a-fA-F]{64}$""")
    private val HEX_WEP_10 = Regex("""^[0-9a-fA-F]{10}$""")
    private val HEX_WEP_26 = Regex("""^[0-9a-fA-F]{26}$""")

    sealed class ValidationResult {
        object Valid : ValidationResult()
        data class Invalid(val reason: String) : ValidationResult()

        val isValid: Boolean get() = this is Valid
        val errorOrNull: String? get() = (this as? Invalid)?.reason
    }

    fun validateIpv4(raw: String): ValidationResult {
        val trimmed = raw.trim()
        val m = IPV4_PATTERN.matchEntire(trimmed)
            ?: return ValidationResult.Invalid("Invalid IPv4 address: $trimmed")
        for (i in 1..4) {
            val part = m.groupValues[i]
            val octet = part.toIntOrNull()
                ?: return ValidationResult.Invalid("Invalid IPv4 octet: $part")
            if (octet !in 0..255) {
                return ValidationResult.Invalid("IPv4 octet out of range (0-255): $octet")
            }
            if (part.length > 1 && part.startsWith('0')) {
                return ValidationResult.Invalid("Leading zeros not allowed in IPv4 octet: $part")
            }
        }
        return ValidationResult.Valid
    }

    fun parseIpv4Cidr(raw: String): Result<IpAddressCidr> {
        val trimmed = raw.trim()
        val slashIdx = trimmed.indexOf('/')
        if (slashIdx <= 0 || slashIdx == trimmed.lastIndex || trimmed.indexOf('/', slashIdx + 1) >= 0) {
            return Result.failure(IllegalArgumentException("Use CIDR format address/prefix (e.g. 192.168.1.50/24)"))
        }
        val ip = trimmed.substring(0, slashIdx).trim()
        val prefixStr = trimmed.substring(slashIdx + 1).trim()
        validateIpv4(ip).errorOrNull?.let { return Result.failure(IllegalArgumentException(it)) }
        val prefix = prefixStr.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid IPv4 prefix: $prefixStr"))
        if (prefix !in 0..32) {
            return Result.failure(IllegalArgumentException("IPv4 prefix must be 0..32 (got $prefix)"))
        }
        return Result.success(IpAddressCidr(ip, prefix))
    }

    fun validateIpv6(raw: String): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || !trimmed.contains(':') || !IPV6_CHARS.matches(trimmed)) {
            return ValidationResult.Invalid("Invalid IPv6 address: $trimmed")
        }
        if (trimmed.count { it == ':' } > 7) {
            return ValidationResult.Invalid("Too many ':' separators in IPv6 address: $trimmed")
        }
        if (trimmed.contains(":::")) {
            return ValidationResult.Invalid("Invalid ':::' sequence in IPv6 address")
        }
        val doubleColons = trimmed.windowed(2).count { it == "::" }
        if (doubleColons > 1) {
            return ValidationResult.Invalid("Only one '::' compression allowed in IPv6 address")
        }
        // Validate via InetAddress only after syntax pre-check so no DNS lookup is ever triggered.
        val parsed = runCatching { InetAddress.getByName(trimmed) }.getOrNull()
        if (parsed !is Inet6Address) {
            return ValidationResult.Invalid("Invalid IPv6 address: $trimmed")
        }
        return ValidationResult.Valid
    }

    fun parseIpv6Cidr(raw: String): Result<IpAddressCidr> {
        val trimmed = raw.trim()
        val slashIdx = trimmed.indexOf('/')
        if (slashIdx <= 0 || slashIdx == trimmed.lastIndex || trimmed.indexOf('/', slashIdx + 1) >= 0) {
            return Result.failure(IllegalArgumentException("Use CIDR format address/prefix (e.g. fd00::10/64)"))
        }
        val ip = trimmed.substring(0, slashIdx).trim()
        val prefixStr = trimmed.substring(slashIdx + 1).trim()
        validateIpv6(ip).errorOrNull?.let { return Result.failure(IllegalArgumentException(it)) }
        val prefix = prefixStr.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid IPv6 prefix: $prefixStr"))
        if (prefix !in 0..128) {
            return Result.failure(IllegalArgumentException("IPv6 prefix must be 0..128 (got $prefix)"))
        }
        return Result.success(IpAddressCidr(ip, prefix))
    }

    fun parseRoute(
        family: IpFamily,
        destCidr: String,
        nextHopRaw: String? = null,
        metricRaw: String? = null,
    ): Result<IpRoute> {
        val cidr = when (family) {
            IpFamily.IPV4 -> parseIpv4Cidr(destCidr)
            IpFamily.IPV6 -> parseIpv6Cidr(destCidr)
        }.getOrElse { return Result.failure(it) }

        val nextHop = nextHopRaw?.trim()?.takeIf { it.isNotEmpty() }
        if (nextHop != null) {
            val check = when (family) {
                IpFamily.IPV4 -> validateIpv4(nextHop)
                IpFamily.IPV6 -> validateIpv6(nextHop)
            }
            check.errorOrNull?.let { return Result.failure(IllegalArgumentException("Invalid next hop: $it")) }
        }

        val metric = metricRaw?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            val v = raw.toLongOrNull()
                ?: return Result.failure(IllegalArgumentException("Metric must be a non-negative integer"))
            if (v < 0L || v > 4_294_967_295L) {
                return Result.failure(IllegalArgumentException("Metric must be 0..4294967295"))
            }
            v
        }

        return Result.success(IpRoute(dest = cidr.address, prefix = cidr.prefix, nextHop = nextHop, metric = metric))
    }

    fun validateMacAddress(raw: String, allowClonedKeywords: Boolean = false): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ValidationResult.Valid
        if (allowClonedKeywords && trimmed.lowercase() in CLONED_MAC_KEYWORDS) {
            return ValidationResult.Valid
        }
        return if (MAC_PATTERN.matches(trimmed)) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("MAC address must be AA:BB:CC:DD:EE:FF" +
                if (allowClonedKeywords) " (or random/permanent/preserve/stable)" else "")
        }
    }

    fun validateMtu(raw: String): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ValidationResult.Valid
        val v = trimmed.toIntOrNull()
            ?: return ValidationResult.Invalid("MTU must be an integer")
        return if (v == 0 || v in 68..9000) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("MTU must be 0 (auto) or 68..9000")
        }
    }

    fun validatePort(raw: String): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ValidationResult.Valid
        val v = trimmed.toIntOrNull()
            ?: return ValidationResult.Invalid("Port must be an integer")
        return if (v in 1..65535) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("Port must be 1..65535")
        }
    }

    fun validateVlanId(raw: String): ValidationResult {
        val v = raw.trim().toIntOrNull()
            ?: return ValidationResult.Invalid("VLAN ID must be an integer")
        return if (v in 0..4094) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("VLAN ID must be 0..4094")
        }
    }

    fun validateSsid(ssid: String): ValidationResult {
        val bytes = ssid.toByteArray(Charsets.UTF_8)
        return when {
            bytes.isEmpty() -> ValidationResult.Invalid("SSID cannot be empty")
            bytes.size > 32 -> ValidationResult.Invalid("SSID cannot exceed 32 bytes")
            else -> ValidationResult.Valid
        }
    }

    fun validateWifiPassword(security: WifiSecurityType, password: String): ValidationResult = when (security) {
        WifiSecurityType.NONE -> ValidationResult.Valid
        WifiSecurityType.WPA_PSK -> when {
            password.length in 8..63 || HEX_64.matches(password) -> ValidationResult.Valid
            else -> ValidationResult.Invalid("WPA-PSK password must be 8..63 characters or 64 hex digits")
        }
        WifiSecurityType.SAE -> if (password.isNotEmpty()) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("WPA3 SAE password cannot be empty")
        }
        WifiSecurityType.WEP -> when {
            password.length == 5 || password.length == 13 || HEX_WEP_10.matches(password) || HEX_WEP_26.matches(password) ->
                ValidationResult.Valid
            else -> ValidationResult.Invalid("WEP key must be 5/13 ASCII chars or 10/26 hex digits")
        }
        WifiSecurityType.WPA_EAP -> if (password.isNotEmpty()) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("Enterprise password cannot be empty")
        }
    }

    fun validateWireGuardKey(key: String): ValidationResult {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return ValidationResult.Invalid("WireGuard key cannot be empty")
        val decoded = runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull()
            ?: return ValidationResult.Invalid("WireGuard key must be valid Base64")
        return if (decoded.size == 32) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("WireGuard key must decode to 32 bytes (got ${decoded.size})")
        }
    }

    fun ipv4BytesOrNull(ip: String): ByteArray? {
        if (!validateIpv4(ip).isValid) return null
        val addr = runCatching { InetAddress.getByName(ip.trim()) }.getOrNull() as? Inet4Address ?: return null
        return addr.address
    }

    fun ipv6BytesOrNull(ip: String): ByteArray? {
        if (!validateIpv6(ip).isValid) return null
        val addr = runCatching { InetAddress.getByName(ip.trim()) }.getOrNull() as? Inet6Address ?: return null
        return addr.address
    }

    /** Full cross-section validation before saving a [ConnectionProfile]. Returns null if valid. */
    fun validateProfileForSave(profile: ConnectionProfile): String? {
        if (profile.general.id.isBlank()) return "Profile name cannot be empty."
        when (profile.connectionType) {
            ConnectionType.WIFI -> {
                val wifi = profile.wifi ?: return "Missing Wi-Fi configuration."
                validateSsid(wifi.ssid).errorOrNull?.let { return it }
                if (wifi.security == WifiSecurityType.WPA_PSK || wifi.security == WifiSecurityType.SAE) {
                    validateWifiPassword(wifi.security, wifi.password).errorOrNull?.let { return it }
                } else if (wifi.security == WifiSecurityType.WEP) {
                    validateWifiPassword(wifi.security, wifi.wepKey).errorOrNull?.let { return it }
                }
            }
            ConnectionType.VLAN -> {
                val vlan = profile.vlan ?: return "Missing VLAN configuration."
                if (vlan.parent.isBlank()) return "VLAN parent interface is required."
                if (vlan.id !in 0..4094) return "VLAN ID must be 0..4094."
            }
            ConnectionType.WIREGUARD -> {
                val wg = profile.wireGuard ?: return "Missing WireGuard configuration."
                if (wg.privateKey.isNotBlank()) {
                    validateWireGuardKey(wg.privateKey).errorOrNull?.let { return "Private key: $it" }
                }
            }
            ConnectionType.DSL -> {
                val dsl = profile.dsl ?: return "Missing DSL configuration."
                if (dsl.username.isBlank()) return "DSL username is required."
            }
            else -> {}
        }

        if (profile.ipv4.method == Ipv4Method.MANUAL && profile.ipv4.addresses.isEmpty()) {
            return "Manual IPv4 requires at least one IPv4 address."
        }
        profile.ipv4.gateway?.takeIf { it.isNotBlank() }?.let { gw ->
            validateIpv4(gw).errorOrNull?.let { return "IPv4 gateway: $it" }
        }
        if (profile.ipv6.method == Ipv6Method.MANUAL && profile.ipv6.addresses.isEmpty()) {
            return "Manual IPv6 requires at least one IPv6 address."
        }
        profile.ipv6.gateway?.takeIf { it.isNotBlank() }?.let { gw ->
            validateIpv6(gw).errorOrNull?.let { return "IPv6 gateway: $it" }
        }
        return null
    }
}
