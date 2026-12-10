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
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortSwitch
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortsRepository
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortsState
import ca.stefanm.ibus.lib.hardwareDrivers.ports.FakeExpansionPortsRepository
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug toolkit window for inspecting & simulating CardputerZero Grove & EXT 5V switches (#148).
 */
class ExpansionPortsDebugWindow @Inject constructor(
    private val expansionPortsRepository: ExpansionPortsRepository,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "Expansion Ports"
    override val size: DpSize = DpSize(480.dp, 480.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        val state by expansionPortsRepository.state.collectAsState()
        val fake = expansionPortsRepository as? FakeExpansionPortsRepository
        val scope = rememberCoroutineScope()
        var permError by remember { mutableStateOf(fake?.isSimulatingPermissionError() == true) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (expansionPortsRepository.isFake) {
                    "Mode: FakeExpansionPortsRepository (simulated)"
                } else {
                    "Mode: SysfsExpansionPortsRepository (/sys/class/leds)"
                },
                fontWeight = FontWeight.Bold,
            )
            Text("Available switches: ${state.available.size} / ${ExpansionPortSwitch.entries.size}")

            Divider()
            ExpansionPortSwitch.entries.forEach { sw ->
                val avail = state.isAvailable(sw)
                val on = state.isEnabled(sw)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = on,
                            enabled = avail,
                            onCheckedChange = { checked ->
                                scope.launch { expansionPortsRepository.setEnabled(sw, checked) }
                            },
                        )
                        Text("${sw.label} (${sw.sysfsName})")
                    }
                    if (fake != null) {
                        Button(onClick = {
                            val nextAvail = if (avail) state.available - sw else state.available + sw
                            val nextSwitches = if (avail) state.switches - sw else state.switches + (sw to false)
                            fake.simulate(ExpansionPortsState(switches = nextSwitches, available = nextAvail))
                        }) {
                            Text(if (avail) "Hide" else "Show")
                        }
                    }
                }
            }

            if (fake != null) {
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = permError,
                        onCheckedChange = { checked ->
                            permError = checked
                            fake.setPermissionError(checked)
                        },
                    )
                    Text("Simulate Permission Error")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = {
                        scope.launch { expansionPortsRepository.setEnabled(ExpansionPortSwitch.GROVE_5V, true) }
                    }) {
                        Text("Grove 5V On")
                    }
                    Button(onClick = {
                        fake.simulate(ExpansionPortsState(switches = emptyMap(), available = emptySet()))
                    }) {
                        Text("Simulate Missing")
                    }
                    Button(onClick = {
                        fake.reset()
                        permError = false
                    }) {
                        Text("Reset Ports")
                    }
                }
            } else {
                Button(onClick = { scope.launch { expansionPortsRepository.refresh() } }) {
                    Text("Refresh Sysfs")
                }
            }
        }
    }
}
