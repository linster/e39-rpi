package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.ExperimentalTime
import kotlin.uuid.ExperimentalUuidApi

/**
 * [AgendaCalendarEventData]: splitting multi-day events into one piece per day, and which
 * days of the agenda an event is on. In the system time zone, as the HMI runs.
 *
 * - #14: the next day's piece is built with `day + 1`, which throws on the last day of a month.
 * - `isAllOnOneDay()` compares only the day of the year.
 * - The piece count (`multiDayTotalParts`) is never filled in.
 * - An event ending at exactly midnight gets an empty last piece, which `SubdivisionCalculator`
 *   throws on.
 * - #15: `isVisibleOnCalendar` compares days of the year, so it's wrong across New Year and
 *   for the same days in another year.
 */
@OptIn(ExperimentalTime::class, ExperimentalUuidApi::class)
class EventSplitterTest {

    private val zone = TimeZone.currentSystemDefault()

    private fun event(
        start: LocalDateTime,
        end: LocalDateTime,
    ) = AgendaCalendarEventData(
        headerText = "Test event",
        start = start.toInstant(zone),
        end = end.toInstant(zone),
        color = Color.Red,
    )

    private fun dt(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0, second: Int = 0) =
        LocalDateTime(year, month, day, hour, minute, second)

    /** Each piece as "start .. end", local time. */
    private fun List<AgendaCalendarEventData>.spans() = map {
        "${it.start.toLocalDateTime(zone)} .. ${it.end.toLocalDateTime(zone)}"
    }

    private val logger = object : Logger {
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) {}
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    // --- #14: splitting at the end of a month ---

    /** An event from 22:00 on [lastDay] to 02:00 the next day, split in two. */
    private fun assertSplitsOvernight(lastDay: LocalDate, nextDay: LocalDate) {
        val e = event(LocalDateTime(lastDay, LocalTime(22, 0)), LocalDateTime(nextDay, LocalTime(2, 0)))
        assertEquals(
            listOf(
                "${lastDay}T22:00 .. ${lastDay}T23:59:59",
                "${nextDay}T00:00 .. ${nextDay}T02:00",
            ),
            e.splitToMultipleEvents().spans()
        )
    }

    @Test
    fun `splits an event in the middle of a month`() =
        assertSplitsOvernight(LocalDate(2026, 11, 16), LocalDate(2026, 11, 17))

    @Test
    fun `splits an event across the end of a 30-day month`() =
        assertSplitsOvernight(LocalDate(2026, 11, 30), LocalDate(2026, 12, 1))

    @Test
    fun `splits an event across the end of a 31-day month`() =
        assertSplitsOvernight(LocalDate(2027, 1, 31), LocalDate(2027, 2, 1))

    @Test
    fun `splits an event across the end of February`() =
        assertSplitsOvernight(LocalDate(2027, 2, 28), LocalDate(2027, 3, 1))

    @Test
    fun `splits an event into Feb 29 in a leap year`() =
        assertSplitsOvernight(LocalDate(2028, 2, 28), LocalDate(2028, 2, 29))

    @Test
    fun `splits an event across the end of February in a leap year`() =
        assertSplitsOvernight(LocalDate(2028, 2, 29), LocalDate(2028, 3, 1))

    @Test
    fun `splits an event across New Year`() =
        assertSplitsOvernight(LocalDate(2026, 12, 31), LocalDate(2027, 1, 1))

    @Test
    fun `splits a week-long event across a month end into a piece per day`() {
        val e = event(dt(2026, 11, 28, 9), dt(2026, 12, 4, 17))
        val pieces = e.splitToMultipleEvents()
        assertEquals(
            listOf(
                "2026-11-28T09:00 .. 2026-11-28T23:59:59",
                "2026-11-29T00:00 .. 2026-11-29T23:59:59",
                "2026-11-30T00:00 .. 2026-11-30T23:59:59",
                "2026-12-01T00:00 .. 2026-12-01T23:59:59",
                "2026-12-02T00:00 .. 2026-12-02T23:59:59",
                "2026-12-03T00:00 .. 2026-12-03T23:59:59",
                "2026-12-04T00:00 .. 2026-12-04T17:00",
            ),
            pieces.spans()
        )
    }

    // --- isAllOnOneDay compares only the day of the year ---

    @Test
    fun `an event on the same date a year later isn't all on one day`() {
        val e = event(dt(2026, 11, 16, 10), dt(2027, 11, 16, 11))
        assertFalse(e.isAllOnOneDay())
    }

    @Test
    fun `an event a year long is split into a piece per day`() {
        // 2026-11-16 to 2027-11-16: 365 days later, so 366 days with a piece.
        val pieces = event(dt(2026, 11, 16, 10), dt(2027, 11, 16, 11)).splitToMultipleEvents()
        assertEquals(366, pieces.size)
        assertEquals("2026-11-16T10:00 .. 2026-11-16T23:59:59", listOf(pieces.first()).spans().single())
        assertEquals("2027-11-16T00:00 .. 2027-11-16T11:00", listOf(pieces.last()).spans().single())
    }

    @Test
    fun `an event inside one day is all on one day`() {
        assertTrue(event(dt(2026, 11, 16, 10), dt(2026, 11, 16, 11)).isAllOnOneDay())
    }

