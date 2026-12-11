package ca.stefanm.ibus.gui.menu.osd

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OsdHubTest {

    @Test
    fun postingNewerOsdCancelsOldTimerAndReplacesActiveBanner() = runTest(StandardTestDispatcher()) {
        val osdHub = OsdHub(scope = backgroundScope, defaultDurationMs = 2_000L)

        val volumeMessage = OsdMessage.Volume(
            outputLabel = "Speaker",
            outputName = "Cardputer Speaker",
            volumePercent = 65,
            muted = false,
            durationMs = 2_000L,
        )
        osdHub.postOsd(volumeMessage)
        assertTrue(osdHub.isOsdVisible.value)
        assertEquals(volumeMessage, osdHub.currentOsd.value)
        assertEquals("Speaker: Cardputer Speaker", volumeMessage.title)
        assertEquals("65%", volumeMessage.valueText)
        assertFalse(volumeMessage.isWarning)

        // Halfway through, a brightness OSD replaces the volume OSD and resets the timer.
        advanceTimeBy(1_200L)
        runCurrent()
        val brightnessMessage = OsdMessage.Brightness(percent = 80, screenOn = true, durationMs = 2_000L)
        osdHub.postOsd(brightnessMessage)
        assertTrue(osdHub.isOsdVisible.value)
        assertEquals(brightnessMessage, osdHub.currentOsd.value)

        // Past the original volume timer (2000ms total): brightness OSD must still be visible.
        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue(osdHub.isOsdVisible.value)
        assertEquals(brightnessMessage, osdHub.currentOsd.value)

        // Past the brightness timer: hidden while preserving currentOsd for fade-out.
        advanceTimeBy(1_100L)
        runCurrent()
        assertFalse(osdHub.isOsdVisible.value)
        assertEquals(brightnessMessage, osdHub.currentOsd.value)

        // Explicit clear nulls currentOsd too.
        osdHub.clearOsd()
        assertFalse(osdHub.isOsdVisible.value)
        assertNull(osdHub.currentOsd.value)
    }

    @Test
    fun mutedVolumeMessageFormatsWarningStateAndClampsFraction() {
        val mutedMessage = OsdMessage.Volume(
            outputLabel = "Headphones",
            outputName = "Analog",
            volumePercent = 140,
            muted = true,
        )
        assertEquals("Headphones: Analog", mutedMessage.title)
        assertEquals("Muted", mutedMessage.valueText)
        assertEquals(1f, mutedMessage.progressFraction, 0.001f)
        assertTrue(mutedMessage.isWarning)
    }
}
