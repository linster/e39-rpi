package ca.stefanm.ibus.gui.menu.display

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.debug.windows.NestingCard
import ca.stefanm.ibus.gui.debug.windows.NestingCardHeader
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.hardwareDrivers.display.DisplayOutputPolicy
import ca.stefanm.ibus.lib.hardwareDrivers.display.DisplayOutputTarget
import ca.stefanm.ibus.lib.hardwareDrivers.display.ExternalDisplayRepository
import ca.stefanm.ibus.lib.hardwareDrivers.display.FakeExternalDisplayRepository
import javax.inject.Inject

/**
 * Developer switcher for testing target machine screen sizes (E39, Volvo P2,
 * Cardputer Zero, HDMI, Custom) and desktop dev zoom live on a laptop, with a
 * "Save to config" button to persist the chosen setup to `config.conf` (#130),
 * plus CardputerZero HDMI TV hotplug simulation (#150).
 */
@ApplicationScope
class DisplayDebugWindow @Inject constructor(
    private val displayMetricsRepository: DisplayMetricsRepository,
    private val externalDisplayRepository: ExternalDisplayRepository,
) : WindowManager.E39Window {

    override val title: String = "Display & Screen"
    override val size = DpSize(560.dp, 760.dp)
    override val tag: Any = this
    override val defaultPosition = WindowManager.E39Window.DefaultPosition.ANYWHERE

    @OptIn(ExperimentalLayoutApi::class)
    override fun content(): @Composable WindowScope.() -> Unit = {
        val metrics by displayMetricsRepository.metrics.collectAsState()
        val saved by displayMetricsRepository.savedSettings.collectAsState()
        val preview by displayMetricsRepository.previewOverride.collectAsState()
        val actualViewport by displayMetricsRepository.actualScreenPx.collectAsState()
        val osDensity = androidx.compose.ui.platform.LocalDensity.current
        val active = preview ?: saved
        val hasUnsaved = preview != null && preview != saved

        var customWidth by remember(active.customSize) { mutableStateOf(active.customSize.first.toString()) }
        var customHeight by remember(active.customSize) { mutableStateOf(active.customSize.second.toString()) }
        var statusNote by remember { mutableStateOf<String?>(null) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NestingCard(Modifier.fillMaxWidth()) {
                NestingCardHeader("Active Display Metrics")
                Text("Profile: ${metrics.profile.label}" + if (hasUnsaved) " (preview, unsaved)" else " (saved)", fontWeight = FontWeight.Bold)
                Text("Target hardware size: ${metrics.targetWidthPx} × ${metrics.targetHeightPx} px (${metrics.layoutClass})")
                Text("Desired content size: ${metrics.windowSize.width.value.toInt()} × ${metrics.windowSize.height.value.toInt()} dp (devZoom ${metrics.devZoom}×)")
                actualViewport?.let { (w, h) ->
                    Text("Measured HMI viewport: $w × $h px (OS density ${osDensity.density}×, fontScale ${osDensity.fontScale}×)")
                }
                Text("Canonical logical size: ${"%.0f".format(metrics.logicalSize.width.value)} × ${"%.0f".format(metrics.logicalSize.height.value)} dp (uiScale ${metrics.uiScale}×, effective ${metrics.effectiveDensityScale}×)")
                Text("Mode: ${if (metrics.isKiosk) "Kiosk (maximized)" else "Desktop dev (floating)"}")
            }

            NestingCard(Modifier.fillMaxWidth()) {
                NestingCardHeader("Target Display Preset")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DisplayProfile.entries.forEach { profile ->
                        val selected = active.profile == profile
                        Button(
                            onClick = {
                                statusNote = null
                                displayMetricsRepository.setPreview(
                                    profile = profile,
                                    devZoom = profile.defaultDevZoom,
                                    customSize = active.customSize,
                                )
                            },
                            colors = if (selected) ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.colors.secondary)
                                     else ButtonDefaults.buttonColors(),
                        ) {
                            Text(profile.label)
                        }
                    }
                }

                if (active.profile == DisplayProfile.CUSTOM) {
                    Row(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = customWidth,
                            onValueChange = { customWidth = it },
                            label = { Text("Width px") },
                            singleLine = true,
                            modifier = Modifier.width(120.dp),
                        )
                        OutlinedTextField(
                            value = customHeight,
                            onValueChange = { customHeight = it },
                            label = { Text("Height px") },
                            singleLine = true,
                            modifier = Modifier.width(120.dp),
                        )
                        Button(onClick = {
                            val w = customWidth.trim().toIntOrNull()
                            val h = customHeight.trim().toIntOrNull()
                            if (w != null && h != null && w >= 160 && h >= 120) {
                                statusNote = null
                                displayMetricsRepository.setPreview(
                                    profile = DisplayProfile.CUSTOM,
                                    devZoom = active.devZoom,
                                    customSize = w to h,
                                )
                            } else {
                                statusNote = "Enter width >= 160 and height >= 120."
                            }
                        }) {
                            Text("Apply Size")
                        }
                    }
                }
            }

            NestingCard(Modifier.fillMaxWidth()) {
                NestingCardHeader("Developer Zoom (desktop only)")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DisplayMetrics.DEV_ZOOM_PRESETS.forEach { zoom ->
                        val selected = active.devZoom == zoom
                        Button(
                            onClick = {
                                statusNote = null
                                displayMetricsRepository.setPreview(
                                    profile = active.profile,
                                    devZoom = zoom,
                                    customSize = active.customSize,
                                )
                            },
                            colors = if (selected) ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.colors.secondary)
                                     else ButtonDefaults.buttonColors(),
                        ) {
                            Text("${zoom}×")
                        }
                    }
                }
            }

            val extState by externalDisplayRepository.state.collectAsState()
            val fakeExt = externalDisplayRepository as? FakeExternalDisplayRepository
            NestingCard(Modifier.fillMaxWidth()) {
                NestingCardHeader("External HDMI / TV Simulation (#150)")
                Text("Output: ${extState.activeOutput.label} (${extState.activeResolutionLabel}) | HDMI cable: ${if (extState.hdmiConnected) "Connected" else "Unplugged"} | Policy: ${extState.policy.token}")
                if (fakeExt != null) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(onClick = {
                            fakeExt.simulate(hdmiConnected = true, activeOutput = DisplayOutputTarget.HDMI, widthPx = 1920, heightPx = 1080, policy = DisplayOutputPolicy.AUTO)
                            displayMetricsRepository.setPreview(profile = DisplayProfile.HDMI_1080P, devZoom = DisplayProfile.HDMI_1080P.defaultDevZoom)
                            statusNote = "Simulated 1080p TV plugged in over HDMI."
                        }) {
                            Text("Plug 1080p TV")
                        }
                        Button(onClick = {
                            fakeExt.simulate(hdmiConnected = true, activeOutput = DisplayOutputTarget.HDMI, widthPx = 1280, heightPx = 720, policy = DisplayOutputPolicy.AUTO)
                            displayMetricsRepository.setPreview(profile = DisplayProfile.HDMI_720P, devZoom = DisplayProfile.HDMI_720P.defaultDevZoom)
                            statusNote = "Simulated 720p TV plugged in over HDMI."
                        }) {
                            Text("Plug 720p TV")
                        }
                        Button(onClick = {
                            fakeExt.simulate(hdmiConnected = false, activeOutput = DisplayOutputTarget.LCD, widthPx = 320, heightPx = 170, policy = DisplayOutputPolicy.AUTO)
                            displayMetricsRepository.setPreview(profile = DisplayProfile.CARDPUTER_ZERO, devZoom = 1.0f)
                            statusNote = "Simulated TV unplugged (back to 320×170 LCD)."
                        }) {
                            Text("Unplug TV (LCD 320×170)")
                        }
                    }
                } else {
                    Text("Live OS display state (enable windowManagerConfig.useFakeExternalDisplay for hotplug simulation).")
                }
            }

            NestingCard(Modifier.fillMaxWidth()) {
                NestingCardHeader("Saved Configuration")
                Text("Saved: ${saved.profile.label}, ${saved.customSize.first}×${saved.customSize.second}, devZoom ${saved.devZoom}×")
                displayMetricsRepository.configFile?.let { Text("File: ${it.absolutePath}") }
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = {
                        val persisted = displayMetricsRepository.saveCurrentToConfig()
                        val where = displayMetricsRepository.configFile?.name ?: "config.conf"
                        statusNote = "Saved ${persisted.profile.name} (${persisted.customSize.first}×${persisted.customSize.second}, ${persisted.devZoom}×) to $where."
                    }) {
                        Text("Save to config")
                    }
                    Button(
                        enabled = hasUnsaved,
                        onClick = {
                            displayMetricsRepository.clearPreview()
                            statusNote = "Reverted to saved config."
                        },
                    ) {
                        Text("Revert to saved")
                    }
                }
                statusNote?.let {
                    Text(it, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
