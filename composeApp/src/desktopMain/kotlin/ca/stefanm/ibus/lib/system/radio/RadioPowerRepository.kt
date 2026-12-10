package ca.stefanm.ibus.lib.system.radio

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.ObjectManager
import org.freedesktop.dbus.interfaces.Properties
import javax.inject.Inject

/**
 * Abstraction for toggling Wi-Fi (`org.freedesktop.NetworkManager` `WirelessEnabled`) and
 * Bluetooth (`org.bluez.Adapter1` `Powered`) radios and Airplane Mode (#149).
 */
interface RadioPowerRepository {
    val isFake: Boolean
    val state: StateFlow<RadioPowerState>

    suspend fun refresh(): RadioPowerState
    suspend fun setWifiEnabled(enabled: Boolean): Result<Unit>
    suspend fun setBluetoothEnabled(enabled: Boolean): Result<Unit>
    suspend fun setAirplaneMode(enabled: Boolean): Result<Unit>
}

/**
 * Production D-Bus implementation talking directly to NetworkManager & BlueZ over the system bus
 * (no custom radio daemon; least-privilege permissions in `e39-rpi-yocto#36`).
 */
class DbusRadioPowerRepository(
    private val logger: Logger,
) : RadioPowerRepository {

    companion object {
        const val TAG = "DbusRadioPowerRepo"
        const val NM_BUS = "org.freedesktop.NetworkManager"
        const val NM_PATH = "/org/freedesktop/NetworkManager"
        const val NM_IFACE = "org.freedesktop.NetworkManager"
        const val BLUEZ_BUS = "org.bluez"
        const val BLUEZ_ADAPTER_IFACE = "org.bluez.Adapter1"
    }

    override val isFake: Boolean = false

    private val memory = AirplaneModeMemory()
    private val _state = MutableStateFlow(
        RadioPowerState(
            wifiAvailable = false,
            wifiEnabled = false,
            bluetoothAvailable = false,
            bluetoothEnabled = false,
        )
    )
    override val state: StateFlow<RadioPowerState> = _state.asStateFlow()

    override suspend fun refresh(): RadioPowerState = withContext(Dispatchers.IO) {
        val next = runCatching {
            withSystemBus { dbus ->
                val (wifiAvail, wifiOn) = readWifiState(dbus)
                val adapters = findBluetoothAdapters(dbus)
                val btAvail = adapters.isNotEmpty()
                val btOn = adapters.any { readBluetoothPowered(dbus, it) }
                RadioPowerState(
                    wifiAvailable = wifiAvail,
                    wifiEnabled = wifiOn,
                    bluetoothAvailable = btAvail,
                    bluetoothEnabled = btOn,
                    canControlWifi = wifiAvail,
                    canControlBluetooth = btAvail,
                )
            }
        }.onFailure {
            logger.w(TAG, "Failed refreshing radio power state: ${it.message}")
        }.getOrElse { _state.value }
        _state.value = next
        next
    }

    override suspend fun setWifiEnabled(enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            withSystemBus { dbus ->
                val props = dbus.getRemoteObject(NM_BUS, NM_PATH, Properties::class.java)
                props.Set(NM_IFACE, "WirelessEnabled", enabled)
            }
            Unit
        }.onFailure {
            logger.w(TAG, "setWifiEnabled($enabled) failed: ${it.message}")
        }.also {
            refresh()
        }
    }

    override suspend fun setBluetoothEnabled(enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            withSystemBus { dbus ->
                val adapters = findBluetoothAdapters(dbus)
                check(adapters.isNotEmpty()) { "No Bluetooth adapter found" }
                for (adapterPath in adapters) {
                    val props = dbus.getRemoteObject(BLUEZ_BUS, adapterPath, Properties::class.java)
                    props.Set(BLUEZ_ADAPTER_IFACE, "Powered", enabled)
                }
            }
            Unit
        }.onFailure {
            logger.w(TAG, "setBluetoothEnabled($enabled) failed: ${it.message}")
        }.also {
            refresh()
        }
    }

    override suspend fun setAirplaneMode(enabled: Boolean): Result<Unit> {
        val current = refresh()
        if (enabled) {
            memory.snapshotBeforeAirplane(current)
            var firstError: Throwable? = null
            if (current.wifiAvailable && current.wifiEnabled) {
                setWifiEnabled(false).onFailure { if (firstError == null) firstError = it }
            }
            if (current.bluetoothAvailable && current.bluetoothEnabled) {
                setBluetoothEnabled(false).onFailure { if (firstError == null) firstError = it }
            }
            return if (firstError != null) Result.failure(firstError!!) else Result.success(Unit)
        } else {
            val (wantWifi, wantBt) = memory.targetsForExit(current)
            var firstError: Throwable? = null
            if (wantWifi != null && wantWifi != current.wifiEnabled) {
                setWifiEnabled(wantWifi).onFailure { if (firstError == null) firstError = it }
            }
            if (wantBt != null && wantBt != current.bluetoothEnabled) {
                setBluetoothEnabled(wantBt).onFailure { if (firstError == null) firstError = it }
            }
            return if (firstError != null) Result.failure(firstError!!) else Result.success(Unit)
        }
    }

    private fun <T> withSystemBus(block: (DBusConnection) -> T): T {
        val dbus = DBusConnectionBuilder.forSystemBus().build()
        dbus.connect()
        return dbus.use(block)
    }

    private fun readWifiState(dbus: DBusConnection): Pair<Boolean, Boolean> = runCatching {
        val props = dbus.getRemoteObject(NM_BUS, NM_PATH, Properties::class.java)
        val hwEnabled = runCatching { props.Get<Boolean>(NM_IFACE, "WirelessHardwareEnabled") }.getOrDefault(true)
        val enabled = props.Get<Boolean>(NM_IFACE, "WirelessEnabled")
        hwEnabled to enabled
    }.getOrDefault(false to false)

    private fun findBluetoothAdapters(dbus: DBusConnection): List<String> = runCatching {
        val om = dbus.getRemoteObject(BLUEZ_BUS, "/", ObjectManager::class.java)
        om.GetManagedObjects()
            .filter { (_, interfaces) -> interfaces.containsKey(BLUEZ_ADAPTER_IFACE) }
            .keys
            .map { it.path }
            .sorted()
    }.getOrDefault(emptyList())

    private fun readBluetoothPowered(dbus: DBusConnection, adapterPath: String): Boolean = runCatching {
        val props = dbus.getRemoteObject(BLUEZ_BUS, adapterPath, Properties::class.java)
        props.Get<Boolean>(BLUEZ_ADAPTER_IFACE, "Powered")
    }.getOrDefault(false)
}

