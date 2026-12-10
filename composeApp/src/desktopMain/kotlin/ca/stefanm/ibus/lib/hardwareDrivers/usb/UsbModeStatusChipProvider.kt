package ca.stefanm.ibus.lib.hardwareDrivers.usb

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
 * Pluggable `BottomBar` status chip (#142, #144) emitting `"ETH"` (USB Ethernet) or
 * `"USB"` (Mass Storage) with `StatusChipIcon.USB` (`ACCENT` tone) when CardputerZero
 * is in a USB Device/Gadget mode, and `null` (hidden) in normal Host mode or on non-Cardputer machines.
 */
@ApplicationScope
class UsbModeStatusChipProvider internal constructor(
    usbModeRepository: UsbModeRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BottomBarStatusChipProvider {

    @Inject
    constructor(
        usbModeRepository: UsbModeRepository,
    ) : this(
        usbModeRepository = usbModeRepository,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    override val id: String = CHIP_ID
    override val priority: Int = CHIP_PRIORITY

    override fun supportedOn(machineType: MachineType): Boolean = machineType.hasUsbModeSwitch

    override val chip: StateFlow<StatusChip?> = usbModeRepository.status
        .map { toChip(it) }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = toChip(usbModeRepository.status.value),
        )

    companion object {
        const val CHIP_ID = "usb_mode"
        const val CHIP_PRIORITY = 25

        internal fun toChip(status: UsbModeStatus): StatusChip? {
            val label = status.mode.chipLabel ?: return null
            return StatusChip(
                id = CHIP_ID,
                priority = CHIP_PRIORITY,
                label = label,
                icon = StatusChipIcon.USB,
                tone = StatusChipTone.ACCENT,
                contentDescription = status.mode.label,
            )
        }
    }
}
