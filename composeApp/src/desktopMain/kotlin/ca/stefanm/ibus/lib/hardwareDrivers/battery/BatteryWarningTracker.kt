package ca.stefanm.ibus.lib.hardwareDrivers.battery

/** Threshold events mirrored from M5Stack's `CardputerZero/launcher` `low_battery_flow.hpp`. */
enum class BatteryWarningEvent {
    REMINDER_20,
    LOW_5,
    CRITICAL_3,
}

/**
 * Stateful, pure threshold tracker that emits each low-battery warning at most once per
 * discharge cycle and resets cleanly as soon as charging resumes (or battery disappears).
 */
class BatteryWarningTracker {
    private var warnedReminder = false
    private var warnedLow = false
    private var warnedCritical = false

    fun reset() {
        warnedReminder = false
        warnedLow = false
        warnedCritical = false
    }

    fun evaluate(status: BatteryStatus?): BatteryWarningEvent? {
        if (status == null || !status.isDischarging) {
            reset()
            return null
        }

        val pct = status.capacityPercent
        return when {
            pct <= BatteryThresholds.CRITICAL_PERCENT -> {
                warnedReminder = true
                warnedLow = true
                if (!warnedCritical) {
                    warnedCritical = true
                    BatteryWarningEvent.CRITICAL_3
                } else {
                    null
                }
            }
            pct <= BatteryThresholds.LOW_PERCENT -> {
                warnedReminder = true
                if (!warnedLow) {
                    warnedLow = true
                    BatteryWarningEvent.LOW_5
                } else {
                    null
                }
            }
            pct <= BatteryThresholds.REMINDER_PERCENT -> {
                if (!warnedReminder) {
                    warnedReminder = true
                    BatteryWarningEvent.REMINDER_20
                } else {
                    null
                }
            }
            else -> {
                // Recovered above reminder threshold (e.g. simulated slider raised back up).
                reset()
                null
            }
        }
    }
}