/**
 * Controllable in-memory radio power repository for desktop dev, `RadioPowerDebugWindow`,
 * and `uitest` (#149).
 */
@ApplicationScope
class FakeRadioPowerRepository @Inject constructor(
    private val logger: Logger,
) : RadioPowerRepository {

    companion object {
        const val TAG = "FakeRadioPowerRepo"
        val DEFAULT_STATE = RadioPowerState(
            wifiAvailable = true,
            wifiEnabled = true,
            bluetoothAvailable = true,
            bluetoothEnabled = true,
            canControlWifi = true,
            canControlBluetooth = true,
        )
    }

    override val isFake: Boolean = true

    private val memory = AirplaneModeMemory()
    private var simulatePermissionError = false
    private val _state = MutableStateFlow(DEFAULT_STATE)
    override val state: StateFlow<RadioPowerState> = _state.asStateFlow()

    fun setPermissionError(enabled: Boolean) {
        simulatePermissionError = enabled
    }

    fun isSimulatingPermissionError(): Boolean = simulatePermissionError

    fun simulate(next: RadioPowerState) {
        _state.value = next
    }

    fun reset() {
        simulatePermissionError = false
        memory.clear()
        _state.value = DEFAULT_STATE
    }

    override suspend fun refresh(): RadioPowerState = _state.value

    override suspend fun setWifiEnabled(enabled: Boolean): Result<Unit> {
        val cur = _state.value
        if (!cur.wifiAvailable) {
            return Result.failure(IllegalStateException("Wi-Fi radio unavailable"))
        }
        if (simulatePermissionError || !cur.canControlWifi) {
            return Result.failure(SecurityException("AccessDenied: cannot change WirelessEnabled"))
        }
        logger.d(TAG, "Simulated Wi-Fi -> $enabled")
        _state.value = cur.copy(wifiEnabled = enabled)
        return Result.success(Unit)
    }

    override suspend fun setBluetoothEnabled(enabled: Boolean): Result<Unit> {
        val cur = _state.value
        if (!cur.bluetoothAvailable) {
            return Result.failure(IllegalStateException("Bluetooth radio unavailable"))
        }
        if (simulatePermissionError || !cur.canControlBluetooth) {
            return Result.failure(SecurityException("AccessDenied: cannot change Adapter1.Powered"))
        }
        logger.d(TAG, "Simulated Bluetooth -> $enabled")
        _state.value = cur.copy(bluetoothEnabled = enabled)
        return Result.success(Unit)
    }

    override suspend fun setAirplaneMode(enabled: Boolean): Result<Unit> {
        val cur = _state.value
        if (!cur.hasAnyRadio) {
            return Result.failure(IllegalStateException("No radios available"))
        }
        if (enabled) {
            memory.snapshotBeforeAirplane(cur)
            var firstError: Throwable? = null
            if (cur.wifiAvailable && cur.wifiEnabled) {
                setWifiEnabled(false).onFailure { if (firstError == null) firstError = it }
            }
            if (cur.bluetoothAvailable && cur.bluetoothEnabled) {
                setBluetoothEnabled(false).onFailure { if (firstError == null) firstError = it }
            }
            return if (firstError != null) Result.failure(firstError!!) else Result.success(Unit)
        } else {
            val (wantWifi, wantBt) = memory.targetsForExit(cur)
            var firstError: Throwable? = null
            if (wantWifi != null && wantWifi != _state.value.wifiEnabled) {
                setWifiEnabled(wantWifi).onFailure { if (firstError == null) firstError = it }
            }
            if (wantBt != null && wantBt != _state.value.bluetoothEnabled) {
                setBluetoothEnabled(wantBt).onFailure { if (firstError == null) firstError = it }
            }
            return if (firstError != null) Result.failure(firstError!!) else Result.success(Unit)
        }
    }
}
