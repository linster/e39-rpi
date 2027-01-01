package ca.stefanm.ibus.gui.debug.windows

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
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyAction
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyBindings
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyboardSettingsRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import javax.inject.Inject

/**
 * Debug / test-toolkit window for CardputerZero physical keyboard navigation,
 * thumb-key bindings (`1`/`2`/`3`/`9`/`0`), and `Fn`/`Sym`/`Caps` modifier layer
 * state & `BottomBar` status chip (#147).
 */
@ApplicationScope
class HardwareKeyboardDebugWindow @Inject constructor(
    private val hardwareKeyboardRepository: HardwareKeyboardRepository,
    private val settingsRepository: CardputerKeyboardSettingsRepository,
) : WindowManager.E39Window {

    override val title: String = "Cardputer Keyboard"
    override val size: DpSize = DpSize(540.dp, 640.dp)
    override val tag: Any = this
    override val defaultPosition = WindowManager.E39Window.DefaultPosition.ANYWHERE

    @OptIn(ExperimentalLayoutApi::class)
    override fun content(): @Composable WindowScope.() -> Unit = {
        val mods by hardwareKeyboardRepository.modifierState.collectAsState()
        val connected by hardwareKeyboardRepository.isPhysicalKeyboardConnected.collectAsState()
        val bindings by settingsRepository.bindings.collectAsState()
        val lastKey by hardwareKeyboardRepository.lastKeyEvent.collectAsState()
        val lastInput by hardwareKeyboardRepository.lastMappedInputEvent.collectAsState()
        val machineType = hardwareKeyboardRepository.currentMachineType()
        val kbdOpen = hardwareKeyboardRepository.isKeyboardOpen()

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NestingCard {
                NestingCardHeader("Keyboard state")
                Text("MachineType: ${machineType.name} (support=${machineType.physicalKeyboardSupport}, connected=$connected)")
                Text("On-screen keyboard open: $kbdOpen (thumb-key mapping ${if (connected && !kbdOpen) "ACTIVE" else "PAUSED"})")
                Text(
                    "Modifiers: FN=${mods.fnActive}, SYM=${mods.symActive}, CAPS=${mods.capsLock}, SHIFT=${mods.shiftActive} " +
                        "| Chip: ${mods.chipLabel() ?: "(hidden)"}",
                    fontWeight = FontWeight.Medium,
                )
                Text("Last key: ${lastKey?.let { "${it.keyToken} (pressed=${it.pressed})" } ?: "(none)"}")
                Text("Last mapped InputEvent: ${lastInput ?: "(none)"}")
            }

            if (machineType.hasDetachablePhysicalKeyboard) {
                NestingCard {
                    NestingCardHeader("Detachable keyboard attachment (#280)")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { hardwareKeyboardRepository.setPhysicalKeyboardAttachedOverride(true) }) {
                            Text("Attach")
                        }
                        Button(onClick = { hardwareKeyboardRepository.setPhysicalKeyboardAttachedOverride(false) }) {
                            Text("Detach")
                        }
                        Button(onClick = { hardwareKeyboardRepository.setPhysicalKeyboardAttachedOverride(null) }) {
                            Text("Auto-Detect")
                        }
                    }
                }
            }

            NestingCard {
                NestingCardHeader("Modifier layers (BottomBar chip)")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { hardwareKeyboardRepository.toggleFn() }) {
                        Text(if (mods.fnActive) "FN: ON" else "Toggle FN")
                    }
                    Button(onClick = { hardwareKeyboardRepository.toggleSym() }) {
                        Text(if (mods.symActive) "SYM: ON" else "Toggle SYM")
                    }
                    Button(onClick = { hardwareKeyboardRepository.toggleCapsLock() }) {
                        Text(if (mods.capsLock) "CAPS: ON" else "Toggle CAPS")
                    }
                    Button(onClick = { hardwareKeyboardRepository.clearModifiers() }) {
                        Text("Clear Modifiers")
                    }
                }
            }

            NestingCard {
                NestingCardHeader("Send hardware keys (uses current bindings)")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val quickKeys = listOf(
                        "1 (Left)" to bindings.knobLeftKey,
                        "2 (Prev)" to bindings.prevTrackKey,
                        "3 (Next)" to bindings.nextTrackKey,
                        "9 (Click)" to bindings.knobPressKey,
                        "0 (Right)" to bindings.knobRightKey,
                        "Esc (Menu)" to bindings.menuKey,
                        "Left Arrow" to "LEFT",
                        "Right Arrow" to "RIGHT",
                        "Enter" to "ENTER",
                    )
                    quickKeys.forEach { (label, token) ->
                        Button(onClick = {
                            hardwareKeyboardRepository.dispatchKeyEvent(HardwareKeyEvent(keyToken = token, pressed = true))
                        }) {
                            Text(label)
                        }
                    }
                }
            }

            NestingCard {
                NestingCardHeader("Active bindings (config.conf)")
                CardputerKeyAction.entries.forEach { action ->
                    Text("${action.label}: ${CardputerKeyBindings.displayName(bindings.keyFor(action))}")
                }
                Text("Arrow & Enter navigation: ${if (bindings.arrowNavigationEnabled) "On" else "Off"}")
                Row(modifier = Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { settingsRepository.resetToDefaults() }) {
                        Text("Reset Bindings")
                    }
                }
            }
        }
    }
}
