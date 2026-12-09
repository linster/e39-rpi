package ca.stefanm.ibus.lib.hardwareDrivers.battery

/** Warning thresholds mirroring M5Stack `CardputerZero/launcher` (`low_battery_flow.hpp`) & `e39rpi-low-battery-shutdown`. */
object BatteryThresholds {
    const val REMINDER_PERCENT = 20
    const val LOW_PERCENT = 5
    const val CRITICAL_PERCENT = 3
}

/** Standard Linux `/sys/class/power_supply/<dev>/status` states. */
enum class BatteryChargeState(val label: String) {
    CHARGING("Charging"),
    DISCHARGING("Discharging"),
    FULL("Full"),
    NOT_CHARGING("Not charging"),
    UNKNOWN("Unknown");

    companion object {
        fun fromSysfs(raw: String?): BatteryChargeState = when (raw?.trim()?.lowercase()) {
            "charging" -> CHARGING
            "discharging" -> DISCHARGING
            "full" -> FULL
            "not charging", "not_charging" -> NOT_CHARGING
            else -> UNKNOWN
        }
    }
}

/**
 * Snapshot of battery telemetry from Linux `power_supply` sysfs (`bq27220`, `test_power`,
 * or laptop `BAT0`) or [FakeBatteryRepository] (#128, #151).
 *
 * Optional attributes are `null` when absent on a given driver and formatted gracefully as `"—"`
 * in diagnostics UI.
 */
data class BatteryStatus(
    val capacityPercent: Int,
    val chargeState: BatteryChargeState,
    val voltageVolts: Double? = null,
    val currentMa: Int? = null,
    val powerMw: Int? = null,
    val tempCelsius: Double? = null,
    val chargeNowMah: Int? = null,
    val chargeFullMah: Int? = null,
    val designCapacityMah: Int? = null,
    val cycleCount: Int? = null,
    val health: String? = null,
    val technology: String? = null,
    val deviceName: String? = null,
) {
    val isCharging: Boolean get() = chargeState == BatteryChargeState.CHARGING
    val isDischarging: Boolean get() = chargeState == BatteryChargeState.DISCHARGING
    val isReminderLow: Boolean get() = isDischarging && capacityPercent <= BatteryThresholds.REMINDER_PERCENT
    val isLow: Boolean get() = isDischarging && capacityPercent <= BatteryThresholds.LOW_PERCENT
    val isCritical: Boolean get() = isDischarging && capacityPercent <= BatteryThresholds.CRITICAL_PERCENT

    /** Effective power in milliwatts: reported `power_avg` or estimated from `V * mA`. */
    val effectivePowerMw: Int?
        get() = powerMw ?: if (voltageVolts != null && currentMa != null) {
            kotlin.math.round(voltageVolts * currentMa).toInt()
        } else {
            null
        }
}
