package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.generalSettings.SurfaceRtBlankingPolicyScreen
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryChargeState
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryStatus
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SurfaceRtBlankingPolicyTest {

    @Test
    fun `KeepAwakeWindow contains handles normal overnight disabled and empty windows`() {
        val breakfast = KeepAwakeWindow("breakfast", "Breakfast", 7 * 60, 9 * 60, enabled = true)
        assertFalse(breakfast.contains(LocalTime(6, 59)))
        assertTrue(breakfast.contains(LocalTime(7, 0)))
        assertTrue(breakfast.contains(LocalTime(8, 30)))
        assertFalse(breakfast.contains(LocalTime(9, 0))) // end exclusive
        assertEquals("07:00–09:00", breakfast.formatRange())

        val disabled = breakfast.copy(enabled = false)
        assertFalse(disabled.contains(LocalTime(8, 0)))

        val overnight = KeepAwakeWindow("late", "Late", 22 * 60, 2 * 60, enabled = true)
        assertFalse(overnight.contains(LocalTime(21, 59)))
        assertTrue(overnight.contains(LocalTime(22, 0)))
        assertTrue(overnight.contains(LocalTime(23, 59)))
        assertTrue(overnight.contains(LocalTime(0, 0)))
        assertTrue(overnight.contains(LocalTime(1, 59)))
        assertFalse(overnight.contains(LocalTime(2, 0)))

        val zeroLength = KeepAwakeWindow("empty", "Empty", 8 * 60, 8 * 60, enabled = true)
        assertFalse(zeroLength.contains(LocalTime(8, 0)))
    }

    @Test
    fun `policy stays awake on AC during Breakfast Lunch Dinner and blanks outside windows`() {
        val policy = SurfaceRtBlankingPolicy()

        // During Breakfast (08:00), Lunch (12:15), Dinner (19:00) on AC -> stays ACTIVE even after hours of idle
        for ((time, expectedLabel) in listOf(
            LocalTime(8, 0) to "Breakfast",
            LocalTime(12, 15) to "Lunch",
            LocalTime(19, 0) to "Dinner",
        )) {
            val eval = policy.evaluate(onAcPower = true, localTime = time, idleSeconds = 36_000)
            assertEquals(BlankingAction.ACTIVE, eval.action)
            assertEquals(policy.activeBrightnessPct, eval.targetBrightnessPct)
            assertEquals(expectedLabel, eval.activeKeepAwakeWindow?.label)
        }

        // Overnight on AC (03:00) -> dims at 5 min (300s), blanks at 10 min (600s) to prevent burn-in
        val overnightActive = policy.evaluate(onAcPower = true, localTime = LocalTime(3, 0), idleSeconds = 60)
        assertEquals(BlankingAction.ACTIVE, overnightActive.action)
        assertNull(overnightActive.activeKeepAwakeWindow)

        val overnightDim = policy.evaluate(onAcPower = true, localTime = LocalTime(3, 0), idleSeconds = 300)
        assertEquals(BlankingAction.DIM, overnightDim.action)
        assertEquals(policy.dimBrightnessPct, overnightDim.targetBrightnessPct)

        val overnightBlank = policy.evaluate(onAcPower = true, localTime = LocalTime(3, 0), idleSeconds = 600)
        assertEquals(BlankingAction.BLANK, overnightBlank.action)
        assertEquals(0, overnightBlank.targetBrightnessPct)

        // When acAlwaysOn is true -> stays ACTIVE even overnight on AC
        val alwaysOn = policy.copy(acAlwaysOn = true)
        val evalAlwaysOn = alwaysOn.evaluate(onAcPower = true, localTime = LocalTime(3, 0), idleSeconds = 36_000)
        assertEquals(BlankingAction.ACTIVE, evalAlwaysOn.action)
    }

    @Test
    fun `battery policy always applies battery timeouts even during AC meal windows`() {
        val policy = SurfaceRtBlankingPolicy(
            batteryDimAfterSec = 120,
            batteryBlankAfterSec = 300,
            acAlwaysOn = true,
        )

        // Even at Lunch (12:00) with acAlwaysOn = true, running on battery uses battery timeouts
        assertEquals(BlankingAction.ACTIVE, policy.evaluate(onAcPower = false, localTime = LocalTime(12, 0), idleSeconds = 60).action)
        assertEquals(BlankingAction.DIM, policy.evaluate(onAcPower = false, localTime = LocalTime(12, 0), idleSeconds = 120).action)
        assertEquals(BlankingAction.BLANK, policy.evaluate(onAcPower = false, localTime = LocalTime(12, 0), idleSeconds = 300).action)

        // Timeout 0 ("Never") disables dim / blank cleanly
        val noBlank = policy.copy(batteryDimAfterSec = 0, batteryBlankAfterSec = 0)
        assertEquals(BlankingAction.ACTIVE, noBlank.evaluate(onAcPower = false, localTime = LocalTime(12, 0), idleSeconds = 99_999).action)
    }

    @Test
    fun `repository persists updates adjusts dim vs blank manages windows and exports bridge JSON`() {
        val dir = Files.createTempDirectory("surface-rt-blanking-test").toFile()
        try {
            val exportFile = File(dir, "blanking-policy.json")
            var persisted: SurfaceRtBlankingPolicy? = null
            val repo = SurfaceRtBlankingPolicyRepository(
                initial = SurfaceRtBlankingPolicy(),
                persist = { persisted = it },
                exportTargets = { listOf(exportFile) },
                logger = SilentLogger,
            )

            // Initial export is written immediately on construction
            assertTrue(exportFile.isFile)
            val initialJson = Json.parseToJsonElement(exportFile.readText()).jsonObject
            assertEquals(1, initialJson["version"]!!.jsonPrimitive.int)
            assertEquals(3, initialJson["ac_keep_awake_windows"]!!.jsonArray.size)
            assertEquals("07:00", initialJson["ac_keep_awake_windows"]!!.jsonArray[0].jsonObject["start_hhmm"]!!.jsonPrimitive.content)

            // Lowering battery blank below dim (120s) automatically lowers battery dim below blank
            repo.setBatteryBlankAfterSec(60)
            assertEquals(60, repo.policy.value.batteryBlankAfterSec)
            assertTrue(repo.policy.value.batteryDimAfterSec < 60)

            // Raising AC dim above AC blank (600s) bumps AC blank to next larger preset
            repo.setAcDimAfterSec(600)
            assertEquals(600, repo.policy.value.acDimAfterSec)
            assertEquals(900, repo.policy.value.acBlankAfterSec)

            // Add, update, toggle, and remove windows
            val added = repo.addWindow("Late Snack", 21 * 60, 22 * 60)
            assertEquals(4, repo.policy.value.acKeepAwakeWindows.size)

            repo.updateWindow(added.id, label = "Dessert", startMinutes = 20 * 60 + 30, endMinutes = 21 * 60 + 30)
            val updated = repo.policy.value.acKeepAwakeWindows.first { it.id == added.id }
            assertEquals("Dessert", updated.label)
            assertEquals("20:30–21:30", updated.formatRange())

            repo.toggleWindowEnabled(added.id)
            assertFalse(repo.policy.value.acKeepAwakeWindows.first { it.id == added.id }.enabled)

            // Verify exported bridge JSON reflects changes
            val updatedJson = Json.parseToJsonElement(exportFile.readText()).jsonObject
            assertEquals(60, updatedJson["battery_blank_after_sec"]!!.jsonPrimitive.int)
            assertEquals(600, updatedJson["ac_dim_after_sec"]!!.jsonPrimitive.int)
            assertEquals(900, updatedJson["ac_blank_after_sec"]!!.jsonPrimitive.int)
            assertFalse(updatedJson["ac_always_on"]!!.jsonPrimitive.boolean)
            val dessertObj = updatedJson["ac_keep_awake_windows"]!!.jsonArray.last().jsonObject
            assertEquals("Dessert", dessertObj["label"]!!.jsonPrimitive.content)
            assertEquals("20:30", dessertObj["start_hhmm"]!!.jsonPrimitive.content)
            assertEquals("21:30", dessertObj["end_hhmm"]!!.jsonPrimitive.content)
            assertFalse(dessertObj["enabled"]!!.jsonPrimitive.boolean)

            // Removing all windows encodes explicit "[]" so decodeWindowsJson preserves empty list
            for (w in repo.policy.value.acKeepAwakeWindows) {
                repo.removeWindow(w.id)
            }
            assertTrue(repo.policy.value.acKeepAwakeWindows.isEmpty())
            val encodedEmpty = SurfaceRtBlankingPolicy.encodeWindowsJson(emptyList())
            assertTrue(SurfaceRtBlankingPolicy.decodeWindowsJson(encodedEmpty).isEmpty())
            assertEquals(3, SurfaceRtBlankingPolicy.decodeWindowsJson("").size)

            // Reset restores Breakfast / Lunch / Dinner and default timeouts
            repo.resetDefaults()
            assertNotNull(persisted)
            assertEquals(SurfaceRtBlankingPolicy.DEFAULT_AC_KEEP_AWAKE_WINDOWS, repo.policy.value.acKeepAwakeWindows)
            assertEquals(SurfaceRtBlankingPolicy.DEFAULT_BATTERY_BLANK_AFTER_SEC, repo.policy.value.batteryBlankAfterSec)
            assertEquals(SurfaceRtBlankingPolicy.DEFAULT_AC_BLANK_AFTER_SEC, repo.policy.value.acBlankAfterSec)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `SurfaceRtBlankingPolicyScreen status formatting and AutoDiscover annotations`() {
        val policy = SurfaceRtBlankingPolicy()
        val acStatus = BatteryStatus(capacityPercent = 100, chargeState = BatteryChargeState.FULL)
        val battStatus = BatteryStatus(capacityPercent = 72, chargeState = BatteryChargeState.DISCHARGING)

        val lunchAcLine = SurfaceRtBlankingPolicyScreen.formatStatusLine(policy, acStatus, LocalTime(12, 0))
        assertTrue(lunchAcLine.contains("On AC"))
        assertTrue(lunchAcLine.contains("Lunch"))

        val battLine = SurfaceRtBlankingPolicyScreen.formatStatusLine(policy, battStatus, LocalTime(12, 0))
        assertTrue(battLine.contains("On Battery"))

        val clazz = SurfaceRtBlankingPolicyScreen::class.java
        assertNotNull(clazz.getAnnotation(ScreenDoc::class.java))
        assertNotNull(clazz.getAnnotation(ScreenDoc.AllowsGoBack::class.java))
        assertNotNull(clazz.getAnnotation(ScreenDoc.AllowsGoRoot::class.java))
        assertNotNull(clazz.getAnnotation(SettingsScreenDocPartition::class.java))
        assertTrue(
            "SurfaceRtBlankingPolicyScreen missing from AutoDiscoveredNodesRegistry",
            clazz in AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses(),
        )
    }
}
