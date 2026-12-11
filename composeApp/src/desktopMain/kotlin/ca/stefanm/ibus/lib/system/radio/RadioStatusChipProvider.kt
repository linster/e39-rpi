package ca.stefanm.ibus.lib.system.radio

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
 * Pluggable `BottomBar` status chip (#142, #149) emitting `"AIR"` (`ACCENT` tone,
 * `StatusChipIcon.AIRPLANE`) when Airplane Mode is active on `CARDPUTER_ZERO`, and
 * `null` (hidden) during normal operation or on non-Cardputer machines.
 */
@ApplicationScope
class RadioStatusChipProvider internal constructor(
    radioPowerRepository: RadioPowerRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BottomBarStatusChipProvider {

    @Inject
    constructor(
        radioPowerRepository: RadioPowerRepository,
    ) : this(
        radioPowerRepository = radioPowerRepository,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    override val id: String = CHIP_ID
    override val priority: Int = CHIP_PRIORITY

    override fun supportedOn(machineType: MachineType): Boolean = machineType.hasRadioPowerControls

    override val chip: StateFlow<StatusChip?> = radioPowerRepository.state
        .map { toChip(it) }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = toChip(radioPowerRepository.state.value),
        )

    companion object {
        const val CHIP_ID = "radio_airplane"
        const val CHIP_PRIORITY = 30

        internal fun toChip(state: RadioPowerState): StatusChip? {
            if (!state.isAirplaneMode) return null
            return StatusChip(
                id = CHIP_ID,
                priority = CHIP_PRIORITY,
                label = "AIR",
                icon = StatusChipIcon.AIRPLANE,
                tone = StatusChipTone.ACCENT,
                contentDescription = "Airplane Mode active (Wi-Fi and Bluetooth off)",
            )
        }
    }
}
