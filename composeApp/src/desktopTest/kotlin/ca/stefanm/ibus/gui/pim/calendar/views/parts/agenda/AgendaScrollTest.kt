package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.inject.Provider

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
internal class AgendaScrollTest {

    private fun newKnobService(inputFlow: MutableSharedFlow<InputEvent>): KnobListenerService {
        lateinit var knobService: KnobListenerService
        val identifier = KnobListenerServiceIdentifier(
            Provider { knobService },
            Provider { knobService },
            Provider { knobService },
        )
        knobService = KnobListenerService(inputFlow, identifier, SilentLogger)
        return knobService
    }

    @Test
    fun stopsAtFirstHourReachingBottom() {
        val tops = (0..24).associateWith { it * 46 }
        // 16 * 46 = 736 (< 760), 17 * 46 = 782 (>= 760)
        assertEquals(17, maxScrollableStartHour(tops, maxScrollValue = 760))
        // Exact boundary match
        assertEquals(16, maxScrollableStartHour(tops, maxScrollValue = 736))
    }

    @Test
    fun edgeCases() {
        val tops = (0..24).associateWith { it * 46 }
        assertEquals(0, maxScrollableStartHour(tops, maxScrollValue = 0))
        assertEquals(0, maxScrollableStartHour(tops, maxScrollValue = -10))
        assertEquals(23, maxScrollableStartHour(emptyMap(), maxScrollValue = 500))
        assertEquals(23, maxScrollableStartHour(tops, maxScrollValue = 2000))
    }

    @Test
    fun initialAgendaStartHourCoversEarlyMorningMiddayAndLateNight() {
        // Early morning
        assertEquals(0, initialAgendaStartHour(currentHour = 0))
        assertEquals(1, initialAgendaStartHour(currentHour = 1))
        assertEquals(5, initialAgendaStartHour(currentHour = 5, maxStartHour = 17))

        // Midday
        assertEquals(12, initialAgendaStartHour(currentHour = 12, maxStartHour = 17))
        assertEquals(14, initialAgendaStartHour(currentHour = 14, maxStartHour = 17))

        // Late night clamped to measured maxStartHour
        assertEquals(22, initialAgendaStartHour(currentHour = 22))
        assertEquals(23, initialAgendaStartHour(currentHour = 23))
        assertEquals(17, initialAgendaStartHour(currentHour = 22, maxStartHour = 17))
        assertEquals(17, initialAgendaStartHour(currentHour = 23, maxStartHour = 17))

        // Defensive clamping for out-of-range inputs
        assertEquals(0, initialAgendaStartHour(currentHour = -3, maxStartHour = 17))
        assertEquals(23, initialAgendaStartHour(currentHour = 30, maxStartHour = 30))
        assertEquals(0, initialAgendaStartHour(currentHour = 14, maxStartHour = 0))
        assertEquals(0, initialAgendaStartHour(currentHour = 14, maxStartHour = -5))
    }

    @Test
    fun measuredMaxScrollableStartHourIgnoresPreLayoutState() {
        val tops = (0..24).associateWith { it * 46 }

        // Pre-layout: viewportSize == 0 must not emit 0 and clobber initial startHour
        assertNull(measuredMaxScrollableStartHour(emptyMap(), viewportSize = 0, maxScrollValue = 0))
        assertNull(measuredMaxScrollableStartHour(tops, viewportSize = 0, maxScrollValue = 0))
        assertNull(measuredMaxScrollableStartHour(tops, viewportSize = 0, maxScrollValue = Int.MAX_VALUE))

        // Unmeasured maxScrollValue or incomplete slotTops must also return null
        assertNull(measuredMaxScrollableStartHour(tops, viewportSize = 344, maxScrollValue = Int.MAX_VALUE))
        assertNull(measuredMaxScrollableStartHour((0..10).associateWith { it * 46 }, viewportSize = 344, maxScrollValue = 760))

        // Measured layout returns exact maxScrollableStartHour (including 0 when all 24 hours fit)
        assertEquals(17, measuredMaxScrollableStartHour(tops, viewportSize = 344, maxScrollValue = 760))
        assertEquals(0, measuredMaxScrollableStartHour(tops, viewportSize = 1400, maxScrollValue = 0))
    }

