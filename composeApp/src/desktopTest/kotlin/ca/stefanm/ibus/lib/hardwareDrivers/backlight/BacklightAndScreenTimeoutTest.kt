package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.menu.osd.OsdHub
import ca.stefanm.ibus.gui.menu.osd.OsdMessage
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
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
class BacklightAndScreenTimeoutTest {

    @Test
    fun backlightMathScalesAndClampsAcrossDifferentMaxBrightnessRanges() {
        assertEquals(5, BacklightMath.clampActivePercent(0))
        assertEquals(5, BacklightMath.clampActivePercent(-10))
        assertEquals(100, BacklightMath.clampActivePercent(140))

        // 0..100 (CardputerZero m5stack,pwm-backlight)
        assertEquals(75, BacklightMath.percentToRaw(75, 100))
        assertEquals(75, BacklightMath.rawToPercent(75, 100))

        // 0..255 (standard PWM / laptop)
        assertEquals(128, BacklightMath.percentToRaw(50, 255))
        assertEquals(50, BacklightMath.rawToPercent(128, 255))
        assertEquals(255, BacklightMath.percentToRaw(100, 255))
        assertEquals(0, BacklightMath.percentToRaw(0, 255))

        // 0..4095 (12-bit PWM)
        assertEquals(410, BacklightMath.percentToRaw(10, 4095))
        assertEquals(10, BacklightMath.rawToPercent(410, 4095))
    }

