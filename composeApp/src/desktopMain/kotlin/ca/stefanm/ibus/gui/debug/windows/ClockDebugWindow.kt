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
import ca.stefanm.ibus.gui.generalSettings.DateTimeLabels
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.system.ClockSettingsRepository
import ca.stefanm.ibus.lib.system.ClockStatus
import ca.stefanm.ibus.lib.system.FakeClockSettingsRepository
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/**
 * Debug toolkit window for inspecting & simulating system clock, NTP,
 * and hardware RTC (`RX8130CE` / `PL031`) telemetry (#152).
 */
class ClockDebugWindow @Inject constructor(
    private val clockSettingsRepository: ClockSettingsRepository,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "Clock & RTC"
    override val size: DpSize = DpSize(480.dp, 500.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        val status by clockSettingsRepository.status.collectAsState()
        val fake = clockSettingsRepository as? FakeClockSettingsRepository
        val lastManual = fake?.lastManualTime?.collectAsState()?.value
        val scope = rememberCoroutineScope()
        var canChangeState by remember { mutableStateOf(clockSettingsRepository.canChange()) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (clockSettingsRepository.isFake) {
                    "Mode: FakeClockSettingsRepository (simulated)"
                } else {
                    "Mode: SystemClockSettingsRepository (timedatectl + /sys/class/rtc)"
                },
                fontWeight = FontWeight.Bold,
            )
            Text(DateTimeLabels.internetTime(status))
            Text(DateTimeLabels.hardwareClock(status) ?: "Hardware clock: none (software saved)")
            Text("RTC device: ${status?.rtcName ?: "—"} · UTC: ${status?.rtcTimeUtc ?: "—"}")
            Text("canChange(): ${clockSettingsRepository.canChange()}")
            if (lastManual != null) {
                Text("Last manual set: ${DateTimeLabels.describe(lastManual)}")
            }

            if (fake != null) {
                Divider()
                Text("Quick Presets", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = {
                        fake.simulate(
                            ClockStatus(
                                internetTime = true,
                                synchronized = true,
                                rtcPresent = true,
                                rtcName = "rtc-rx8130",
                                rtcTimeUtc = Instant.now(),
                            )
                        )
                    }) { Text("RX8130 Synced") }
                    Button(onClick = {
                        fake.simulate(
                            ClockStatus(
                                internetTime = true,
                                synchronized = true,
                                rtcPresent = true,
                                rtcName = "rtc-pl031",
                                rtcTimeUtc = Instant.now(),
                            )
                        )
                    }) { Text("PL031 Synced") }
                    Button(onClick = {
                        fake.simulate(
                            ClockStatus(
                                internetTime = false,
                                synchronized = false,
                                rtcPresent = true,
                                rtcName = "rtc-rx8130",
                                rtcTimeUtc = Instant.ofEpochSecond(0),
                            )
                        )
                    }) { Text("RTC Reset (1970)") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = {
                        fake.simulate(
                            ClockStatus(
                                internetTime = true,
                                synchronized = true,
                                rtcPresent = false,
                                rtcName = null,
                                rtcTimeUtc = null,
                            )
                        )
                    }) { Text("No RTC (Pi 4 E39)") }
                    Button(onClick = {
                        fake.reset()
                        canChangeState = fake.canChange()
                    }) { Text("Reset") }
                }

                Divider()
                val currentStatus = status ?: FakeClockSettingsRepository.defaultStatus()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = currentStatus.rtcPresent,
                        onCheckedChange = { present ->
                            fake.simulate(
                                currentStatus.copy(
                                    rtcPresent = present,
                                    rtcName = if (present) (currentStatus.rtcName ?: "rtc-rx8130") else null,
                                    rtcTimeUtc = if (present) (currentStatus.rtcTimeUtc ?: Instant.now()) else null,
                                )
                            )
                        },
                    )
                    Text("Hardware RTC Present")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = currentStatus.internetTime,
                        onCheckedChange = { enabled ->
                            fake.simulate(currentStatus.copy(internetTime = enabled, synchronized = if (!enabled) false else currentStatus.synchronized))
                        },
                    )
                    Text("NTP Enabled")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = currentStatus.synchronized,
                        enabled = currentStatus.internetTime,
                        onCheckedChange = { synced ->
                            fake.simulate(currentStatus.copy(synchronized = synced))
                        },
                    )
                    Text("NTP Synchronized")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = canChangeState,
                        onCheckedChange = { checked ->
                            canChangeState = checked
                            fake.setCanChange(checked)
                        },
                    )
                    Text("Can Change (helper installed)")
                }
            } else {
                Button(onClick = { scope.launch { clockSettingsRepository.refresh() } }) {
                    Text("Refresh Status")
                }
            }
        }
    }
}
