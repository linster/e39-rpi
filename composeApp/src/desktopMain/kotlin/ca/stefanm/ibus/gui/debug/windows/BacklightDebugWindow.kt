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
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightRepository
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BrightnessKeyAction
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.FakeBacklightRepository
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutOption
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Debug toolkit window for inspecting & simulating hardware PWM backlight,
 * brightness hotkeys, media inhibitors, and idle dim/blank/wake (#145).
 */
class BacklightDebugWindow @Inject constructor(
    private val backlightRepository: BacklightRepository,
    private val screenTimeoutController: ScreenTimeoutController,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "Backlight & Timeout"
    override val size: DpSize = DpSize(480.dp, 520.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        val state by backlightRepository.state.collectAsState()
        val inhibitors by screenTimeoutController.activeInhibitors.collectAsState()
        val keepAwakeMedia by screenTimeoutController.keepScreenOnDuringMedia.collectAsState()
        val wakeConsumed by screenTimeoutController.wakeConsumedCount.collectAsState()
        val fake = backlightRepository as? FakeBacklightRepository
        val scope = rememberCoroutineScope()

        val badge = when {
            state == null -> "MISSING"
            !state!!.screenOn -> "BLANKED (OFF)"
            state!!.dimmed -> "DIMMED"
            else -> "ON"
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (backlightRepository.isFake) {
                    "Mode: FakeBacklightRepository (simulated)"
                } else {
                    "Mode: SysfsBacklightRepository (/sys/class/backlight)"
                },
                fontWeight = FontWeight.Bold,
            )
            Text("State: $badge")
            Text(
                "Brightness: " + (state?.let {
                    "${it.percent}% (raw ${it.rawBrightness}/${it.maxBrightness}, dev=${it.deviceName ?: "-"})"
                } ?: "—")
            )
            Text("Idle Timeout: ${ScreenTimeoutOption.formatSeconds(state?.timeoutSeconds ?: 0)}")
            Text(
                "Keep awake (media): $keepAwakeMedia · Active inhibitors: " +
                    if (inhibitors.isEmpty()) "(none)" else inhibitors.joinToString { it.label }
            )
            Text("Wake events consumed: $wakeConsumed")

            Divider()
            Text("Brightness & Hotkeys", fontWeight = FontWeight.SemiBold)
            val currentSliderPercent = (state?.percent ?: 75).toFloat()
            Slider(
                value = currentSliderPercent,
                onValueChange = { sliderValue ->
                    scope.launch { backlightRepository.setPercent(sliderValue.roundToInt(), persist = true) }
                },
                valueRange = 5f..100f,
                enabled = backlightRepository.canControl(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = { scope.launch { screenTimeoutController.handleBrightnessKey(BrightnessKeyAction.DOWN) } }) {
                    Text("Brightness -")
                }
                Button(onClick = { scope.launch { screenTimeoutController.handleBrightnessKey(BrightnessKeyAction.UP) } }) {
                    Text("Brightness +")
                }
            }

            Divider()
            Text("Idle Screen Timeout Simulation", fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = { scope.launch { screenTimeoutController.forceDim() } }) {
                    Text("Force Dim")
                }
                Button(onClick = { scope.launch { screenTimeoutController.forceBlank() } }) {
                    Text("Force Blank")
                }
                Button(onClick = { scope.launch { screenTimeoutController.wake() } }) {
                    Text("Wake")
                }
            }

            if (fake != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = { fake.simulateMissing() }) {
                        Text("Simulate Missing")
                    }
                    Button(onClick = {
                        fake.reset()
                        screenTimeoutController.resetDiagnostics()
                    }) {
                        Text("Reset Backlight")
                    }
                }
            }
        }
    }
}
