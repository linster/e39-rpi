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
        val nextState = runCatching {
            withSystemBus { dbus ->
                val (wifiAvailable, wifiEnabled) = readWifiState(dbus)
                val adapters = findBluetoothAdapters(dbus)
                val bluetoothAvailable = adapters.isNotEmpty()
                val bluetoothEnabled = adapters.any { readBluetoothPowered(dbus, it) }
                RadioPowerState(
                    wifiAvailable = wifiAvailable,
                    wifiEnabled = wifiEnabled,
                    bluetoothAvailable = bluetoothAvailable,
                    bluetoothEnabled = bluetoothEnabled,
                    canControlWifi = wifiAvailable,
                    canControlBluetooth = bluetoothAvailable,
                )
            }
        }.onFailure {
            logger.w(TAG, "Failed refreshing radio power state: ${it.message}")
        }.getOrElse { _state.value }
        _state.value = nextState
        nextState
    }

    override suspend fun setWifiEnabled(enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            withSystemBus { dbus ->
                val properties = dbus.getRemoteObject(NM_BUS, NM_PATH, Properties::class.java)
                properties.Set(NM_IFACE, "WirelessEnabled", enabled)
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
                    val properties = dbus.getRemoteObject(BLUEZ_BUS, adapterPath, Properties::class.java)
                    properties.Set(BLUEZ_ADAPTER_IFACE, "Powered", enabled)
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
        val currentState = refresh()
        if (enabled) {
            memory.snapshotBeforeAirplane(currentState)
            var firstError: Throwable? = null
            if (currentState.wifiAvailable && currentState.wifiEnabled) {
                setWifiEnabled(false).onFailure { if (firstError == null) firstError = it }
            }
            if (currentState.bluetoothAvailable && currentState.bluetoothEnabled) {
                setBluetoothEnabled(false).onFailure { if (firstError == null) firstError = it }
            }
            return if (firstError != null) Result.failure(firstError!!) else Result.success(Unit)
        } else {
            val (wantWifi, wantBluetooth) = memory.targetsForExit(currentState)
            var firstError: Throwable? = null
            if (wantWifi != null && wantWifi != currentState.wifiEnabled) {
                setWifiEnabled(wantWifi).onFailure { if (firstError == null) firstError = it }
            }
            if (wantBluetooth != null && wantBluetooth != currentState.bluetoothEnabled) {
                setBluetoothEnabled(wantBluetooth).onFailure { if (firstError == null) firstError = it }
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
        val properties = dbus.getRemoteObject(NM_BUS, NM_PATH, Properties::class.java)
        val hardwareEnabled = runCatching { properties.Get<Boolean>(NM_IFACE, "WirelessHardwareEnabled") }.getOrDefault(true)
        val enabled = properties.Get<Boolean>(NM_IFACE, "WirelessEnabled")
        hardwareEnabled to enabled
    }.getOrDefault(false to false)

    private fun findBluetoothAdapters(dbus: DBusConnection): List<String> = runCatching {
        val objectManager = dbus.getRemoteObject(BLUEZ_BUS, "/", ObjectManager::class.java)
        objectManager.GetManagedObjects()
            .filter { (_, interfaces) -> interfaces.containsKey(BLUEZ_ADAPTER_IFACE) }
            .keys
            .map { it.path }
            .sorted()
    }.getOrDefault(emptyList())

    private fun readBluetoothPowered(dbus: DBusConnection, adapterPath: String): Boolean = runCatching {
        val properties = dbus.getRemoteObject(BLUEZ_BUS, adapterPath, Properties::class.java)
        properties.Get<Boolean>(BLUEZ_ADAPTER_IFACE, "Powered")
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
        val currentState = _state.value
        if (!currentState.wifiAvailable) {
            return Result.failure(IllegalStateException("Wi-Fi radio unavailable"))
        }
        if (simulatePermissionError || !currentState.canControlWifi) {
            return Result.failure(SecurityException("AccessDenied: cannot change WirelessEnabled"))
        }
        logger.d(TAG, "Simulated Wi-Fi -> $enabled")
        _state.value = currentState.copy(wifiEnabled = enabled)
        return Result.success(Unit)
    }

    override suspend fun setBluetoothEnabled(enabled: Boolean): Result<Unit> {
        val currentState = _state.value
        if (!currentState.bluetoothAvailable) {
            return Result.failure(IllegalStateException("Bluetooth radio unavailable"))
        }
        if (simulatePermissionError || !currentState.canControlBluetooth) {
            return Result.failure(SecurityException("AccessDenied: cannot change Adapter1.Powered"))
        }
        logger.d(TAG, "Simulated Bluetooth -> $enabled")
        _state.value = currentState.copy(bluetoothEnabled = enabled)
        return Result.success(Unit)
    }

    override suspend fun setAirplaneMode(enabled: Boolean): Result<Unit> {
        val currentState = _state.value
        if (!currentState.hasAnyRadio) {
            return Result.failure(IllegalStateException("No radios available"))
        }
        if (enabled) {
            memory.snapshotBeforeAirplane(currentState)
            var firstError: Throwable? = null
            if (currentState.wifiAvailable && currentState.wifiEnabled) {
                setWifiEnabled(false).onFailure { if (firstError == null) firstError = it }
            }
            if (currentState.bluetoothAvailable && currentState.bluetoothEnabled) {
                setBluetoothEnabled(false).onFailure { if (firstError == null) firstError = it }
            }
            return if (firstError != null) Result.failure(firstError!!) else Result.success(Unit)
        } else {
            val (wantWifi, wantBluetooth) = memory.targetsForExit(currentState)
            var firstError: Throwable? = null
            if (wantWifi != null && wantWifi != _state.value.wifiEnabled) {
                setWifiEnabled(wantWifi).onFailure { if (firstError == null) firstError = it }
            }
            if (wantBluetooth != null && wantBluetooth != _state.value.bluetoothEnabled) {
                setBluetoothEnabled(wantBluetooth).onFailure { if (firstError == null) firstError = it }
            }
            return if (firstError != null) Result.failure(firstError!!) else Result.success(Unit)
        }
    }
}
