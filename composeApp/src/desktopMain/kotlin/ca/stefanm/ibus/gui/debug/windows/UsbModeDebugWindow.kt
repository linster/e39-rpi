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
import ca.stefanm.ibus.lib.hardwareDrivers.usb.FakeUsbModeRepository
import ca.stefanm.ibus.lib.hardwareDrivers.usb.UsbModeRepository
import ca.stefanm.ibus.lib.hardwareDrivers.usb.UsbPortMode
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug toolkit window for inspecting & simulating CardputerZero USB Host / Gadget modes (#144).
 */
class UsbModeDebugWindow @Inject constructor(
    private val usbModeRepository: UsbModeRepository,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "USB Mode"
    override val size: DpSize = DpSize(460.dp, 420.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        val status by usbModeRepository.status.collectAsState()
        val fake = usbModeRepository as? FakeUsbModeRepository
        val scope = rememberCoroutineScope()
        var canChangeState by remember { mutableStateOf(usbModeRepository.canChange()) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (usbModeRepository.isFake) {
                    "Mode: FakeUsbModeRepository (simulated)"
                } else {
                    "Mode: SystemUsbModeRepository (/run/e39rpi-usb-mode)"
                },
                fontWeight = FontWeight.Bold,
            )
            Text("Active mode: ${status.mode.label} (${status.mode.wireToken})")
            Text("usb0 IP: ${status.usb0Ip ?: "—"}")
            Text("VBUS 5V: ${status.vbus5vEnabled} · simulated=${status.simulated}")
            Text("canChange(): ${usbModeRepository.canChange()}")
            status.lastError?.let { Text("Last error: $it") }

            Divider()
            Text("Switch Mode", fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = { scope.launch { usbModeRepository.setMode(UsbPortMode.HOST) } }) {
                    Text("Host")
                }
                Button(onClick = { scope.launch { usbModeRepository.setMode(UsbPortMode.GADGET_ETHERNET) } }) {
                    Text("USB Ethernet")
                }
                Button(onClick = { scope.launch { usbModeRepository.setMode(UsbPortMode.GADGET_STORAGE) } }) {
                    Text("Mass Storage")
                }
            }

            if (fake != null) {
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = canChangeState,
                        onCheckedChange = { checked ->
                            canChangeState = checked
                            fake.setCanChange(checked)
                        },
                    )
                    Text("Helper available (canChange)")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = { fake.setFailNext("Simulated UDC bind error") }) {
                        Text("Fail Next Switch")
                    }
                    Button(onClick = {
                        fake.reset()
                        canChangeState = fake.canChange()
                    }) {
                        Text("Reset USB Mode")
                    }
                }
            } else {
                Button(onClick = { scope.launch { usbModeRepository.refresh() } }) {
                    Text("Refresh Status")
                }
            }
        }
    }
}