    @Test
    fun agendaScreenOpensScrolledToMiddayHourAndStepsUpAndDown() = runComposeUiTest {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        val knobService = newKnobService(inputFlow)

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                Box(Modifier.size(400.dp, 234.dp)) {
                    AgendaScreen(
                        knobListenerService = knobService,
                        logger = SilentLogger,
                        numberOfDays = 1,
                        eventData = emptyList(),
                        startDay = LocalDate(2026, 12, 31),
                        initialStartHour = 14,
                    )
                }
            }
        }

        waitForIdle()
        val midnightTop = onNodeWithText("12:00 AM").getUnclippedBoundsInRoot().top
        val twoPmTopInitial = onNodeWithText("02:00 PM").getUnclippedBoundsInRoot().top
        val dayChipBottom = onNodeWithText("Thu 31 Dec").getUnclippedBoundsInRoot().bottom

        // Pre-layout must not reset startHour to 0: 12:00 AM is scrolled above viewport and 02:00 PM is visible below day chip.
        assertTrue("Expected 12:00 AM ($midnightTop) to be scrolled above day chip ($dayChipBottom)", midnightTop < dayChipBottom)
        assertTrue("Expected 02:00 PM ($twoPmTopInitial) to be visible below day chip ($dayChipBottom)", twoPmTopInitial >= dayChipBottom - 4.dp)
        assertTrue("Expected 02:00 PM ($twoPmTopInitial) to be inside viewport", twoPmTopInitial < 234.dp)

        // Knob index 0 is ⏷ (Down): pressing moves 02:00 PM upward
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        val twoPmTopAfterDown = onNodeWithText("02:00 PM").getUnclippedBoundsInRoot().top
        assertTrue("Expected ⏷ to scroll 02:00 PM upward (was $twoPmTopInitial, now $twoPmTopAfterDown)", twoPmTopAfterDown < twoPmTopInitial)

        // Knob index 1 is ⏶ (Up): turning right once and pressing twice scrolls back past 02:00 PM
        inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        val twoPmTopAfterUp = onNodeWithText("02:00 PM").getUnclippedBoundsInRoot().top
        assertTrue("Expected ⏶ to scroll 02:00 PM downward (was $twoPmTopInitial, now $twoPmTopAfterUp)", twoPmTopAfterUp > twoPmTopInitial)
    }

    @Test
    fun agendaScreenClampsLateNightHourAndHasNoDeadClicksPastBottom() = runComposeUiTest {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        val knobService = newKnobService(inputFlow)

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                Box(Modifier.size(400.dp, 234.dp)) {
                    AgendaScreen(
                        knobListenerService = knobService,
                        logger = SilentLogger,
                        numberOfDays = 1,
                        eventData = emptyList(),
                        startDay = LocalDate(2026, 12, 31),
                        initialStartHour = 23,
                    )
                }
            }
        }

        waitForIdle()
        val dayChipBottom = onNodeWithText("Thu 31 Dec").getUnclippedBoundsInRoot().bottom
        val elevenPmBounds = onNodeWithText("11:00 PM").getUnclippedBoundsInRoot()

        assertTrue("Expected 11:00 PM (${elevenPmBounds.top}) below day chip ($dayChipBottom)", elevenPmBounds.top >= dayChipBottom - 4.dp)
        assertTrue("Expected 11:00 PM (${elevenPmBounds.bottom}) visible within viewport", elevenPmBounds.bottom <= 234.dp + 4.dp)

        // Pressing ⏷ at bottom must not accumulate dead clicks past maxStartHour
        repeat(3) {
            inputFlow.tryEmit(InputEvent.NavKnobPressed)
            waitForIdle()
        }

        // Turning to ⏶ (index 1) and pressing once must immediately scroll up
        inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()

        val elevenPmTopAfterUp = onNodeWithText("11:00 PM").getUnclippedBoundsInRoot().top
        assertTrue(
            "Expected a single ⏶ press to scroll 11:00 PM down immediately (was ${elevenPmBounds.top}, now $elevenPmTopAfterUp)",
            elevenPmTopAfterUp > elevenPmBounds.top,
        )
    }
}
