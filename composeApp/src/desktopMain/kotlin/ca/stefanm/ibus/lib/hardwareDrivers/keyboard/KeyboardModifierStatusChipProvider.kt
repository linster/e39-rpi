package ca.stefanm.ibus.lib.hardwareDrivers.keyboard

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipProvider
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChip
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipIcon
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipTone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Pluggable `BottomBar` status chip (#142, #147, #280) showing active physical
 * keyboard layers (`FN`, `SYM`, `CAPS`, or combinations like `FN+CAPS`) when
 * a physical keyboard is attached and a layer is active, and `null` (hidden)
 * when detached or during normal typing/navigation.
 */
@ApplicationScope
class KeyboardModifierStatusChipProvider internal constructor(
    hardwareKeyboardRepository: HardwareKeyboardRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BottomBarStatusChipProvider {

    @Inject
    constructor(
        hardwareKeyboardRepository: HardwareKeyboardRepository,
    ) : this(
        hardwareKeyboardRepository = hardwareKeyboardRepository,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    override val id: String = CHIP_ID
    override val priority: Int = CHIP_PRIORITY

    override fun supportedOn(machineType: MachineType): Boolean = machineType.hasPhysicalKeyboard

    override val chip: StateFlow<StatusChip?> = combine(
        hardwareKeyboardRepository.modifierState,
        hardwareKeyboardRepository.isPhysicalKeyboardConnected,
    ) { modifiers, connected ->
        if (connected) toChip(modifiers) else null
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = if (hardwareKeyboardRepository.isPhysicalKeyboardConnected.value) {
            toChip(hardwareKeyboardRepository.modifierState.value)
        } else {
            null
        },
    )

    companion object {
        const val CHIP_ID = "keyboard_modifiers"
        const val CHIP_PRIORITY = 10

        internal fun toChip(state: KeyboardModifierState): StatusChip? {
            val label = state.chipLabel() ?: return null
            return StatusChip(
                id = CHIP_ID,
                priority = CHIP_PRIORITY,
                label = label,
                icon = StatusChipIcon.KEYBOARD,
                tone = StatusChipTone.ACCENT,
                contentDescription = "Keyboard modifier $label active",
            )
        }
    }
}
