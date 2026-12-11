package ca.stefanm.ibus.gui.debug.windows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Checkbox
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.system.radio.FakeRadioPowerRepository
import ca.stefanm.ibus.lib.system.radio.RadioPowerRepository
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug toolkit window for inspecting & simulating Wi-Fi / Bluetooth radio power,
 * missing adapters, D-Bus permission errors, and Airplane Mode (#149).
 */
class RadioPowerDebugWindow @Inject constructor(
    private val radioPowerRepository: RadioPowerRepository,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "Radio Power"
    override val size: DpSize = DpSize(460.dp, 480.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        val state by radioPowerRepository.state.collectAsState()
        val fake = radioPowerRepository as? FakeRadioPowerRepository
        val scope = rememberCoroutineScope()
        var permissionError by remember { mutableStateOf(fake?.isSimulatingPermissionError() == true) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (radioPowerRepository.isFake) {
                    "Mode: FakeRadioPowerRepository (simulated)"
                } else {
                    "Mode: DbusRadioPowerRepository (NetworkManager + BlueZ)"
                },
                fontWeight = FontWeight.Bold,
            )
            Text("Airplane Mode: ${if (state.isAirplaneMode) "ON" else "OFF"}")
            Text("Wi-Fi: available=${state.wifiAvailable}, enabled=${state.wifiEnabled}")
            Text("Bluetooth: available=${state.bluetoothAvailable}, enabled=${state.bluetoothEnabled}")

            Divider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = { scope.launch { radioPowerRepository.setAirplaneMode(true) } }) {
                    Text("Airplane On")
                }
                Button(onClick = { scope.launch { radioPowerRepository.setAirplaneMode(false) } }) {
                    Text("Airplane Off")
                }
                Button(onClick = { scope.launch { radioPowerRepository.refresh() } }) {
                    Text("Refresh")
                }
            }

            if (fake != null) {
                Divider()
                Text("Simulate Hardware & Permissions", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.wifiAvailable,
                        onCheckedChange = { available ->
                            fake.simulate(state.copy(wifiAvailable = available, canControlWifi = available, wifiEnabled = if (available) state.wifiEnabled else false))
                        },
                    )
                    Text("Wi-Fi Adapter Present")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.wifiEnabled,
                        enabled = state.wifiAvailable,
                        onCheckedChange = { enabled ->
                            scope.launch { fake.setWifiEnabled(enabled) }
                        },
                    )
                    Text("Wi-Fi Radio Enabled")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.bluetoothAvailable,
                        onCheckedChange = { available ->
                            fake.simulate(state.copy(bluetoothAvailable = available, canControlBluetooth = available, bluetoothEnabled = if (available) state.bluetoothEnabled else false))
                        },
                    )
                    Text("Bluetooth Adapter Present")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.bluetoothEnabled,
                        enabled = state.bluetoothAvailable,
                        onCheckedChange = { enabled ->
                            scope.launch { fake.setBluetoothEnabled(enabled) }
                        },
                    )
                    Text("Bluetooth Radio Enabled")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = permissionError,
                        onCheckedChange = { checked ->
                            permissionError = checked
                            fake.setPermissionError(checked)
                        },
                    )
                    Text("Simulate D-Bus Permission Error (AccessDenied)")
                }
                Button(onClick = {
                    fake.reset()
                    permissionError = false
                }) {
                    Text("Reset Simulated Radios")
                }
            }
        }
    }
}
