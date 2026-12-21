package ca.stefanm.ibus.gui.networkSetup.editConnection.repo

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.networkSetup.activateConnection.dbus.types.NMDeviceType
import ca.stefanm.ibus.gui.networkSetup.editConnection.dbus.NmSettingsCodec
import ca.stefanm.ibus.gui.networkSetup.editConnection.dbus.SavedConnectionsUseCase
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionProfile
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionType
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.EthernetConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.GeneralConnectionConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpAddressCidr
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpRoute
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv4Config
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv4Method
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv6Config
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv6Method
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.NetworkDeviceSummary
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.VlanConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiBand
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiMode
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiSecurityType
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WireGuardConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WireGuardPeer
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.freedesktop.NetworkManager
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.UInt64
import org.freedesktop.dbus.types.Variant
import org.freedesktop.networkmanager.Device
import org.freedesktop.networkmanager.Settings
import org.freedesktop.networkmanager.settings.Connection
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/**
 * Layered repository decoupling NetworkManager D-Bus connection profile editing
 * ([DbusNetworkConnectionsRepository]) from an in-memory fake ([FakeNetworkConnectionsRepository])
 * for desktop dev, debug windows, and headless `uitest` (#166).
 */
interface NetworkConnectionsRepository {
    val isFake: Boolean
    val profiles: StateFlow<List<ConnectionProfile>>
    val devices: StateFlow<List<NetworkDeviceSummary>>

    suspend fun refresh(): Result<List<ConnectionProfile>>
    suspend fun getProfile(path: String): Result<ConnectionProfile>
    suspend fun addProfile(profile: ConnectionProfile): Result<ConnectionProfile>
    suspend fun updateProfile(profile: ConnectionProfile, reapplyToActiveDevice: Boolean = false): Result<ConnectionProfile>
    suspend fun deleteProfile(path: String): Result<Unit>
    suspend fun renameProfile(path: String, newName: String): Result<ConnectionProfile>
    suspend fun setAutoconnect(path: String, autoconnect: Boolean): Result<ConnectionProfile>
    suspend fun setWifiPassword(path: String, password: String): Result<ConnectionProfile>
}

/**
 * Shared live draft store while editing a single [ConnectionProfile] across
 * `ConnectionEditorScreen`, `ConnectionIpConfigScreen`, and `ConnectionStaticRoutesScreen` (#166).
 */
@ApplicationScope
class ConnectionEditorSession @Inject constructor() {
    private val _draft = MutableStateFlow<ConnectionProfile?>(null)
    val draft: StateFlow<ConnectionProfile?> = _draft.asStateFlow()

    fun begin(profile: ConnectionProfile) {
        _draft.value = profile
    }

    fun update(transform: (ConnectionProfile) -> ConnectionProfile) {
        val current = _draft.value ?: return
        _draft.value = transform(current)
    }

    fun clear() {
        _draft.value = null
    }
}

/**
 * Live NetworkManager D-Bus implementation talking to `org.freedesktop.NetworkManager.Settings`
 * (`ListConnections`, `AddConnection`, `GetSettings`, `GetSecrets`, `Update`, `Delete`) and
 * `org.freedesktop.NetworkManager.Device.Reapply` (#166).
 */
