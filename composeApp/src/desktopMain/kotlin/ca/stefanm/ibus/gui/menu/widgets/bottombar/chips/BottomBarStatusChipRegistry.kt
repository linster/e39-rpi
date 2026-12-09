package ca.stefanm.ibus.gui.menu.widgets.bottombar.chips

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Inspection record for one registered [BottomBarStatusChipProvider] (used by `BottomBarDebugWindow`). */
data class StatusChipProviderSnapshot(
    val id: String,
    val priority: Int,
    val supportedOnCurrentMachine: Boolean,
    val currentChip: StatusChip?,
)

/**
 * Collects all Dagger-bound [BottomBarStatusChipProvider]s, filters them by the
 * active [MachineType], merges any runtime debug/test overrides, and publishes a
 * deterministically ordered [activeChips] flow for `BottomBarController`.
 */
@ApplicationScope
class BottomBarStatusChipRegistry internal constructor(
    private val providers: Set<BottomBarStatusChipProvider>,
    private val machineTypeProvider: () -> MachineType,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    @Inject
    constructor(
        providers: Set<@JvmSuppressWildcards BottomBarStatusChipProvider>,
        configurationStorage: ConfigurationStorage,
    ) : this(
        providers = providers,
        machineTypeProvider = { configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType] },
    )

    private val sortedProviders: List<BottomBarStatusChipProvider> =
        providers.sortedWith(compareBy<BottomBarStatusChipProvider> { it.priority }.thenBy { it.id })

    private val _debugOverrides = MutableStateFlow<Map<String, StatusChip>>(emptyMap())
    val debugOverrides: StateFlow<Map<String, StatusChip>> = _debugOverrides.asStateFlow()

    private val _machineTypeOverride = MutableStateFlow<MachineType?>(null)

    fun currentMachineType(): MachineType = _machineTypeOverride.value ?: machineTypeProvider()

    private val providerEmissions: Flow<List<StatusChipProviderSnapshot>> =
        if (sortedProviders.isEmpty()) {
            _machineTypeOverride.map { emptyList() }
        } else {
            val flows: List<Flow<StatusChip?>> = sortedProviders.map { it.chip }
            combine(
                combine(flows) { it.toList() },
                _machineTypeOverride,
            ) { chips, _ ->
                val mt = currentMachineType()
                sortedProviders.mapIndexed { idx, provider ->
                    StatusChipProviderSnapshot(
                        id = provider.id,
                        priority = provider.priority,
                        supportedOnCurrentMachine = provider.supportedOn(mt),
                        currentChip = chips[idx],
                    )
                }
            }
        }

    val providerSnapshots: StateFlow<List<StatusChipProviderSnapshot>> = providerEmissions.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = snapshotProvidersNow(),
    )

    val activeChips: StateFlow<List<StatusChip>> = combine(
        providerEmissions,
        _debugOverrides,
    ) { snapshots, overrides ->
        mergeChips(snapshots, overrides)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = mergeChips(snapshotProvidersNow(), emptyMap()),
    )

    /** Inject or replace a status chip by [StatusChip.id] (for `BottomBarDebugWindow` and `TestProbe`). */
    fun setDebugChip(chip: StatusChip) {
        _debugOverrides.value = _debugOverrides.value + (chip.id to chip)
    }

    /** Remove a single debug chip override by [id]. */
    fun removeDebugChip(id: String) {
        _debugOverrides.value = _debugOverrides.value - id
    }

    /** Clear all debug chip overrides. */
    fun clearDebugChips() {
        _debugOverrides.value = emptyMap()
    }

    /** Optional test/debug override for `MachineType` filtering; pass `null` to follow config. */
    fun setMachineTypeOverride(machineType: MachineType?) {
        _machineTypeOverride.value = machineType
    }

    private fun snapshotProvidersNow(): List<StatusChipProviderSnapshot> {
        val mt = currentMachineType()
        return sortedProviders.map { provider ->
            StatusChipProviderSnapshot(
                id = provider.id,
                priority = provider.priority,
                supportedOnCurrentMachine = provider.supportedOn(mt),
                currentChip = provider.chip.value,
            )
        }
    }

    private fun mergeChips(
        snapshots: List<StatusChipProviderSnapshot>,
        overrides: Map<String, StatusChip>,
    ): List<StatusChip> {
        val byId = LinkedHashMap<String, StatusChip>()
        for (snap in snapshots) {
            if (snap.supportedOnCurrentMachine) {
                snap.currentChip?.let { byId[it.id] = it }
            }
        }
        for ((id, chip) in overrides) {
            byId[id] = chip
        }
        return byId.values.sortedWith(StatusChipLayoutPolicy.DISPLAY_ORDER)
    }
}
