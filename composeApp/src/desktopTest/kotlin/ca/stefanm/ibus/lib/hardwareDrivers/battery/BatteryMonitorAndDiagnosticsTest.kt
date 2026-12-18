package ca.stefanm.ibus.lib.hardwareDrivers.battery

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipIcon
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipTone
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class BatteryMonitorAndDiagnosticsTest {

    @Test
    fun powerSupplyReaderParsesFullBq27220SysfsAndSkipsMainsOrAbsent() {
        val root = Files.createTempDirectory("power-supply-test").toFile()
        try {
            // Non-battery entry should be skipped.
            val ac = File(root, "AC").apply { mkdirs() }
            File(ac, "type").writeText("Mains\n")
            File(ac, "online").writeText("1\n")

            // Absent battery (present=0) should be skipped.
            val bat0 = File(root, "BAT0").apply { mkdirs() }
            File(bat0, "type").writeText("Battery\n")
            File(bat0, "present").writeText("0\n")
            File(bat0, "capacity").writeText("50\n")

            // Real BQ27220 battery entry.
            val bq = File(root, "bq27220").apply { mkdirs() }
            File(bq, "type").writeText("Battery\n")
            File(bq, "present").writeText("1\n")
            File(bq, "capacity").writeText("82\n")
            File(bq, "status").writeText("Discharging\n")
            File(bq, "voltage_now").writeText("3850000\n")
            File(bq, "current_instant").writeText("-450000\n")
            File(bq, "current_now").writeText("-300000\n")
            File(bq, "temp").writeText("265\n")
            File(bq, "charge_now").writeText("1435000\n")
            File(bq, "charge_full").writeText("1750000\n")
            File(bq, "charge_full_design").writeText("1800000\n")
            File(bq, "cycle_count").writeText("14\n")
            File(bq, "health").writeText("Good\n")
            File(bq, "technology").writeText("Li-poly\n")

            val status = PowerSupplyReader(root).read()
            assertNotNull(status)
            assertEquals(82, status!!.capacityPercent)
            assertEquals(BatteryChargeState.DISCHARGING, status.chargeState)
            assertEquals(3.85, status.voltageVolts!!, 0.001)
            // Prefers current_instant over current_now.
            assertEquals(-450, status.currentMa)
            assertEquals(26.5, status.tempCelsius!!, 0.01)
            assertEquals(1435, status.chargeNowMah)
            assertEquals(1750, status.chargeFullMah)
            assertEquals(1800, status.designCapacityMah)
            assertEquals(14, status.cycleCount)
            assertEquals("Good", status.health)
            assertEquals("Li-poly", status.technology)
            assertEquals("bq27220", status.deviceName)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun powerSupplyReaderFallsBackToCurrentNowAndHandlesPartialAndInvalidAttributes() {
        val root = Files.createTempDirectory("power-supply-partial").toFile()
        try {
            val testBat = File(root, "test_battery").apply { mkdirs() }
            File(testBat, "type").writeText("Battery\n")
            File(testBat, "capacity").writeText("60\n")
            File(testBat, "status").writeText("Charging\n")
            File(testBat, "current_now").writeText("800000\n")
            File(testBat, "temp").writeText("not-a-number\n")

            val status = PowerSupplyReader(root).read()
            assertNotNull(status)
            assertEquals(60, status!!.capacityPercent)
            assertEquals(BatteryChargeState.CHARGING, status.chargeState)
            assertEquals(800, status.currentMa)
            assertNull(status.voltageVolts)
            assertNull(status.tempCelsius)
            assertNull(status.cycleCount)
            assertNull(status.health)
            assertEquals("test_battery", status.deviceName)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryWarningTrackerFiresOncePerThresholdPerDischargeCycleAndResetsOnCharging() {
        val tracker = BatteryWarningTracker()

        // Normal discharging: no warning.
        assertNull(tracker.evaluate(BatteryStatus(82, BatteryChargeState.DISCHARGING)))
        assertNull(tracker.evaluate(BatteryStatus(21, BatteryChargeState.DISCHARGING)))

        // <= 20% reminder fires once.
        assertEquals(
            BatteryWarningEvent.REMINDER_20,
            tracker.evaluate(BatteryStatus(20, BatteryChargeState.DISCHARGING)),
        )
        assertNull(tracker.evaluate(BatteryStatus(15, BatteryChargeState.DISCHARGING)))

        // <= 5% low warning fires once.
        assertEquals(
            BatteryWarningEvent.LOW_5,
            tracker.evaluate(BatteryStatus(5, BatteryChargeState.DISCHARGING)),
        )
        assertNull(tracker.evaluate(BatteryStatus(4, BatteryChargeState.DISCHARGING)))

        // <= 3% critical warning fires once.
        assertEquals(
            BatteryWarningEvent.CRITICAL_3,
            tracker.evaluate(BatteryStatus(3, BatteryChargeState.DISCHARGING)),
        )
        assertNull(tracker.evaluate(BatteryStatus(2, BatteryChargeState.DISCHARGING)))

        // Charging resets the cycle so the next discharge warns again.
        assertNull(tracker.evaluate(BatteryStatus(3, BatteryChargeState.CHARGING)))
        assertEquals(
            BatteryWarningEvent.REMINDER_20,
            tracker.evaluate(BatteryStatus(18, BatteryChargeState.DISCHARGING)),
        )
    }

    @Test
    fun batteryStatusChipProviderMapsTonesIconsAndMachineTypes() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeBatteryRepository()
        val provider = BatteryStatusChipProvider(fake, backgroundScope)

        assertTrue(provider.supportedOn(MachineType.CARDPUTER_ZERO))
        assertTrue(provider.supportedOn(MachineType.SURFACE_RT))
        assertFalse(provider.supportedOn(MachineType.E39))
        assertFalse(provider.supportedOn(MachineType.VOLVO_P2))

        // Default 82% discharging -> NORMAL + BATTERY.
        assertEquals("82%", provider.chip.value?.label)
        assertEquals(StatusChipIcon.BATTERY, provider.chip.value?.icon)
        assertEquals(StatusChipTone.NORMAL, provider.chip.value?.tone)

        // Charging -> ACCENT + BATTERY_CHARGING.
        fake.simulate(BatteryStatus(60, BatteryChargeState.CHARGING))
        assertEquals("60%", provider.chip.value?.label)
        assertEquals(StatusChipIcon.BATTERY_CHARGING, provider.chip.value?.icon)
        assertEquals(StatusChipTone.ACCENT, provider.chip.value?.tone)

        // <= 20% discharging -> WARNING.
        fake.simulate(BatteryStatus(15, BatteryChargeState.DISCHARGING))
        assertEquals("15%", provider.chip.value?.label)
        assertEquals(StatusChipTone.WARNING, provider.chip.value?.tone)

        // <= 3% discharging -> CRITICAL.
        fake.simulate(BatteryStatus(3, BatteryChargeState.DISCHARGING))
        assertEquals("3%", provider.chip.value?.label)
        assertEquals(StatusChipTone.CRITICAL, provider.chip.value?.tone)

        // Missing battery -> hidden.
        fake.simulateMissing()
        assertNull(provider.chip.value)
    }

    @Test
    fun batteryDiagnosticsLabelsFormatsFullPartialAndMissingTelemetry() {
        val full = FakeBatteryRepository.DEFAULT_STATUS
        assertEquals("Charge: 82% — Discharging", BatteryDiagnosticsLabels.chargeLine(full))
        assertEquals("Power: 3.85 V · -450 mA · 1.73 W", BatteryDiagnosticsLabels.electricalLine(full))
        assertEquals("Temp / Health: 26.0 °C · Good", BatteryDiagnosticsLabels.tempAndHealthLine(full))
        assertEquals("Capacity: 1435 / 1750 mAh", BatteryDiagnosticsLabels.capacityLine(full))
        assertEquals("Cycles: 12 · Li-poly", BatteryDiagnosticsLabels.cyclesAndTechLine(full))
        assertEquals("Device: fake_bq27220", BatteryDiagnosticsLabels.deviceLine(full))

        val charging = full.copy(capacityPercent = 60, chargeState = BatteryChargeState.CHARGING, voltageVolts = 4.05, currentMa = 800)
        assertEquals("Charge: 60% — Charging", BatteryDiagnosticsLabels.chargeLine(charging))
        assertTrue(BatteryDiagnosticsLabels.electricalLine(charging).contains("+800 mA"))

        val partial = BatteryStatus(capacityPercent = 75, chargeState = BatteryChargeState.DISCHARGING, deviceName = "test_battery")
        assertEquals("Charge: 75% — Discharging", BatteryDiagnosticsLabels.chargeLine(partial))
        assertEquals("Power: —", BatteryDiagnosticsLabels.electricalLine(partial))
        assertEquals("Temp / Health: —", BatteryDiagnosticsLabels.tempAndHealthLine(partial))
        assertEquals("Capacity: —", BatteryDiagnosticsLabels.capacityLine(partial))
        assertEquals("Cycles / Tech: —", BatteryDiagnosticsLabels.cyclesAndTechLine(partial))
        assertEquals("Device: test_battery", BatteryDiagnosticsLabels.deviceLine(partial))

        assertEquals("Charge: No battery detected", BatteryDiagnosticsLabels.chargeLine(null))
        assertEquals("Device: —", BatteryDiagnosticsLabels.deviceLine(null))
    }

    @Test
    fun fakeCalibrationDriverRespectsSupportFlag() = runTest {
        val cal = FakeBatteryCalibrationDriver(StdOutLogger())
        val status = FakeBatteryRepository.DEFAULT_STATUS
        assertFalse(cal.isSupported(status))
        assertTrue(cal.runCalibration().isFailure)

        cal.setSupported(true)
        assertTrue(cal.isSupported(status))
        assertTrue(cal.runCalibration().isSuccess)
        assertEquals(1, cal.calibrationCount.value)
    }
}
