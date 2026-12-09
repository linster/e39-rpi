package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent.NavKnobTurned.Direction
import ca.stefanm.ibus.gui.generalSettings.DisplayColorTestModel.ColorTestPattern
import ca.stefanm.ibus.gui.generalSettings.DisplayColorTestModel.RampChannel
import ca.stefanm.ibus.gui.generalSettings.DisplayColorTestModel.TestMode
import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarClock
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipRegistry
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.lib.logging.StdOutLogger
import ca.stefanm.ibus.lib.system.TimeZoneSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.inject.Provider

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
internal class DisplayColorTestScreenTest {

    @Test
    fun solidPatterns_haveExactPureChannels() {
        assertEquals(Color(0, 0, 0), ColorTestPattern.BLACK.solidColor)
        assertEquals(Color(255, 0, 0), ColorTestPattern.RED.solidColor)
        assertEquals(Color(0, 0, 255), ColorTestPattern.BLUE.solidColor)
        assertEquals(Color(255, 0, 255), ColorTestPattern.MAGENTA.solidColor)
        assertEquals(Color(128, 128, 128), ColorTestPattern.GREY_50.solidColor)
        assertEquals(Color(0, 255, 0), ColorTestPattern.GREEN.solidColor)
        assertEquals(Color(0, 255, 255), ColorTestPattern.CYAN.solidColor)
        assertEquals(Color(255, 255, 0), ColorTestPattern.YELLOW.solidColor)
        assertEquals(Color(255, 255, 255), ColorTestPattern.WHITE.solidColor)
        assertNull(ColorTestPattern.COLOR_BARS.solidColor)
        assertEquals(8, DisplayColorTestModel.colorBarColors.size)
    }

    @Test
    fun solidCycle_wrapsForwardAndBackward() {
        val count = ColorTestPattern.entries.size
        val start = TestMode.SolidCycle(0)
        assertEquals(ColorTestPattern.BLACK, start.pattern)

        val prev = DisplayColorTestModel.step(start, 1, Direction.LEFT) as TestMode.SolidCycle
        assertEquals(count - 1, prev.index)
        assertEquals(ColorTestPattern.COLOR_BARS, prev.pattern)

        val wrapped = DisplayColorTestModel.step(prev, 1, Direction.RIGHT) as TestMode.SolidCycle
        assertEquals(0, wrapped.index)
        assertEquals(ColorTestPattern.BLACK, wrapped.pattern)
    }

    @Test
    fun stepChannel_rampsIn5PercentStepsAndClamps() {
        var mode: TestMode = TestMode.StepChannel(RampChannel.GREEN, 0)
        assertEquals(Color(0, 0, 0), DisplayColorTestModel.colorFor(mode))

        // Turning left at 0% clamps at 0%.
        mode = DisplayColorTestModel.step(mode, 2, Direction.LEFT)
        assertEquals(TestMode.StepChannel(RampChannel.GREEN, 0), mode)

        // Turning right 10 clicks -> 50% (128/255).
        mode = DisplayColorTestModel.step(mode, 10, Direction.RIGHT)
        assertEquals(TestMode.StepChannel(RampChannel.GREEN, 50), mode)
        assertEquals(Color(0, 128, 0), DisplayColorTestModel.colorFor(mode))
        assertEquals("Green 50% (128/255)", DisplayColorTestModel.labelFor(mode))

        // Turning right past 100% clamps at 100% (255/255).
        mode = DisplayColorTestModel.step(mode, 20, Direction.RIGHT)
        assertEquals(TestMode.StepChannel(RampChannel.GREEN, 100), mode)
        assertEquals(Color(0, 255, 0), DisplayColorTestModel.colorFor(mode))
    }

    @Test
    fun stepGrey_drivesAllThreeChannelsEqually() {
        val mode = TestMode.StepChannel(RampChannel.GREY, 50)
        assertEquals(Color(128, 128, 128), DisplayColorTestModel.colorFor(mode))
        assertEquals("Grey 50% (128/255)", DisplayColorTestModel.labelFor(mode))
    }

    @Test
    fun fullScreen_cyclesOnKnobTurnAndExitsOnPress() = runComposeUiTest {
        val events = MutableSharedFlow<InputEvent>(extraBufferCapacity = 16)
        val logger = StdOutLogger()
        val knobService: KnobListenerService = run {
            lateinit var svc: KnobListenerService
            val id = KnobListenerServiceIdentifier(Provider { svc }, Provider { svc }, Provider { svc })
            svc = KnobListenerService(events, id, logger)
            svc
        }
        val chipRegistry = BottomBarStatusChipRegistry(emptySet(), { CarPlatformConfiguration.MachineType.E39 })
        val bottomBar = BottomBarController(BottomBarClock(TimeZoneSettings(logger)), chipRegistry, logger)
        val screen = DisplayColorTestScreen(knobService, bottomBar, logger)

        val seenModes = mutableListOf<TestMode>()
        var exited = false

        setContent {
            screen.colorTestFullScreen(
                mode = TestMode.SolidCycle(0),
                onModeChanged = { seenModes += it },
                onExit = { exited = true },
            )
        }
        waitUntil { events.subscriptionCount.value > 0 }
        onNodeWithText("Black 0%", substring = true).assertIsDisplayed()

        // Turn right -> Solid Red
        check(events.tryEmit(InputEvent.NavKnobTurned(1, Direction.RIGHT)))
        waitForIdle()
        onNodeWithText("Red 100%", substring = true).assertIsDisplayed()
        assertEquals(listOf(TestMode.SolidCycle(1)), seenModes)

        // Press knob -> exits back to menu
        check(events.tryEmit(InputEvent.NavKnobPressed))
        waitForIdle()
        assertTrue(exited)
    }
}
