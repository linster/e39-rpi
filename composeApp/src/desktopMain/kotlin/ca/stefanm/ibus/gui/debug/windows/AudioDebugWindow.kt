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
import ca.stefanm.ibus.gui.menu.osd.OsdHub
import ca.stefanm.ibus.gui.menu.osd.OsdMessage
import ca.stefanm.ibus.lib.audio.AudioOutputsRepository
import ca.stefanm.ibus.lib.audio.FakeAudioOutputsRepository
import ca.stefanm.ibus.lib.audio.HardwareVolumeController
import ca.stefanm.ibus.lib.audio.VolumeKeyAction
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug toolkit window for inspecting & simulating PipeWire audio outputs,
 * hardware volume/mute keys, and sink hotplug (#146).
 */
class AudioDebugWindow @Inject constructor(
    private val audioOutputsRepository: AudioOutputsRepository,
    private val hardwareVolumeController: HardwareVolumeController,
    private val osdHub: OsdHub,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "Audio & Volume"
    override val size: DpSize = DpSize(500.dp, 540.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        val outputs by audioOutputsRepository.outputs.collectAsState()
        val defaultOutput by audioOutputsRepository.defaultOutput.collectAsState()
        val isOsdVisible by osdHub.isOsdVisible.collectAsState()
        val currentOsd by osdHub.currentOsd.collectAsState()
        val fake = audioOutputsRepository as? FakeAudioOutputsRepository
        val scope = rememberCoroutineScope()
        var canChangeState by remember { mutableStateOf(audioOutputsRepository.canChange()) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (audioOutputsRepository.isFake) {
                    "Mode: FakeAudioOutputsRepository (simulated)"
                } else {
                    "Mode: PipeWireAudioOutputsRepository (pw-dump / wpctl)"
                },
                fontWeight = FontWeight.Bold,
            )
            Text("canChange(): ${audioOutputsRepository.canChange()}")
            Text(
                "Default: " + (defaultOutput?.let {
                    "${it.description} [${it.kind.label}] — ${if (it.muted) "MUTED" else "${it.volumePercent}%"}"
                } ?: "(none)")
            )
            Text("OSD visible: ${isOsdVisible && currentOsd is OsdMessage.Volume}")

            Divider()
            Text("Hardware Volume Keys", fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = { scope.launch { hardwareVolumeController.handleKey(VolumeKeyAction.DOWN) } }) {
                    Text("Vol -")
                }
                Button(onClick = { scope.launch { hardwareVolumeController.handleKey(VolumeKeyAction.UP) } }) {
                    Text("Vol +")
                }
                Button(onClick = { scope.launch { hardwareVolumeController.handleKey(VolumeKeyAction.MUTE) } }) {
                    Text("Mute")
                }
                if (!audioOutputsRepository.isFake) {
                    Button(onClick = { scope.launch { audioOutputsRepository.refresh() } }) {
                        Text("Refresh")
                    }
                }
            }

            if (fake != null) {
                Divider()
                Text("Simulate Sinks & Capabilities", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = canChangeState,
                        onCheckedChange = { checked ->
                            canChangeState = checked
                            fake.setCanChange(checked)
                        },
                    )
                    Text("HMI manages audio (canChange)")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = {
                        fake.toggleSink(FakeAudioOutputsRepository.HEADPHONES_SINK, makeDefaultWhenAdded = true)
                    }) {
                        Text("Toggle Headphones")
                    }
                    Button(onClick = {
                        fake.toggleSink(FakeAudioOutputsRepository.HDMI_SINK, makeDefaultWhenAdded = true)
                    }) {
                        Text("Toggle HDMI TV")
                    }
                    Button(onClick = {
                        fake.toggleSink(FakeAudioOutputsRepository.BLUETOOTH_SINK, makeDefaultWhenAdded = true)
                    }) {
                        Text("Toggle BT Speaker")
                    }
                }
                Button(onClick = {
                    fake.reset()
                    canChangeState = fake.canChange()
                }) {
                    Text("Reset Simulated Audio")
                }
            }

            Divider()
            Text("Outputs (${outputs.size})", fontWeight = FontWeight.SemiBold)
            if (outputs.isEmpty()) {
                Text("No audio sinks.")
            } else {
                outputs.forEach { out ->
                    val star = if (out.isDefault) "★ " else "  "
                    val vol = if (out.muted) "MUTED (${out.volumePercent}%)" else "${out.volumePercent}%"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("$star${out.description} [${out.kind.label}] — $vol")
                        if (!out.isDefault && audioOutputsRepository.canChange()) {
                            Button(onClick = { scope.launch { audioOutputsRepository.makeDefault(out) } }) {
                                Text("Default")
                            }
                        }
                    }
                }
            }
        }
    }
}
