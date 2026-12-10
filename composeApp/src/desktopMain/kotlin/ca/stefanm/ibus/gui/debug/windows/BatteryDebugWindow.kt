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
import androidx.compose.material.Divider
import androidx.compose.material.Slider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryChargeState
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryDiagnosticsLabels
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryRepository
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryStatus
import ca.stefanm.ibus.lib.hardwareDrivers.battery.FakeBatteryRepository
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Debug toolkit window for live battery telemetry inspection & simulation (#128, #151).
 */
class BatteryDebugWindow @Inject constructor(
    private val batteryRepository: BatteryRepository,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "Battery Simulator"
    override val size: DpSize = DpSize(480.dp, 540.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        val status by batteryRepository.status.collectAsState()
        val fake = batteryRepository as? FakeBatteryRepository
        val scope = rememberCoroutineScope()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (batteryRepository.isFake) {
                    "Mode: FakeBatteryRepository (simulated)"
                } else {
                    "Mode: SysfsBatteryRepository (/sys/class/power_supply)"
                },
                fontWeight = FontWeight.Bold,
            )
            Text(BatteryDiagnosticsLabels.chargeLine(status))
            Text(BatteryDiagnosticsLabels.electricalLine(status))
            Text(BatteryDiagnosticsLabels.tempAndHealthLine(status))
            Text(BatteryDiagnosticsLabels.capacityLine(status))
            Text(BatteryDiagnosticsLabels.cyclesAndTechLine(status))
            Text(BatteryDiagnosticsLabels.deviceLine(status))

            if (fake != null) {
                Divider()
                Text("Quick Presets", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = { fake.reset() }) { Text("Normal 82%") }
                    Button(onClick = {
                        fake.simulate(
                            FakeBatteryRepository.DEFAULT_STATUS.copy(
                                capacityPercent = 60,
                                chargeState = BatteryChargeState.CHARGING,
                                voltageVolts = 4.05,
                                currentMa = 800,
                                tempCelsius = 29.5,
                            )
                        )
                    }) { Text("Charging 60%") }
                    Button(onClick = {
                        fake.simulate(
                            FakeBatteryRepository.DEFAULT_STATUS.copy(
                                capacityPercent = 15,
                                chargeState = BatteryChargeState.DISCHARGING,
                                voltageVolts = 3.55,
                                currentMa = -520,
                            )
                        )
                    }) { Text("Low 15%") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = {
                        fake.simulate(
                            FakeBatteryRepository.DEFAULT_STATUS.copy(
                                capacityPercent = 5,
                                chargeState = BatteryChargeState.DISCHARGING,
                                voltageVolts = 3.42,
                                currentMa = -540,
                            )
                        )
                    }) { Text("Very Low 5%") }
                    Button(onClick = {
                        fake.simulate(
                            FakeBatteryRepository.DEFAULT_STATUS.copy(
                                capacityPercent = 3,
                                chargeState = BatteryChargeState.DISCHARGING,
                                voltageVolts = 3.32,
                                currentMa = -560,
                            )
                        )
                    }) { Text("Critical 3%") }
                    Button(onClick = { fake.simulateMissing() }) { Text("Missing Battery") }
                }

                Divider()
                val active = status ?: FakeBatteryRepository.DEFAULT_STATUS
                Text("Charge: ${active.capacityPercent}%", fontWeight = FontWeight.SemiBold)
                Slider(
                    value = active.capacityPercent.toFloat(),
                    onValueChange = { value ->
                        fake.simulate(active.copy(capacityPercent = value.roundToInt().coerceIn(0, 100)))
                    },
                    valueRange = 0f..100f,
                )

                Text("Charge State", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        BatteryChargeState.DISCHARGING,
                        BatteryChargeState.CHARGING,
                        BatteryChargeState.FULL,
                        BatteryChargeState.NOT_CHARGING,
                    ).forEach { state ->
                        Button(onClick = {
                            val current = when (state) {
                                BatteryChargeState.CHARGING -> kotlin.math.abs(active.currentMa ?: 800)
                                BatteryChargeState.DISCHARGING -> -kotlin.math.abs(active.currentMa ?: 450)
                                else -> 0
                            }
                            fake.simulate(active.copy(chargeState = state, currentMa = current))
                        }) {
                            Text(state.label)
                        }
                    }
                }

                Button(onClick = {
                    fake.simulate(
                        BatteryStatus(
                            capacityPercent = 75,
                            chargeState = BatteryChargeState.DISCHARGING,
                            deviceName = "test_battery",
                        )
                    )
                }) {
                    Text("Simulate Partial Attributes (test_power)")
                }
            } else {
                Button(onClick = { scope.launch { batteryRepository.refresh() } }) {
                    Text("Refresh Sysfs Now")
                }
            }
        }
    }
}