    // --- the piece numbers ---

    @Test
    fun `each piece knows its number and how many pieces there are`() {
        // Not across a month end, so this doesn't hit #14.
        val pieces = event(dt(2026, 11, 16, 20), dt(2026, 11, 18, 10)).splitToMultipleEvents()
        assertEquals(listOf(1, 2, 3), pieces.map { it.multiDayThisPart })
        assertEquals(listOf(3, 3, 3), pieces.map { it.multiDayTotalParts })
    }

    @Test
    fun `an event of two pieces says so on both`() {
        val pieces = event(dt(2026, 11, 16, 20), dt(2026, 11, 17, 2)).splitToMultipleEvents()
        assertEquals(listOf(1, 2), pieces.map { it.multiDayThisPart })
        assertEquals(listOf(2, 2), pieces.map { it.multiDayTotalParts })
    }

    @Test
    fun `an event on one day is one piece of one`() {
        val pieces = event(dt(2026, 11, 16, 10), dt(2026, 11, 16, 11)).splitToMultipleEvents()
        assertEquals(1, pieces.size)
        assertEquals(1, pieces.single().multiDayThisPart)
        assertEquals(1, pieces.single().multiDayTotalParts)
    }

    // --- an event that ends at midnight ---

    @Test
    fun `an event ending at midnight has no empty piece on the next day`() {
        // Not across a month end, so this doesn't hit #14.
        val pieces = event(dt(2026, 11, 16, 10), dt(2026, 11, 17, 0)).splitToMultipleEvents()
        assertEquals(1, pieces.size)
        assertEquals(LocalDate(2026, 11, 16), pieces.single().getStartLocalDate())
        assertEquals(1, pieces.single().multiDayTotalParts)
    }

    @Test
    fun `an event of several days ending at midnight has a piece per day it's on`() {
        val pieces = event(dt(2026, 11, 16, 10), dt(2026, 11, 18, 0)).splitToMultipleEvents()
        assertEquals(
            listOf(LocalDate(2026, 11, 16), LocalDate(2026, 11, 17)),
            pieces.map { it.getStartLocalDate() }
        )
    }

    @Test
    fun `the agenda's subdivisions can be worked out with an event ending at midnight`() {
        val calculator = SubdivisionCalculator(logger, maxSubdivisionsPerDay = 4)
        calculator.contributeEventToCalculation(event(dt(2026, 11, 16, 10), dt(2026, 11, 17, 0)))
        calculator.contributeEventToCalculation(event(dt(2026, 11, 17, 9), dt(2026, 11, 17, 10)))
        // Threw NoSuchElementException on the empty piece's slots.
        val placed = calculator.calculateAllSubdivisions()
        assertEquals(2, placed.size)
    }

    // --- the times on an event's box ---

    @Test
    fun `minutes under ten have a leading zero`() {
        assertEquals("10:05 - 11:30", event(dt(2026, 11, 16, 10, 5), dt(2026, 11, 16, 11, 30)).getBodyText())
    }

    @Test
    fun `whole hours are shown as just the hour`() {
        assertEquals("9 - 17", event(dt(2026, 11, 16, 9), dt(2026, 11, 16, 17)).getBodyText())
    }

    // --- #15: which days of the agenda an event is on ---

    @Test
    fun `an event on New Year's Day is visible in a view starting before New Year`() {
        val e = event(dt(2027, 1, 1, 10), dt(2027, 1, 1, 11))
        assertTrue(e.isVisibleOnCalendar(LocalDate(2026, 12, 30), numberOfDaysVisible = 3))
    }

    @Test
    fun `an event on Dec 31 is visible in a view starting Dec 30`() {
        val e = event(dt(2026, 12, 31, 10), dt(2026, 12, 31, 11))
        assertTrue(e.isVisibleOnCalendar(LocalDate(2026, 12, 30), numberOfDaysVisible = 3))
    }

    @Test
    fun `an event on the same days a year later isn't visible`() {
        val e = event(dt(2027, 11, 17, 10), dt(2027, 11, 17, 11))
        assertFalse(e.isVisibleOnCalendar(LocalDate(2026, 11, 16), numberOfDaysVisible = 3))
    }

    @Test
    fun `an event the day after the view isn't visible`() {
        val e = event(dt(2026, 11, 19, 10), dt(2026, 11, 19, 11))
        assertFalse(e.isVisibleOnCalendar(LocalDate(2026, 11, 16), numberOfDaysVisible = 3))
    }

    @Test
    fun `a multi-day event over New Year is visible in a view starting on New Year's Day`() {
        // Crosses Dec 31, so it also needs #14 fixed.
        val e = event(dt(2026, 12, 31, 20), dt(2027, 1, 1, 2))
        assertTrue(e.isVisibleOnCalendar(LocalDate(2027, 1, 1), numberOfDaysVisible = 3))
    }

    @Test
    fun `a multi-day event on the same days a year later isn't visible`() {
        val e = event(dt(2027, 11, 16, 20), dt(2027, 11, 17, 2))
        assertFalse(e.isVisibleOnCalendar(LocalDate(2026, 11, 16), numberOfDaysVisible = 3))
    }
}
