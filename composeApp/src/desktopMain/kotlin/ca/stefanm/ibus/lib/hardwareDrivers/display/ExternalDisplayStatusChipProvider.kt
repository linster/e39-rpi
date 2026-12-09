package ca.stefanm.ibus.lib.hardwareDrivers.display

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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Pluggable `BottomBar` status chip (#142, #150) showing `"HDMI"` when external
 * HDMI TV output is active on CardputerZero, and `null` (hidden) when using the
 * built-in 1.9" LCD or on non-Cardputer machines.
 */
@ApplicationScope
class HdmiStatusChipProvider internal constructor(
    externalDisplayRepository: ExternalDisplayRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BottomBarStatusChipProvider {

    @Inject
    constructor(
        externalDisplayRepository: ExternalDisplayRepository,
    ) : this(
        externalDisplayRepository = externalDisplayRepository,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    override val id: String = CHIP_ID
    override val priority: Int = CHIP_PRIORITY

    override fun supportedOn(machineType: MachineType): Boolean = machineType.hasExternalHdmiOutput

    override val chip: StateFlow<StatusChip?> = externalDisplayRepository.state
        .map { toChip(it) }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = toChip(externalDisplayRepository.state.value),
        )

    companion object {
        const val CHIP_ID = "hdmi"
        const val CHIP_PRIORITY = 20

        internal fun toChip(state: ExternalDisplayState): StatusChip? {
            if (!state.isHdmiActive) return null
            return StatusChip(
                id = CHIP_ID,
                priority = CHIP_PRIORITY,
                label = "HDMI",
                icon = StatusChipIcon.HDMI,
                tone = StatusChipTone.ACCENT,
                contentDescription = "HDMI TV output active (${state.activeResolutionLabel})",
            )
        }
    }
}