    @Test
    fun sysfsBacklightRepositoryReadsWritesScalesAndFallsBackWithoutBlPower() = runTest {
        val root = Files.createTempDirectory("backlight-sysfs-test").toFile()
        try {
            val dev = File(root, "backlight").apply { mkdirs() }
            val brightness = File(dev, "brightness").apply { writeText("128\n") }
            val actual = File(dev, "actual_brightness").apply { writeText("128\n") }
            File(dev, "max_brightness").writeText("255\n")
            val blPower = File(dev, "bl_power").apply { writeText("0\n") }

            var savedBrightness = 75
            var savedTimeout = 60
            val repo = SysfsBacklightRepository(
                backlightRoot = root,
                logger = StdOutLogger(),
                loadPersistedBrightness = { savedBrightness },
                savePersistedBrightness = { savedBrightness = it },
                loadPersistedTimeout = { savedTimeout },
                savePersistedTimeout = { savedTimeout = it },
            )

            assertTrue(repo.canControl())
            assertEquals(50, repo.state.value?.percent)
            assertEquals("backlight", repo.state.value?.deviceName)

            // Setting 80% scales to 204/255 and persists.
            assertTrue(repo.setPercent(80).isSuccess)
            assertEquals("204\n", brightness.readText())
            assertEquals("204\n", actual.readText())
            assertEquals("0\n", blPower.readText())
            assertEquals(80, savedBrightness)

            // Clamping below 5% keeps user from locking themselves at 0%.
            assertTrue(repo.setPercent(0).isSuccess)
            assertEquals(5, repo.state.value?.percent)
            assertEquals(5, savedBrightness)

            // Dim reduces hardware raw output to 15% (or userPercent if lower) while keeping userPercent intact.
            assertTrue(repo.setPercent(80).isSuccess)
            assertTrue(repo.setDimmed(true).isSuccess)
            assertTrue(repo.state.value!!.dimmed)
            assertEquals(80, repo.state.value!!.percent)
            assertEquals(BacklightMath.percentToRaw(BacklightMath.DIM_PERCENT, 255), brightness.readText().trim().toInt())

            // Blank writes bl_power=4.
            assertTrue(repo.setScreenOn(false).isSuccess)
            assertFalse(repo.state.value!!.screenOn)
            assertEquals("4\n", blPower.readText())

            // Wake restores bl_power=0 and user brightness 80% (204).
            assertTrue(repo.setScreenOn(true).isSuccess)
            assertTrue(repo.state.value!!.screenOn)
            assertEquals("0\n", blPower.readText())
            assertEquals("204\n", brightness.readText())

            // Fallback when bl_power does not exist: writes brightness=0 to blank.
            assertTrue(blPower.delete())
            assertTrue(repo.setScreenOn(false).isSuccess)
            assertEquals("0\n", brightness.readText())
            assertTrue(repo.setScreenOn(true).isSuccess)
            assertEquals("204\n", brightness.readText())

            // Timeout persistence.
            repo.setTimeoutSeconds(120)
            assertEquals(120, savedTimeout)
            assertEquals(120, repo.state.value?.timeoutSeconds)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun sysfsBacklightRepositoryHandlesMissingRootGracefully() = runTest {
        val emptyRoot = Files.createTempDirectory("backlight-empty").toFile()
        try {
            val repo = SysfsBacklightRepository(
                backlightRoot = emptyRoot,
                logger = StdOutLogger(),
                loadPersistedBrightness = { 75 },
                savePersistedBrightness = {},
                loadPersistedTimeout = { 60 },
                savePersistedTimeout = {},
            )
            assertFalse(repo.canControl())
            assertNull(repo.state.value)
            assertTrue(repo.setPercent(50).isFailure)
        } finally {
            emptyRoot.deleteRecursively()
        }
    }

    @Test
    fun screenTimeoutStateMachineDimsBlanksWakesConsumingEventAndHonorsVideoInhibit() = runTest(StandardTestDispatcher()) {
        val fake = FakeBacklightRepository(StdOutLogger())
        fake.setTimeoutSeconds(30) // 30s timeout, 10s dim lead -> dim at 20s, blank at 30s
        val events = MutableSharedFlow<InputEvent>(extraBufferCapacity = 4)
        val osdHub = OsdHub(scope = backgroundScope, defaultDurationMs = 2_000L)
        val controller = ScreenTimeoutController(
            backlightRepository = fake,
            osdHub = osdHub,
            inputEvents = events,
            knobMain = null,
            knobMainAux = null,
            knobModal = null,
            logger = StdOutLogger(),
            scope = backgroundScope,
            dimLeadTimeMs = 10_000L,
            initialKeepScreenOnDuringMedia = true,
            saveKeepScreenOnDuringMedia = {},
        )

        val monitorJob = backgroundScope.launch { controller.runIdleMonitor() }
        runCurrent()

        // After 19s: still active and bright.
        advanceTimeBy(19_000L)
        runCurrent()
        assertTrue(fake.state.value!!.screenOn)
        assertFalse(fake.state.value!!.dimmed)

        // At 20s: dimmed!
        advanceTimeBy(1_500L)
        runCurrent()
        assertTrue(fake.state.value!!.screenOn)
        assertTrue(fake.state.value!!.dimmed)
        assertEquals(BacklightMath.DIM_PERCENT, fake.state.value!!.rawBrightness)

        // At 30s: blanked!
        advanceTimeBy(10_000L)
        runCurrent()
        assertFalse(fake.state.value!!.screenOn)
        assertEquals(0, fake.state.value!!.rawBrightness)

        // Waking input event restores screen & brightness and increments wakeConsumedCount.
        events.emit(InputEvent.NavKnobPressed)
        runCurrent()
        assertTrue(fake.state.value!!.screenOn)
        assertFalse(fake.state.value!!.dimmed)
        assertEquals(75, fake.state.value!!.rawBrightness)
        assertEquals(1, controller.wakeConsumedCount.value)

        // Video playback inhibitor suppresses dimming and blanking indefinitely.
        val videoToken = controller.acquireInhibit(ScreenBlankInhibitor.VideoPlayback)
        assertTrue(controller.isInhibited)
        advanceTimeBy(60_000L)
        runCurrent()
        assertTrue(fake.state.value!!.screenOn)
        assertFalse(fake.state.value!!.dimmed)

        // Releasing inhibitor resumes normal idle timeout.
        videoToken.close()
        assertFalse(controller.isInhibited)
        advanceTimeBy(31_000L)
        runCurrent()
        assertFalse(fake.state.value!!.screenOn)

        // Brightness hotkey wakes, steps +10% (75 -> 85), posts to OsdHub, then auto-dismisses.
        assertTrue(controller.handleBrightnessKey(BrightnessKeyAction.UP))
        assertTrue(fake.state.value!!.screenOn)
        assertEquals(85, fake.state.value!!.percent)
        val brightnessOsd = osdHub.currentOsd.value as? OsdMessage.Brightness
        assertNotNull(brightnessOsd)
        assertEquals(85, brightnessOsd?.percent)
        assertTrue(osdHub.isOsdVisible.value)

        advanceTimeBy(2_100L)
        runCurrent()
        assertNull(osdHub.currentOsd.value)
        assertFalse(osdHub.isOsdVisible.value)

        // Posting a Brightness OSD replaces an active Volume OSD cleanly via shared OsdHub.
        osdHub.postOsd(
            OsdMessage.Volume(
                outputLabel = "Speaker",
                outputName = "Cardputer Speaker",
                volumePercent = 65,
                muted = false,
            )
        )
        assertTrue(osdHub.currentOsd.value is OsdMessage.Volume)
        assertTrue(controller.handleBrightnessKey(BrightnessKeyAction.DOWN))
        assertTrue(osdHub.currentOsd.value is OsdMessage.Brightness)
        assertEquals(75, (osdHub.currentOsd.value as OsdMessage.Brightness).percent)

        monitorJob.cancel()
    }
}
