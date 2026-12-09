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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.system.FakeSystemPowerController
import ca.stefanm.ibus.lib.system.SystemPowerController
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug toolkit window for inspecting & simulating system power control (#143).
 */
class PowerDebugWindow @Inject constructor(
    private val systemPowerController: SystemPowerController,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "Power Control"
    override val size: DpSize = DpSize(440.dp, 460.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        val capabilities by systemPowerController.capabilities.collectAsState()
        val lastAction by systemPowerController.lastAction.collectAsState()
        val history by systemPowerController.actionHistory.collectAsState()
        val fake = systemPowerController as? FakeSystemPowerController
        val scope = rememberCoroutineScope()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (systemPowerController.isFake) {
                    "Mode: Fake (dry-run intercepted)"
                } else {
                    "Mode: System (PiLifecycle)"
                },
                fontWeight = FontWeight.Bold,
            )
            Text("canPowerControl(): ${capabilities.canPowerControl}")
            Text("canRestartHmi(): ${capabilities.canRestartHmi}")
            Text("Last action: ${lastAction?.wireCommand ?: "(none)"}")

            if (fake != null) {
                Divider()
                Text("Simulate Capabilities", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = capabilities.canPowerControl,
                        onCheckedChange = { enabled ->
                            fake.setCapabilities(
                                canPowerControl = enabled,
                                canRestartHmi = capabilities.canRestartHmi,
                            )
                        },
                    )
                    Text("Power Control (poweroff / reboot)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = capabilities.canRestartHmi,
                        onCheckedChange = { enabled ->
                            fake.setCapabilities(
                                canPowerControl = capabilities.canPowerControl,
                                canRestartHmi = enabled,
                            )
                        },
                    )
                    Text("Restart HMI (systemd user unit)")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = { scope.launch { fake.poweroff() } }) {
                        Text("Sim Power Off")
                    }
                    Button(onClick = { scope.launch { fake.reboot() } }) {
                        Text("Sim Reboot")
                    }
                    Button(onClick = { fake.clearHistory() }) {
                        Text("Clear History")
                    }
                }
            } else {
                Button(onClick = { systemPowerController.refreshCapabilities() }) {
                    Text("Refresh Capabilities")
                }
            }

            Divider()
            Text("Requested Action History (${history.size})", fontWeight = FontWeight.SemiBold)
            if (history.isEmpty()) {
                Text("No power actions recorded yet.")
            } else {
                history.asReversed().forEach { record ->
                    val status = if (record.success) "OK" else "FAILED"
                    Text("• ${record.action.wireCommand} [$status] — ${record.detail}")
                }
            }
        }
    }
}
