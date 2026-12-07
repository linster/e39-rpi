package ca.stefanm.ibus.gui.pim.calendar.views

import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaCalendarEventData
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

@OptIn(kotlin.time.ExperimentalTime::class, kotlin.uuid.ExperimentalUuidApi::class)
internal class TwoWeekScreenTest {

    private val zone = TimeZone.currentSystemDefault()

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Instant =
        LocalDateTime(day, LocalTime(hour, minute)).toInstant(zone)

    @Test
    fun sundayOfWeekAlignsEveryDayOfWeek() {
        // 2026-12-06 is Sunday, 2026-12-12 is Saturday.
        val sunday = LocalDate(2026, 12, 6)
        assertEquals(sunday, TwoWeekScreen.sundayOfWeek(LocalDate(2026, 12, 6)))
        assertEquals(sunday, TwoWeekScreen.sundayOfWeek(LocalDate(2026, 12, 7)))
        assertEquals(sunday, TwoWeekScreen.sundayOfWeek(LocalDate(2026, 12, 9)))
        assertEquals(sunday, TwoWeekScreen.sundayOfWeek(LocalDate(2026, 12, 12)))
        assertEquals(LocalDate(2026, 12, 13), TwoWeekScreen.sundayOfWeek(LocalDate(2026, 12, 13)))
        // Across year boundary: 2027-01-01 is Friday -> Sunday is 2026-12-27.
        assertEquals(LocalDate(2026, 12, 27), TwoWeekScreen.sundayOfWeek(LocalDate(2027, 1, 1)))
    }

    @Test
    fun dayCellLabelShowsMonthOnFirstCellAndFirstOfMonth() {
        assertEquals("6 Dec", TwoWeekScreen.dayCellLabel(LocalDate(2026, 12, 6), isFirstCell = true))
        assertEquals("7", TwoWeekScreen.dayCellLabel(LocalDate(2026, 12, 7), isFirstCell = false))
        assertEquals("1 Jan", TwoWeekScreen.dayCellLabel(LocalDate(2027, 1, 1), isFirstCell = false))
    }

    @Test
    fun cellEventsOrderAllDayFirstThenTimedChronologicallyWithOverflow() {
        val day = LocalDate(2026, 12, 7)
        val prevDay = LocalDate(2026, 12, 6)
        val events = listOf(
            AgendaCalendarEventData("Late", at(day, 18, 30), at(day, 19, 30), Color.Blue),
            AgendaCalendarEventData("Holiday", at(day, 0, 0), at(day, 23, 59), Color.Green, allDayEvent = true),
            AgendaCalendarEventData("Standup", at(day, 9, 5), at(day, 9, 30), Color.Cyan),
            AgendaCalendarEventData("Birthday", at(day, 0, 0), at(day, 23, 59), Color.Magenta, allDayEvent = true),
            AgendaCalendarEventData("Overnight", at(prevDay, 22, 0), at(day, 8, 0), Color.Yellow),
            AgendaCalendarEventData("Lunch", at(day, 12, 0), at(day, 13, 0), Color.Red),
        )

        val cell = TwoWeekScreen.cellEventsForDay(events, day, zone, maxShown = 5)
        assertEquals(1, cell.overflowCount)
        assertEquals(
            listOf(
                Triple("Birthday", "", true),
                Triple("Holiday", "", true),
                Triple("Overnight", "↪", false),
                Triple("Standup", "09:05", false),
                Triple("Lunch", "12:00", false),
            ),
            cell.visible.map { Triple(it.title, it.timeLabel, it.allDay) },
        )
    }
}
