package ca.stefanm.ibus.lib.system.radio

/** Snapshot of Wi-Fi and Bluetooth radio availability, power state, and control permissions (#149). */
data class RadioPowerState(
    val wifiAvailable: Boolean,
    val wifiEnabled: Boolean,
    val bluetoothAvailable: Boolean,
    val bluetoothEnabled: Boolean,
    val canControlWifi: Boolean = wifiAvailable,
    val canControlBluetooth: Boolean = bluetoothAvailable,
) {
    val hasAnyRadio: Boolean
        get() = wifiAvailable || bluetoothAvailable

    /** True when at least one radio exists and every available radio is currently powered off. */
    val isAirplaneMode: Boolean
        get() = hasAnyRadio && (!wifiAvailable || !wifiEnabled) && (!bluetoothAvailable || !bluetoothEnabled)
}

/**
 * Pure helper remembering which radios were enabled before Airplane Mode was turned on,
 * so disabling Airplane Mode restores only the radios that were previously active.
 */
class AirplaneModeMemory {
    private var savedWifi: Boolean? = null
    private var savedBluetooth: Boolean? = null

    fun snapshotBeforeAirplane(state: RadioPowerState) {
        if (state.wifiAvailable && state.wifiEnabled || state.bluetoothAvailable && state.bluetoothEnabled) {
            savedWifi = if (state.wifiAvailable) state.wifiEnabled else null
            savedBluetooth = if (state.bluetoothAvailable) state.bluetoothEnabled else null
        }
    }

    /** Returns `(targetWifi, targetBluetooth)` when exiting Airplane Mode (`null` means do not touch). */
    fun targetsForExit(state: RadioPowerState): Pair<Boolean?, Boolean?> {
        val wantWifi = if (state.wifiAvailable) (savedWifi ?: true) else null
        val wantBluetooth = if (state.bluetoothAvailable) (savedBluetooth ?: true) else null
        savedWifi = null
        savedBluetooth = null
        // If both saved states happened to be false, turn available radios on so exiting Airplane Mode is meaningful.
        if (wantWifi != true && wantBluetooth != true) {
            return (if (state.wifiAvailable) true else null) to (if (state.bluetoothAvailable) true else null)
        }
        return wantWifi to wantBluetooth
    }

    fun clear() {
        savedWifi = null
        savedBluetooth = null
    }
}
