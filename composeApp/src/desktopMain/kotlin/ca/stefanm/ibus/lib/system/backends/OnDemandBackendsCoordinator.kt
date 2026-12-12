package ca.stefanm.ibus.lib.system.backends

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.map.guidance.GuidanceService
import ca.stefanm.ibus.gui.map.guidance.GuidanceSession
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
    private val pimStopGracePeriodMs: Long = DEFAULT_PIM_STOP_GRACE_PERIOD_MS,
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
        pimStopGracePeriodMs = DEFAULT_PIM_STOP_GRACE_PERIOD_MS,
    )

    companion object {
        const val TAG = "OnDemandBackends"
        /**
         * Keep PIM warm briefly after leaving Calendar/Mail/Contacts (for a non-Maps screen
         * such as Settings) so stepping out and returning doesn't incur a ~45 s stop + cold start.
         * Switching to Maps/Guidance always stops PIM immediately.
         */
        const val DEFAULT_PIM_STOP_GRACE_PERIOD_MS = 90_000L
    }

    /** Suspend and reconcile backend states as screens & guidance change. */
    suspend fun run() = coroutineScope {
        if (!machineTypeProvider().hasOnDemandBackends) {
            return@coroutineScope
        }
        repository.refresh()

        var initialized = false
        var pendingPimStop: Job? = null

        combine(
            activeScreenClassFlow.map { ScreenDocPartitionClassifier.requiredBackendFor(it) }.distinctUntilChanged(),
            guidanceActiveFlow.distinctUntilChanged(),
            settingsRepository.settings.map { it.enabled }.distinctUntilChanged(),
        ) { screenBackend, guidanceActive, enabled ->
            Triple(screenBackend, guidanceActive, enabled)
        }.distinctUntilChanged().collect { (screenBackend, guidanceActive, enabled) ->
            if (!enabled || !repository.canControl()) {
                pendingPimStop?.cancel()
                pendingPimStop = null
                return@collect
            }

            val desired = computeDesiredBackends(screenBackend, guidanceActive)
            val current = repository.status.value

            when {
                desired.wantPim -> {
                    if (pendingPimStop?.isActive == true) {
                        logger.i(TAG, "Re-entered PIM partition before grace period elapsed -> keeping PIM running")
                    }
                    pendingPimStop?.cancel()
                    pendingPimStop = null
                    if (current.pim != BackendRunState.RUNNING || current.maps == BackendRunState.RUNNING) {
                        logger.i(TAG, "Entering PIM partition -> switching to PIM (pausing Maps)")
                        repository.switchToPim()
                    }
                }
                desired.wantMaps -> {
                    pendingPimStop?.cancel()
                    pendingPimStop = null
                    if (current.maps != BackendRunState.RUNNING || current.pim == BackendRunState.RUNNING) {
                        logger.i(TAG, "Entering Navigation/Guidance (guidance=$guidanceActive) -> switching to Maps (pausing PIM)")
                        repository.switchToMaps()
                    }
                }
                else -> {
                    if (!initialized) {
                        pendingPimStop?.cancel()
                        pendingPimStop = null
                        // Clean slate on HMI startup (including after an OOM-kill restart).
                        if (current.pim == BackendRunState.RUNNING || current.maps == BackendRunState.RUNNING) {
                            logger.i(TAG, "HMI startup outside PIM/Maps -> stopping both backends")
                            repository.stopAll()
                        }
                    } else {
                        if (current.pim == BackendRunState.RUNNING && current.maps == BackendRunState.RUNNING) {
                            pendingPimStop?.cancel()
                            pendingPimStop = null
                            repository.stopAll()
                        } else if (current.pim == BackendRunState.RUNNING) {
                            if (pimStopGracePeriodMs <= 0L) {
                                logger.i(TAG, "Exited PIM partition -> stopping PIM backend")
                                repository.stopPim()
                            } else if (pendingPimStop?.isActive != true) {
                                logger.i(TAG, "Exited PIM partition -> scheduling PIM stop in ${pimStopGracePeriodMs / 1000}s")
                                pendingPimStop = launch {
                                    delay(pimStopGracePeriodMs)
                                    if (repository.status.value.pim == BackendRunState.RUNNING) {
                                        logger.i(TAG, "PIM idle grace period elapsed -> stopping PIM backend")
                                        repository.stopPim()
                                    }
                                }
                            }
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
