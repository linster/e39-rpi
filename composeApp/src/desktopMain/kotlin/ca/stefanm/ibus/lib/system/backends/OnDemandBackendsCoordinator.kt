package ca.stefanm.ibus.lib.system.backends

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.map.guidance.GuidanceService
import ca.stefanm.ibus.gui.map.guidance.GuidanceSession
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Desired mutual-exclusion backend target for a given screen & guidance state. */
data class DesiredBackendState(
    val wantPim: Boolean,
    val wantMaps: Boolean,
)

/**
 * Pure mutual-exclusion policy (linster/e39-rpi-yocto#59):
 * - Active guidance ALWAYS keeps Maps running and pauses PIM.
 * - Entering a `@PimScreenDocPartition` screen (without active guidance) pauses Maps and starts PIM.
 * - Entering a `@NavigationScreenDocPartition` screen pauses PIM and starts Maps.
 * - Leaving PIM (or leaving Maps without active guidance) stops both.
 */
fun computeDesiredBackends(
    screenBackend: OnDemandBackend?,
    guidanceActive: Boolean,
): DesiredBackendState = when {
    guidanceActive -> DesiredBackendState(wantPim = false, wantMaps = true)
    screenBackend == OnDemandBackend.PIM -> DesiredBackendState(wantPim = true, wantMaps = false)
    screenBackend == OnDemandBackend.MAPS -> DesiredBackendState(wantPim = false, wantMaps = true)
    else -> DesiredBackendState(wantPim = false, wantMaps = false)
}

/**
 * Watches the active [Navigator] screen (classified via [ScreenDocPartitionClassifier])
 * and [GuidanceService] session state to start/stop `e39pim` and `e39maps` on demand
 * with mutual exclusion on `MachineType.hasOnDemandBackends` devices.
 */
@ApplicationScope
class OnDemandBackendsCoordinator internal constructor(
    private val repository: OnDemandBackendsRepository,
    private val settingsRepository: OnDemandBackendsSettingsRepository,
    private val machineTypeProvider: () -> MachineType,
    private val activeScreenClassFlow: Flow<Class<*>>,
    private val guidanceActiveFlow: Flow<Boolean>,
    private val logger: Logger,
) {
    @Inject
    constructor(
        repository: OnDemandBackendsRepository,
        settingsRepository: OnDemandBackendsSettingsRepository,
        configurationStorage: ConfigurationStorage,
        navigator: Navigator,
        guidanceService: GuidanceService,
        logger: Logger,
    ) : this(
        repository = repository,
        settingsRepository = settingsRepository,
        machineTypeProvider = { configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType] },
        activeScreenClassFlow = navigator.mainContentScreen.map { it.node.thisClass },
        guidanceActiveFlow = guidanceService.getGuidanceSessionState().map {
            it == GuidanceSession.SessionState.IN_GUIDANCE
        },
        logger = logger,
    )

    companion object {
        const val TAG = "OnDemandBackends"
    }

    /** Suspend and reconcile backend states as screens & guidance change. */
    suspend fun run() {
        if (!machineTypeProvider().hasOnDemandBackends) {
            return
        }
        repository.refresh()

        var initialized = false
        combine(
            activeScreenClassFlow.map { ScreenDocPartitionClassifier.requiredBackendFor(it) }.distinctUntilChanged(),
            guidanceActiveFlow.distinctUntilChanged(),
            settingsRepository.settings.map { it.enabled }.distinctUntilChanged(),
        ) { screenBackend, guidanceActive, enabled ->
            Triple(screenBackend, guidanceActive, enabled)
        }.distinctUntilChanged().collect { (screenBackend, guidanceActive, enabled) ->
            if (!enabled || !repository.canControl()) return@collect

            val desired = computeDesiredBackends(screenBackend, guidanceActive)
            val current = repository.status.value

            when {
                desired.wantPim -> {
                    if (current.pim != BackendRunState.RUNNING || current.maps == BackendRunState.RUNNING) {
                        logger.i(TAG, "Entering PIM partition -> switching to PIM (pausing Maps)")
                        repository.switchToPim()
                    }
                }
                desired.wantMaps -> {
                    if (current.maps != BackendRunState.RUNNING || current.pim == BackendRunState.RUNNING) {
                        logger.i(TAG, "Entering Navigation/Guidance (guidance=$guidanceActive) -> switching to Maps (pausing PIM)")
                        repository.switchToMaps()
                    }
                }
                else -> {
                    if (!initialized) {
                        // Clean slate on HMI startup (including after an OOM-kill restart).
                        if (current.pim == BackendRunState.RUNNING || current.maps == BackendRunState.RUNNING) {
                            logger.i(TAG, "HMI startup outside PIM/Maps -> stopping both backends")
                            repository.stopAll()
                        }
                    } else {
                        if (current.pim == BackendRunState.RUNNING && current.maps == BackendRunState.RUNNING) {
                            repository.stopAll()
                        } else if (current.pim == BackendRunState.RUNNING) {
                            logger.i(TAG, "Exited PIM partition -> stopping PIM backend")
                            repository.stopPim()
                        } else if (current.maps == BackendRunState.RUNNING) {
                            logger.i(TAG, "Exited Navigation partition (no active guidance) -> stopping Maps backend")
                            repository.stopMaps()
                        }
                    }
                }
            }
            initialized = true
        }
    }
}
