package ca.stefanm.ibus.lib.system.backends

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

internal fun backendStatusToChip(
    id: String,
    priority: Int,
    backend: OnDemandBackend,
    state: BackendRunState,
    visible: Boolean,
): StatusChip? {
    if (!visible) return null
    val short = backend.shortLabel
    return when (state) {
        BackendRunState.PAUSED -> StatusChip(
            id = id,
            priority = priority,
            label = "$short ⏸",
            icon = StatusChipIcon.INFO,
            tone = StatusChipTone.NORMAL,
            contentDescription = "${backend.displayName}: Paused",
        )
        BackendRunState.STARTING, BackendRunState.STOPPING -> StatusChip(
            id = id,
            priority = priority,
            label = "$short…",
            icon = StatusChipIcon.INFO,
            tone = StatusChipTone.WARNING,
            contentDescription = "${backend.displayName}: ${state.label}",
        )
        BackendRunState.RUNNING -> StatusChip(
            id = id,
            priority = priority,
            label = short,
            icon = StatusChipIcon.INFO,
            tone = StatusChipTone.ACCENT,
            contentDescription = "${backend.displayName}: Running",
        )
        BackendRunState.FAILED -> StatusChip(
            id = id,
            priority = priority,
            label = "$short !",
            icon = StatusChipIcon.INFO,
            tone = StatusChipTone.CRITICAL,
            contentDescription = "${backend.displayName}: Failed",
        )
        BackendRunState.UNAVAILABLE -> StatusChip(
            id = id,
            priority = priority,
            label = "$short –",
            icon = StatusChipIcon.INFO,
            tone = StatusChipTone.NORMAL,
            contentDescription = "${backend.displayName}: Unavailable",
        )
    }
}

/** Opt-in BottomBar status chip showing whether the PIM backend is running or paused (#59). */
@ApplicationScope
class PimBackendStatusChipProvider internal constructor(
    repository: OnDemandBackendsRepository,
    settingsRepository: OnDemandBackendsSettingsRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BottomBarStatusChipProvider {

    @Inject
    constructor(
        repository: OnDemandBackendsRepository,
        settingsRepository: OnDemandBackendsSettingsRepository,
    ) : this(
        repository = repository,
        settingsRepository = settingsRepository,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    override val id: String = CHIP_ID
    override val priority: Int = CHIP_PRIORITY

    override fun supportedOn(machineType: MachineType): Boolean = machineType.hasOnDemandBackends

    override val chip: StateFlow<StatusChip?> = combine(
        repository.status,
        settingsRepository.settings,
    ) { status, settings ->
        backendStatusToChip(CHIP_ID, CHIP_PRIORITY, OnDemandBackend.PIM, status.pim, settings.showPimStatusChip)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = backendStatusToChip(
            CHIP_ID, CHIP_PRIORITY, OnDemandBackend.PIM,
            repository.status.value.pim, settingsRepository.settings.value.showPimStatusChip,
        ),
    )

    companion object {
        const val CHIP_ID = "pim_backend"
        const val CHIP_PRIORITY = 35
    }
}

/** Opt-in BottomBar status chip showing whether the Maps backend is running or paused (#59). */
@ApplicationScope
class MapsBackendStatusChipProvider internal constructor(
    repository: OnDemandBackendsRepository,
    settingsRepository: OnDemandBackendsSettingsRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BottomBarStatusChipProvider {

    @Inject
    constructor(
        repository: OnDemandBackendsRepository,
        settingsRepository: OnDemandBackendsSettingsRepository,
    ) : this(
        repository = repository,
        settingsRepository = settingsRepository,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    override val id: String = CHIP_ID
    override val priority: Int = CHIP_PRIORITY

    override fun supportedOn(machineType: MachineType): Boolean = machineType.hasOnDemandBackends

    override val chip: StateFlow<StatusChip?> = combine(
        repository.status,
        settingsRepository.settings,
    ) { status, settings ->
        backendStatusToChip(CHIP_ID, CHIP_PRIORITY, OnDemandBackend.MAPS, status.maps, settings.showMapsStatusChip)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = backendStatusToChip(
            CHIP_ID, CHIP_PRIORITY, OnDemandBackend.MAPS,
            repository.status.value.maps, settingsRepository.settings.value.showMapsStatusChip,
        ),
    )

    companion object {
        const val CHIP_ID = "maps_backend"
        const val CHIP_PRIORITY = 36
    }
}
