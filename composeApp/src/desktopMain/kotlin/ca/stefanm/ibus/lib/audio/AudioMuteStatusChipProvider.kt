package ca.stefanm.ibus.lib.audio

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
 * Pluggable `BottomBar` status chip (#142, #146) emitting `"MUTE"` (`WARNING` tone,
 * `StatusChipIcon.MUTE`) whenever the default PipeWire audio output is muted, and `null`
 * (hidden) when unmuted or when no default output is active.
 */
@ApplicationScope
class AudioMuteStatusChipProvider internal constructor(
    private val audioOutputsRepository: AudioOutputsRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BottomBarStatusChipProvider {

    @Inject
    constructor(
        audioOutputsRepository: AudioOutputsRepository,
    ) : this(
        audioOutputsRepository = audioOutputsRepository,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    override val id: String = CHIP_ID
    override val priority: Int = CHIP_PRIORITY

    override fun supportedOn(machineType: MachineType): Boolean =
        machineType == MachineType.CARDPUTER_ZERO || audioOutputsRepository.canChange()

    override val chip: StateFlow<StatusChip?> = audioOutputsRepository.defaultOutput
        .map { toChip(it) }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = toChip(audioOutputsRepository.defaultOutput.value),
        )

    companion object {
        const val CHIP_ID = "audio_mute"
        const val CHIP_PRIORITY = 35

        internal fun toChip(output: AudioOutput?): StatusChip? {
            if (output == null || !output.muted) return null
            return StatusChip(
                id = CHIP_ID,
                priority = CHIP_PRIORITY,
                label = "MUTE",
                icon = StatusChipIcon.MUTE,
                tone = StatusChipTone.WARNING,
                contentDescription = "Audio muted (${output.description})",
            )
        }
    }
}