class DbusNetworkConnectionsRepository @Inject constructor(
    private val logger: Logger,
) : NetworkConnectionsRepository {

    companion object {
        const val TAG = "DbusNmConnectionsRepo"
        const val NM_BUS = SavedConnectionsUseCase.NM_BUS_NAME
        const val NM_ROOT_PATH = "/org/freedesktop/NetworkManager"
        const val NM_SETTINGS_PATH = SavedConnectionsUseCase.NM_SETTINGS_PATH
        const val NM_IFACE = "org.freedesktop.NetworkManager"
        const val NM_ACTIVE_IFACE = "org.freedesktop.NetworkManager.Connection.Active"
        const val NM_DEVICE_IFACE = "org.freedesktop.NetworkManager.Device"
    }

    override val isFake: Boolean = false

    private val _profiles = MutableStateFlow<List<ConnectionProfile>>(emptyList())
    override val profiles: StateFlow<List<ConnectionProfile>> = _profiles.asStateFlow()

    private val _devices = MutableStateFlow<List<NetworkDeviceSummary>>(emptyList())
    override val devices: StateFlow<List<NetworkDeviceSummary>> = _devices.asStateFlow()

    private fun <T> withSystemBus(block: (DBusConnection) -> T): T {
        val dbus = DBusConnectionBuilder.forSystemBus().build()
        dbus.connect()
        return dbus.use { block(it) }
    }

    override suspend fun refresh(): Result<List<ConnectionProfile>> = withContext(Dispatchers.IO) {
        runCatching {
            withSystemBus { dbus ->
                val activeDeviceByConnPath = readActiveDeviceMap(dbus)
                _devices.value = readDevices(dbus)

                val settingsObj = dbus.getRemoteObject(NM_BUS, NM_SETTINGS_PATH, Settings::class.java)
                val list = settingsObj.ListConnections().mapNotNull { path ->
                    runCatching {
                        val conn = dbus.getRemoteObject(NM_BUS, path.path, Connection::class.java)
                        NmSettingsCodec.decode(
                            path = path.path,
                            settings = conn.GetSettings(),
                            activeDeviceName = activeDeviceByConnPath[path.path]?.first,
                        )
                    }.onFailure { err ->
                        logger.w(TAG, "Skipping ${path.path}: ${err.message}")
                    }.getOrNull()
                }.sortedWith(compareBy<ConnectionProfile> { it.prettyType }.thenBy { it.general.id.lowercase() })

                _profiles.value = list
                list
            }
        }
    }

    override suspend fun getProfile(path: String): Result<ConnectionProfile> = withContext(Dispatchers.IO) {
        runCatching {
            withSystemBus { dbus ->
                val activeDeviceByConnPath = readActiveDeviceMap(dbus)
                val conn = dbus.getRemoteObject(NM_BUS, path, Connection::class.java)
                val settings = readSettingsWithSecrets(conn, path)
                NmSettingsCodec.decode(
                    path = path,
                    settings = settings,
                    activeDeviceName = activeDeviceByConnPath[path]?.first,
                )
            }
        }
    }

    override suspend fun addProfile(profile: ConnectionProfile): Result<ConnectionProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val createdPath = withSystemBus { dbus ->
                val settingsObj = dbus.getRemoteObject(NM_BUS, NM_SETTINGS_PATH, Settings::class.java)
                val encoded = NmSettingsCodec.encode(profile)
                settingsObj.AddConnection(encoded).path
            }
            refresh()
            _profiles.value.firstOrNull { it.path == createdPath }
                ?: profile.copy(path = createdPath)
        }
    }

    override suspend fun updateProfile(
        profile: ConnectionProfile,
        reapplyToActiveDevice: Boolean,
    ): Result<ConnectionProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val targetPath = profile.path ?: error("Cannot update an unsaved connection profile")
            withSystemBus { dbus ->
                val conn = dbus.getRemoteObject(NM_BUS, targetPath, Connection::class.java)
                val baseSettings = if (profile.rawSettings.isEmpty()) {
                    readSettingsWithSecrets(conn, targetPath)
                } else {
                    profile.rawSettings
                }
                val encoded = NmSettingsCodec.encode(profile.copy(rawSettings = baseSettings))
                conn.Update(encoded)

                if (reapplyToActiveDevice) {
                    val activeMap = readActiveDeviceMap(dbus)
                    val devEntry = activeMap[targetPath]
                    if (devEntry != null) {
                        val devicePath = devEntry.second
                        runCatching {
                            val dev = dbus.getRemoteObject(NM_BUS, devicePath, Device::class.java)
                            dev.Reapply(encoded, UInt64(0), UInt32(0))
                        }.onFailure { err ->
                            logger.w(TAG, "Device.Reapply failed on $devicePath (${err.message}); falling back to ActivateConnection")
                            val nm = dbus.getRemoteObject(NM_BUS, NM_ROOT_PATH, NetworkManager::class.java)
                            nm.ActivateConnection(DBusPath(targetPath), DBusPath(devicePath), DBusPath("/"))
                        }
                    } else {
                        val nm = dbus.getRemoteObject(NM_BUS, NM_ROOT_PATH, NetworkManager::class.java)
                        nm.ActivateConnection(DBusPath(targetPath), DBusPath("/"), DBusPath("/"))
                    }
                }
            }
            refresh()
            _profiles.value.firstOrNull { it.path == targetPath } ?: profile
        }
    }

    override suspend fun deleteProfile(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            withSystemBus { dbus ->
                dbus.getRemoteObject(NM_BUS, path, Connection::class.java).Delete()
            }
            refresh()
            Unit
        }
    }

    override suspend fun renameProfile(path: String, newName: String): Result<ConnectionProfile> =
        getProfile(path).mapCatching { current ->
            updateProfile(current.copy(general = current.general.copy(id = newName.trim()))).getOrThrow()
        }

    override suspend fun setAutoconnect(path: String, autoconnect: Boolean): Result<ConnectionProfile> =
        getProfile(path).mapCatching { current ->
            updateProfile(current.copy(general = current.general.copy(autoconnect = autoconnect))).getOrThrow()
        }

    override suspend fun setWifiPassword(path: String, password: String): Result<ConnectionProfile> =
        getProfile(path).mapCatching { current ->
            val wifi = current.wifi ?: WifiConfig()
            val sec = if (wifi.security == WifiSecurityType.NONE) WifiSecurityType.WPA_PSK else wifi.security
            updateProfile(current.copy(wifi = wifi.copy(security = sec, password = password))).getOrThrow()
        }

    private fun readSettingsWithSecrets(conn: Connection, path: String): MutableMap<String, MutableMap<String, Variant<*>>> {
        val settings = conn.GetSettings().mapValues { it.value.toMutableMap() }.toMutableMap()
        for (secName in NmSettingsCodec.SECRET_SECTIONS) {
            if (settings.containsKey(secName)) {
                runCatching {
                    conn.GetSecrets(secName)[secName]?.let { secrets ->
                        settings[secName]?.putAll(secrets)
                    }
                }.onFailure { err ->
                    logger.d(TAG, "No secrets read for $secName on $path: ${err.message}")
                }
            }
        }
        return settings
    }

    /** Map from Settings.Connection object path -> Pair(interfaceName, deviceObjectPath). */
    private fun readActiveDeviceMap(dbus: DBusConnection): Map<String, Pair<String, String>> = runCatching {
        val nmProps = dbus.getRemoteObject(NM_BUS, NM_ROOT_PATH, Properties::class.java)
        val activePaths = nmProps.Get<List<DBusPath>>(NM_IFACE, "ActiveConnections")
        buildMap {
            for (activePath in activePaths) {
                runCatching {
                    val activeProps = dbus.getRemoteObject(NM_BUS, activePath.path, Properties::class.java)
                    val connPath = activeProps.Get<DBusPath>(NM_ACTIVE_IFACE, "Connection").path
                    val devPaths = activeProps.Get<List<DBusPath>>(NM_ACTIVE_IFACE, "Devices")
                    val firstDev = devPaths.firstOrNull()?.path ?: return@runCatching
                    val devProps = dbus.getRemoteObject(NM_BUS, firstDev, Properties::class.java)
                    val iface = devProps.Get<String>(NM_DEVICE_IFACE, "Interface")
                    put(connPath, iface to firstDev)
                }
            }
        }
    }.getOrDefault(emptyMap())

    private fun readDevices(dbus: DBusConnection): List<NetworkDeviceSummary> = runCatching {
        val nm = dbus.getRemoteObject(NM_BUS, NM_ROOT_PATH, NetworkManager::class.java)
        nm.GetDevices().mapNotNull { devPath ->
            runCatching {
                val props = dbus.getRemoteObject(NM_BUS, devPath.path, Properties::class.java)
                val iface = props.Get<String>(NM_DEVICE_IFACE, "Interface")
                val devTypeInt = (props.Get<Any>(NM_DEVICE_IFACE, "DeviceType") as? Number)?.toInt() ?: 0
                val devTypeLabel = NMDeviceType.entries.firstOrNull { it.dbusValue == devTypeInt }
                    ?.name?.removePrefix("NM_DEVICE_TYPE_")?.lowercase()?.replaceFirstChar { it.uppercase() }
                    ?: "Generic"
                val hw = runCatching { props.Get<String>(NM_DEVICE_IFACE, "HwAddress") }.getOrNull()
                val activeConn = runCatching { props.Get<DBusPath>(NM_DEVICE_IFACE, "ActiveConnection").path }.getOrNull()
                NetworkDeviceSummary(
                    interfaceName = iface,
                    deviceType = devTypeLabel,
                    hwAddress = hw?.takeIf { it.isNotBlank() },
                    isActive = !activeConn.isNullOrBlank() && activeConn != "/",
                )
            }.getOrNull()
        }.sortedBy { it.interfaceName }
    }.getOrDefault(emptyList())
}

