package ca.stefanm.ibus.lib.hardwareDrivers.battery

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
 * Pluggable `BottomBar` battery chip (#128, #142):
 * - Hidden (`null`) when no battery is present or on non-battery `MachineType`s (`E39`, `VOLVO_P2`).
 * - Priority `90` (rightmost status chip, immediately left of the date).
 * - Tones: `CRITICAL` (`<= 3%` discharging), `WARNING` (`<= 20%` discharging),
 *   `ACCENT` + lightning bolt when charging, `NORMAL` otherwise.
 */
@ApplicationScope
class BatteryStatusChipProvider internal constructor(
    batteryRepository: BatteryRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BottomBarStatusChipProvider {

    @Inject
    constructor(
        batteryRepository: BatteryRepository,
    ) : this(
        batteryRepository = batteryRepository,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    override val id: String = CHIP_ID
    override val priority: Int = CHIP_PRIORITY

    override fun supportedOn(machineType: MachineType): Boolean = machineType.hasBattery

    override val chip: StateFlow<StatusChip?> = batteryRepository.status
        .map { toChip(it) }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = toChip(batteryRepository.status.value),
        )

    companion object {
        const val CHIP_ID = "battery"
        const val CHIP_PRIORITY = 90

        internal fun toChip(status: BatteryStatus?): StatusChip? {
            if (status == null) return null
            val pct = status.capacityPercent.coerceIn(0, 100)
            val icon = if (status.isCharging) StatusChipIcon.BATTERY_CHARGING else StatusChipIcon.BATTERY
            val tone = when {
                status.isCritical -> StatusChipTone.CRITICAL
                status.isReminderLow -> StatusChipTone.WARNING
                status.isCharging -> StatusChipTone.ACCENT
                else -> StatusChipTone.NORMAL
            }
            return StatusChip(
                id = CHIP_ID,
                priority = CHIP_PRIORITY,
                label = "$pct%",
                icon = icon,
                tone = tone,
                contentDescription = "Battery $pct% (${status.chargeState.label})",
            )
        }
    }
}
