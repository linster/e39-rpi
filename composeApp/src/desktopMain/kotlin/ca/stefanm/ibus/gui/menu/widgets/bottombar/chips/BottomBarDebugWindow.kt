package ca.stefanm.ibus.gui.menu.widgets.bottombar.chips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.debug.windows.NestingCard
import ca.stefanm.ibus.gui.debug.windows.NestingCardHeader
import ca.stefanm.ibus.gui.menu.display.DisplayMetricsRepository
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/**
 * Debug / test-toolkit window for inspecting registered [BottomBarStatusChipProvider]s,
 * injecting sample chips (all 4 tones + overflow), and testing coexistence with
 * `BottomBarViewState.MapPoiSelection` and `SlideShow` `centerContent` (#142).
 */
@ApplicationScope
class BottomBarDebugWindow @Inject constructor(
    private val registry: BottomBarStatusChipRegistry,
    private val bottomBarController: BottomBarController,
    private val displayMetricsRepository: DisplayMetricsRepository,
) : WindowManager.E39Window {

    override val title: String = "Bottom Bar & Chips"
    override val size: DpSize = DpSize(560.dp, 680.dp)
    override val tag: Any = this
    override val defaultPosition = WindowManager.E39Window.DefaultPosition.ANYWHERE

    @OptIn(ExperimentalLayoutApi::class)
    override fun content(): @Composable WindowScope.() -> Unit = {
        val snapshots by registry.providerSnapshots.collectAsState()
        val activeChips by registry.activeChips.collectAsState()
        val overrides by registry.debugOverrides.collectAsState()
        val barShowing by bottomBarController.isShowing.collectAsState()
        val viewState by bottomBarController.bottomBarViewState.collectAsState()
        val metrics by displayMetricsRepository.metrics.collectAsState()
        val layout = StatusChipLayoutPolicy.selectVisibleChips(
            chips = activeChips,
            layoutClass = metrics.layoutClass,
            hasCenterContent = viewState != BottomBarController.BottomBarViewState.DateTime,
        )

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NestingCard {
                NestingCardHeader("Bottom bar state")
                Text("MachineType: ${registry.currentMachineType().name}")
                Text("Display: ${metrics.profile.name} (${metrics.layoutClass.name}, ${metrics.targetWidthPx}x${metrics.targetHeightPx})")
                Text("Bottom bar showing: $barShowing | Center state: ${viewState::class.simpleName}")
                Text(
                    "Visible chips (${layout.visibleChips.size}/${activeChips.size}, overflow=${layout.overflowCount}, dateHidden=${layout.compactDateHidden}): " +
                        (layout.visibleChips.joinToString(", ") { "${it.id}[${it.label}:${it.tone}]" }.ifEmpty { "(none)" }),
                    fontWeight = FontWeight.Medium,
                )
            }

            NestingCard {
                NestingCardHeader("Inject sample chips")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SAMPLE_CHIPS.forEach { (buttonLabel, chip) ->
                        val active = overrides[chip.id] == chip
                        Button(onClick = {
                            if (active) registry.removeDebugChip(chip.id) else registry.setDebugChip(chip)
                        }) {
                            Text(if (active) "Remove $buttonLabel" else buttonLabel)
                        }
                    }
                }
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(onClick = {
                        OVERFLOW_SAMPLE.forEach { registry.setDebugChip(it) }
                    }) {
                        Text("Inject 5 (Overflow)")
                    }
                    Button(onClick = { registry.clearDebugChips() }) {
                        Text("Clear All Chips")
                    }
                }
            }

            NestingCard {
                NestingCardHeader("Center content coexistence")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        bottomBarController.bottomBarViewState.value =
                            BottomBarController.BottomBarViewState.DateTime
                    }) {
                        Text("DateTime (empty)")
                    }
                    Button(onClick = {
                        bottomBarController.bottomBarViewState.value =
                            BottomBarController.BottomBarViewState.MapPoiSelection(
                                flowOf(
                                    BottomBarController.BottomBarViewState.MapPoiSelection.PoiSelectionInfo(
                                        currentIndex = 1,
                                        currentItemName = "Parliament Hill Lookout",
                                        totalIndices = 4,
                                        resultCount = 12,
                                    )
                                )
                            )
                    }) {
                        Text("Sample Map POI")
                    }
                    Button(onClick = {
                        bottomBarController.bottomBarViewState.value =
                            BottomBarController.BottomBarViewState.SlideShow(
                                flowOf(
                                    BottomBarController.BottomBarViewState.SlideShow.SlideShowInfo(
                                        currentFileName = "IMG_20261209_E39.jpg",
                                        currentFileNumber = 3,
                                        totalFiles = 24,
                                        autoAdvanceRunning = true,
                                    )
                                )
                            )
                    }) {
                        Text("Sample Slideshow")
                    }
                }
            }

            NestingCard {
                NestingCardHeader("Registered providers (${snapshots.size})")
                if (snapshots.isEmpty()) {
                    Text("No BottomBarStatusChipProvider bound yet (use sample chip injectors above).")
                } else {
                    snapshots.forEach { snap ->
                        Text(
                            "${snap.id} (prio=${snap.priority}, supported=${snap.supportedOnCurrentMachine}): " +
                                (snap.currentChip?.let { "${it.label} [${it.tone}]" } ?: "(hidden)")
                        )
                    }
                }
            }
        }
    }

    companion object {
        val SAMPLE_CHIPS: List<Pair<String, StatusChip>> = listOf(
            "FN" to StatusChip("kbd_mod", 10, "FN", StatusChipIcon.KEYBOARD, StatusChipTone.ACCENT, "Keyboard FN active"),
            "SYM" to StatusChip("kbd_mod", 10, "SYM", StatusChipIcon.KEYBOARD, StatusChipTone.ACCENT, "Keyboard SYM active"),
            "HDMI" to StatusChip("hdmi", 20, "HDMI", StatusChipIcon.HDMI, StatusChipTone.ACCENT, "HDMI output active"),
            "USB" to StatusChip("usb", 25, "USB", StatusChipIcon.USB, StatusChipTone.NORMAL, "USB gadget active"),
            "AIR" to StatusChip("radio", 30, "AIR", StatusChipIcon.AIRPLANE, StatusChipTone.ACCENT, "Airplane mode"),
            "MUTE" to StatusChip("mute", 35, "MUTE", StatusChipIcon.MUTE, StatusChipTone.WARNING, "Audio muted"),
            "Bat 82%" to StatusChip("battery", 90, "82%", StatusChipIcon.BATTERY, StatusChipTone.NORMAL, "Battery 82 percent"),
            "Bat 60% Chg" to StatusChip("battery", 90, "60%", StatusChipIcon.BATTERY_CHARGING, StatusChipTone.ACCENT, "Battery 60 percent charging"),
            "Bat 15% Low" to StatusChip("battery", 90, "15%", StatusChipIcon.BATTERY, StatusChipTone.WARNING, "Battery low 15 percent"),
            "Bat 4% Crit" to StatusChip("battery", 90, "4%", StatusChipIcon.BATTERY, StatusChipTone.CRITICAL, "Battery critical 4 percent"),
        )

        val OVERFLOW_SAMPLE: List<StatusChip> = listOf(
            StatusChip("kbd_mod", 10, "FN", StatusChipIcon.KEYBOARD, StatusChipTone.ACCENT, "Keyboard FN active"),
            StatusChip("hdmi", 20, "HDMI", StatusChipIcon.HDMI, StatusChipTone.ACCENT, "HDMI output active"),
            StatusChip("usb", 25, "USB", StatusChipIcon.USB, StatusChipTone.NORMAL, "USB gadget active"),
            StatusChip("mute", 35, "MUTE", StatusChipIcon.MUTE, StatusChipTone.WARNING, "Audio muted"),
            StatusChip("battery", 90, "4%", StatusChipIcon.BATTERY, StatusChipTone.CRITICAL, "Battery critical 4 percent"),
        )
    }
}
