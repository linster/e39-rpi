package ca.stefanm.ibus.lib.hardwareDrivers.battery

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Battery telemetry source (#128, #151): decouples sysfs polling ([SysfsBatteryRepository])
 * and simulation ([FakeBatteryRepository]) from `BatteryStatusChipProvider`,
 * `BatteryMonitorService`, and `BatteryDiagnosticsScreen`.
 */
interface BatteryRepository {
    val isFake: Boolean
    val status: StateFlow<BatteryStatus?>
    suspend fun refresh(): BatteryStatus?
}

/** Reads live Linux `power_supply` sysfs attributes via [PowerSupplyReader]. */
class SysfsBatteryRepository(
    private val reader: PowerSupplyReader,
    private val logger: Logger,
) : BatteryRepository {

    constructor(
        logger: Logger,
        powerSupplyRoot: File = PowerSupplyReader.defaultRoot(),
    ) : this(
        reader = PowerSupplyReader(powerSupplyRoot),
        logger = logger,
    )

    companion object {
        const val TAG = "SysfsBatteryRepository"
    }

    override val isFake: Boolean = false

    private val _status = MutableStateFlow(reader.read())
    override val status: StateFlow<BatteryStatus?> = _status.asStateFlow()

    override suspend fun refresh(): BatteryStatus? = withContext(Dispatchers.IO) {
        val next = runCatching { reader.read() }
            .onFailure { logger.w(TAG, "Failed reading power_supply sysfs: ${it.message}") }
            .getOrNull()
        _status.value = next
        next
    }
}

/**
 * Controllable in-memory battery telemetry for desktop dev, `BatteryDebugWindow`,
 * and `uitest` (#128, #151).
 */
@ApplicationScope
class FakeBatteryRepository @Inject constructor() : BatteryRepository {

    companion object {
        val DEFAULT_STATUS = BatteryStatus(
            capacityPercent = 82,
            chargeState = BatteryChargeState.DISCHARGING,
            voltageVolts = 3.85,
            currentMa = -450,
            tempCelsius = 26.0,
            chargeNowMah = 1435,
            chargeFullMah = 1750,
            designCapacityMah = 1750,
            cycleCount = 12,
            health = "Good",
            technology = "Li-poly",
            deviceName = "fake_bq27220",
        )
    }

    override val isFake: Boolean = true

    private val _status = MutableStateFlow<BatteryStatus?>(DEFAULT_STATUS)
    override val status: StateFlow<BatteryStatus?> = _status.asStateFlow()

    override suspend fun refresh(): BatteryStatus? = _status.value

    fun simulate(status: BatteryStatus?) {
        _status.value = status
    }

    fun simulateMissing() {
        _status.value = null
    }

    fun reset() {
        _status.value = DEFAULT_STATUS
    }
}
