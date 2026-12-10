package ca.stefanm.ibus.lib.hardwareDrivers.battery

import java.util.Locale
import kotlin.math.abs

/**
 * Pure, unit-testable formatters for `BatteryDiagnosticsScreen` (#151).
 * Gracefully displays `"—"` whenever an optional sysfs attribute is absent on a driver
 * (e.g. `test_power` vs `bq27220` vs laptop `BAT0`).
 */
object BatteryDiagnosticsLabels {

    const val MISSING = "—"

    fun chargeLine(status: BatteryStatus?): String {
        if (status == null) return "Charge: No battery detected"
        return "Charge: ${status.capacityPercent}% — ${status.chargeState.label}"
    }

    fun electricalLine(status: BatteryStatus?): String {
        if (status == null) return "Power: $MISSING"
        val parts = mutableListOf<String>()
        status.voltageVolts?.let { voltageVolts ->
            parts += String.format(Locale.US, "%.2f V", voltageVolts)
        }
        status.currentMa?.let { currentMa ->
            val sign = if (currentMa > 0) "+" else ""
            parts += "${sign}${currentMa} mA"
        }
        status.effectivePowerMw?.let { powerMw ->
            parts += String.format(Locale.US, "%.2f W", abs(powerMw) / 1000.0)
        }
        return if (parts.isEmpty()) "Power: $MISSING" else "Power: ${parts.joinToString(" · ")}"
    }

    fun tempAndHealthLine(status: BatteryStatus?): String {
        if (status == null) return "Temp / Health: $MISSING"
        val tempStr = status.tempCelsius?.let { String.format(Locale.US, "%.1f °C", it) }
        val healthStr = status.health?.takeIf { it.isNotBlank() }
        val joined = listOfNotNull(tempStr, healthStr).joinToString(" · ")
        return if (joined.isEmpty()) "Temp / Health: $MISSING" else "Temp / Health: $joined"
    }

    fun capacityLine(status: BatteryStatus?): String {
        if (status == null) return "Capacity: $MISSING"
        val now = status.chargeNowMah
        val full = status.chargeFullMah
        val design = status.designCapacityMah
        val formatted = when {
            now != null && full != null -> "$now / $full mAh"
            full != null -> "$full mAh full"
            design != null -> "$design mAh design"
            else -> MISSING
        }
        return "Capacity: $formatted"
    }

    fun cyclesAndTechLine(status: BatteryStatus?): String {
        if (status == null) return "Cycles / Tech: $MISSING"
        val parts = mutableListOf<String>()
        status.cycleCount?.let { parts += "Cycles: $it" }
        status.technology?.takeIf { it.isNotBlank() }?.let { parts += it }
        return if (parts.isEmpty()) "Cycles / Tech: $MISSING" else parts.joinToString(" · ")
    }

    fun deviceLine(status: BatteryStatus?): String {
        val dev = status?.deviceName?.takeIf { it.isNotBlank() } ?: MISSING
        return "Device: $dev"
    }
}