/**
 * Controllable in-memory [NetworkConnectionsRepository] for desktop development,
 * `NetworkConnectionsDebugWindow`, and headless `uitest` (`networkConfig.useFakeData=true`) (#166).
 *
 * Every create/update round-trips through [NmSettingsCodec.encode] and [NmSettingsCodec.decode]
 * so the real D-Bus Variant codec is exercised without touching the host's NetworkManager.
 */
@ApplicationScope
class FakeNetworkConnectionsRepository @Inject constructor(
    private val logger: Logger,
) : NetworkConnectionsRepository {

    companion object {
        const val TAG = "FakeNmConnectionsRepo"

        fun defaultDevices(): List<NetworkDeviceSummary> = listOf(
            NetworkDeviceSummary("wlan0", "Wi-Fi", "DC:A6:32:11:22:33", isActive = true),
            NetworkDeviceSummary("eth0", "Ethernet", "DC:A6:32:44:55:66", isActive = false),
            NetworkDeviceSummary("wg0", "WireGuard", null, isActive = false),
            NetworkDeviceSummary("usb0", "Ethernet", "02:11:22:33:44:55", isActive = false),
        )

        fun defaultProfiles(): List<ConnectionProfile> = listOf(
            ConnectionProfile(
                path = "/org/freedesktop/NetworkManager/Settings/1",
                general = GeneralConnectionConfig(
                    id = "Home Wi-Fi",
                    uuid = "11111111-2222-3333-4444-555555555501",
                    rawType = ConnectionType.WIFI.nmType,
                    interfaceName = "wlan0",
                    autoconnect = true,
                    autoconnectPriority = 10,
                ),
                wifi = WifiConfig(
                    ssid = "E39-Garage-5G",
                    mode = WifiMode.INFRASTRUCTURE,
                    band = WifiBand.BAND_5GHZ,
                    security = WifiSecurityType.WPA_PSK,
                    password = "e39-garage-secret",
                ),
                ipv4 = Ipv4Config(method = Ipv4Method.AUTO),
                ipv6 = Ipv6Config(method = Ipv6Method.AUTO),
                activeDeviceName = "wlan0",
            ),
            ConnectionProfile(
                path = "/org/freedesktop/NetworkManager/Settings/2",
                general = GeneralConnectionConfig(
                    id = "Workshop Ethernet",
                    uuid = "11111111-2222-3333-4444-555555555502",
                    rawType = ConnectionType.ETHERNET.nmType,
                    interfaceName = "eth0",
                    autoconnect = true,
                ),
                ethernet = EthernetConfig(mtu = 1500),
                ipv4 = Ipv4Config(
                    method = Ipv4Method.MANUAL,
                    addresses = listOf(IpAddressCidr("192.168.10.50", 24)),
                    gateway = "192.168.10.1",
                    dnsServers = listOf("1.1.1.1", "8.8.8.8"),
                    dnsSearch = listOf("garage.lan"),
                    routes = listOf(IpRoute("10.0.0.0", 8, nextHop = "192.168.10.1", metric = 100)),
                    requireIpv4 = true,
                ),
                ipv6 = Ipv6Config(
                    method = Ipv6Method.MANUAL,
                    addresses = listOf(IpAddressCidr("fd00:10::50", 64)),
                    gateway = "fd00:10::1",
                    dnsServers = listOf("2606:4700:4700::1111"),
                ),
            ),
            ConnectionProfile(
                path = "/org/freedesktop/NetworkManager/Settings/3",
                general = GeneralConnectionConfig(
                    id = "BMW WireGuard VPN",
                    uuid = "11111111-2222-3333-4444-555555555503",
                    rawType = ConnectionType.WIREGUARD.nmType,
                    interfaceName = "wg0",
                    autoconnect = false,
                ),
                wireGuard = WireGuardConfig(
                    privateKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                    listenPort = 51820,
                    peers = listOf(
                        WireGuardPeer(
                            publicKey = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
                            allowedIps = listOf("10.200.0.0/24"),
                            endpoint = "vpn.example.com:51820",
                            persistentKeepalive = 25,
                        )
                    ),
                ),
                ipv4 = Ipv4Config(
                    method = Ipv4Method.MANUAL,
                    addresses = listOf(IpAddressCidr("10.200.0.2", 24)),
                    neverDefault = true,
                ),
                ipv6 = Ipv6Config(method = Ipv6Method.DISABLED),
            ),
            ConnectionProfile(
                path = "/org/freedesktop/NetworkManager/Settings/4",
                general = GeneralConnectionConfig(
                    id = "Garage VLAN 20",
                    uuid = "11111111-2222-3333-4444-555555555504",
                    rawType = ConnectionType.VLAN.nmType,
                    autoconnect = true,
                ),
                vlan = VlanConfig(parent = "eth0", id = 20, flags = 1),
                ipv4 = Ipv4Config(method = Ipv4Method.AUTO),
                ipv6 = Ipv6Config(method = Ipv6Method.AUTO),
            ),
        ).map { roundTrip(it) }

        private fun roundTrip(profile: ConnectionProfile): ConnectionProfile {
            val encoded = NmSettingsCodec.encode(profile)
            return NmSettingsCodec.decode(profile.path, encoded, profile.activeDeviceName)
        }
    }

    override val isFake: Boolean = true

    private val nextId = AtomicInteger(10)
    private val _profiles = MutableStateFlow(sortProfiles(defaultProfiles()))
    override val profiles: StateFlow<List<ConnectionProfile>> = _profiles.asStateFlow()

    private val _devices = MutableStateFlow(defaultDevices())
    override val devices: StateFlow<List<NetworkDeviceSummary>> = _devices.asStateFlow()

    @Volatile
    var lastReappliedPath: String? = null
        private set

    @Volatile
    var reapplyCount: Int = 0
        private set

    fun reset() {
        nextId.set(10)
        lastReappliedPath = null
        reapplyCount = 0
        _profiles.value = sortProfiles(defaultProfiles())
        _devices.value = defaultDevices()
        logger.d(TAG, "Reset fake NetworkManager connection profiles")
    }

    fun seedProfiles(list: List<ConnectionProfile>) {
        _profiles.value = sortProfiles(list.map { roundTrip(it) })
    }

    override suspend fun refresh(): Result<List<ConnectionProfile>> = Result.success(_profiles.value)

    override suspend fun getProfile(path: String): Result<ConnectionProfile> {
        val found = _profiles.value.firstOrNull { it.path == path }
            ?: return Result.failure(NoSuchElementException("No connection profile at $path"))
        return Result.success(found)
    }

    override suspend fun addProfile(profile: ConnectionProfile): Result<ConnectionProfile> {
        val newPath = "/org/freedesktop/NetworkManager/Settings/${nextId.getAndIncrement()}"
        val withPath = profile.copy(
            path = newPath,
            general = profile.general.copy(uuid = profile.general.uuid.ifBlank { UUID.randomUUID().toString() }),
        )
        val stored = roundTrip(withPath)
        _profiles.value = sortProfiles(_profiles.value + stored)
        logger.i(TAG, "Added fake connection ${stored.general.id} at $newPath")
        return Result.success(stored)
    }

    override suspend fun updateProfile(
        profile: ConnectionProfile,
        reapplyToActiveDevice: Boolean,
    ): Result<ConnectionProfile> {
        val targetPath = profile.path
            ?: return Result.failure(IllegalArgumentException("Cannot update profile without path"))
        val existing = _profiles.value.firstOrNull { it.path == targetPath }
            ?: return Result.failure(NoSuchElementException("No connection profile at $targetPath"))
        val merged = profile.copy(
            rawSettings = if (profile.rawSettings.isEmpty()) existing.rawSettings else profile.rawSettings,
            activeDeviceName = profile.activeDeviceName ?: existing.activeDeviceName,
        )
        val stored = roundTrip(merged)
        _profiles.value = sortProfiles(_profiles.value.map { if (it.path == targetPath) stored else it })
        if (reapplyToActiveDevice) {
            lastReappliedPath = targetPath
            reapplyCount += 1
        }
        logger.i(TAG, "Updated fake connection ${stored.general.id} (reapply=$reapplyToActiveDevice)")
        return Result.success(stored)
    }

    override suspend fun deleteProfile(path: String): Result<Unit> {
        val before = _profiles.value
        val after = before.filterNot { it.path == path }
        if (after.size == before.size) {
            return Result.failure(NoSuchElementException("No connection profile at $path"))
        }
        _profiles.value = after
        logger.i(TAG, "Deleted fake connection at $path")
        return Result.success(Unit)
    }

    override suspend fun renameProfile(path: String, newName: String): Result<ConnectionProfile> =
        getProfile(path).mapCatching { current ->
            updateProfile(current.copy(general = current.general.copy(id = newName.trim()))).getOrThrow()
        }

    override suspend fun setAutoconnect(path: String, autoconnect: Boolean): Result<ConnectionProfile> =
        getProfile(path).mapCatching { current ->
            updateProfile(current.copy(general = current.general.copy(autoconnect = autoconnect))).getOrThrow()
        }

    override suspend fun setWifiPassword(path: String, password: String): Result<ConnectionProfile> =
        getProfile(path).mapCatching { current ->
            val wifi = current.wifi ?: WifiConfig()
            val sec = if (wifi.security == WifiSecurityType.NONE) WifiSecurityType.WPA_PSK else wifi.security
            updateProfile(current.copy(wifi = wifi.copy(security = sec, password = password))).getOrThrow()
        }

    private fun sortProfiles(list: List<ConnectionProfile>): List<ConnectionProfile> =
        list.sortedWith(compareBy<ConnectionProfile> { it.prettyType }.thenBy { it.general.id.lowercase() })
}
