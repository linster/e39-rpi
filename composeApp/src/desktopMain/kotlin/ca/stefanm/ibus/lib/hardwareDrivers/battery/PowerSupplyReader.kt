package ca.stefanm.ibus.lib.hardwareDrivers.battery

import java.io.File
import kotlin.math.roundToInt

/**
 * Pure Linux `/sys/class/power_supply` reader (#128, #151).
 *
 * Scans [powerSupplyRoot] in sorted directory order for the first entry where `type == "Battery"`
 * and `present != 0` (when `present` exists), matching `bq27220`, QEMU `test_power` (`test_battery`),
 * and standard laptop batteries (`BAT0`).
 */
class PowerSupplyReader(
    private val powerSupplyRoot: File = defaultRoot(),
) {
    companion object {
        const val ROOT_ENV = "E39_POWER_SUPPLY_ROOT"

        fun defaultRoot(): File {
            val fromEnv = System.getenv(ROOT_ENV)?.trim()?.takeIf { it.isNotEmpty() }
            return File(fromEnv ?: "/sys/class/power_supply")
        }
    }

    /** Returns the first present battery's telemetry, or `null` if no battery is available. */
    fun read(): BatteryStatus? {
        val entries = powerSupplyRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedBy { it.name }
            ?: return null

        val batteryDir = entries.firstOrNull { dir -> isPresentBattery(dir) } ?: return null
        val capacity = readInt(batteryDir, "capacity")?.coerceIn(0, 100) ?: return null
        val chargeState = BatteryChargeState.fromSysfs(readText(batteryDir, "status"))

        val voltageUv = readLong(batteryDir, "voltage_now")
        val voltageVolts = voltageUv?.let { it / 1_000_000.0 }

        // BQ27220 exposes `current_instant`; other drivers expose `current_now` (microamps).
        val currentUa = readLong(batteryDir, "current_instant") ?: readLong(batteryDir, "current_now")
        val currentMa = currentUa?.let { (it / 1000.0).roundToInt() }

        val powerUw = readLong(batteryDir, "power_avg") ?: readLong(batteryDir, "power_now")
        val powerMw = powerUw?.let { (it / 1000.0).roundToInt() }

        val tempDeciC = readInt(batteryDir, "temp")
        val tempCelsius = tempDeciC?.let { it / 10.0 }

        val chargeNowMah = readLong(batteryDir, "charge_now")?.let { (it / 1000.0).roundToInt() }
        val chargeFullMah = readLong(batteryDir, "charge_full")?.let { (it / 1000.0).roundToInt() }
        val designCapacityMah = readLong(batteryDir, "charge_full_design")?.let { (it / 1000.0).roundToInt() }
        val cycleCount = readInt(batteryDir, "cycle_count")?.takeIf { it >= 0 }
        val health = readText(batteryDir, "health")?.takeIf { it.isNotEmpty() }
        val technology = readText(batteryDir, "technology")?.takeIf { it.isNotEmpty() }

        return BatteryStatus(
            capacityPercent = capacity,
            chargeState = chargeState,
            voltageVolts = voltageVolts,
            currentMa = currentMa,
            powerMw = powerMw,
            tempCelsius = tempCelsius,
            chargeNowMah = chargeNowMah,
            chargeFullMah = chargeFullMah,
            designCapacityMah = designCapacityMah,
            cycleCount = cycleCount,
            health = health,
            technology = technology,
            deviceName = batteryDir.name,
        )
    }

    private fun isPresentBattery(dir: File): Boolean {
        val type = readText(dir, "type") ?: return false
        if (!type.equals("Battery", ignoreCase = true)) return false
        val present = readInt(dir, "present")
        return present == null || present != 0
    }

    private fun readText(dir: File, attr: String): String? = runCatching {
        val file = File(dir, attr)
        if (file.isFile && file.canRead()) file.readText().trim() else null
    }.getOrNull()

    private fun readInt(dir: File, attr: String): Int? = readText(dir, attr)?.toIntOrNull()
    private fun readLong(dir: File, attr: String): Long? = readText(dir, attr)?.toLongOrNull()
}
