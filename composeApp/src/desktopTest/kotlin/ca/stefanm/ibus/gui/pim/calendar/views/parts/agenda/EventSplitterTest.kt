package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.Month.*
import kotlinx.datetime.atTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi

/**
 * [AgendaCalendarEventData]: splitting multi-day events into one piece per day, hour slots and
 * box bounds, time labels, and which days/columns of the agenda an event is on. Runs in the
 * system time zone, as the HMI does.
 *
 * Covers:
 * - #14: month ends, leap years, New Year, and multi-decade iterative splitting.
 * - `isAllOnOneDay()` comparing full dates rather than `dayOfYear`.
 * - Piece numbering (`multiDayThisPart` / `multiDayTotalParts`), HH:MM labels, and idempotent re-splitting.
 * - Events ending at midnight (no empty next-day piece).
 * - Hour slots (`getConstituentSlots`) and box bounds (`getStartHour` / `getEndHour`), including
 *   sub-hour, zero-length, end-of-day, and DST fall-back events.
 * - #15: `isVisibleOnCalendar` and `dayColumn` across New Year and year boundaries.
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
        val e = event(lastDay.atTime(22, 0), nextDay.atTime(2, 0))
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
        assertSplitsOvernight(LocalDate(2026, NOVEMBER, 16), LocalDate(2026, NOVEMBER, 17))

    @Test
    fun `splits an event across the end of a 30-day month`() =
        assertSplitsOvernight(LocalDate(2026, NOVEMBER, 30), LocalDate(2026, DECEMBER, 1))

    @Test
    fun `splits an event across the end of a 31-day month`() =
        assertSplitsOvernight(LocalDate(2027, JANUARY, 31), LocalDate(2027, FEBRUARY, 1))

    @Test
    fun `splits an event across the end of February`() =
        assertSplitsOvernight(LocalDate(2027, FEBRUARY, 28), LocalDate(2027, MARCH, 1))

    @Test
    fun `splits an event into Feb 29 in a leap year`() =
        assertSplitsOvernight(LocalDate(2028, FEBRUARY, 28), LocalDate(2028, FEBRUARY, 29))

    @Test
    fun `splits an event across the end of February in a leap year`() =
        assertSplitsOvernight(LocalDate(2028, FEBRUARY, 29), LocalDate(2028, MARCH, 1))

    @Test
    fun `splits an event across New Year`() =
        assertSplitsOvernight(LocalDate(2026, DECEMBER, 31), LocalDate(2027, JANUARY, 1))

    @Test
    fun `splits a week-long event across a month end into a piece per day`() {
        val e = event(LocalDateTime(2026, NOVEMBER, 28, 9, 0), LocalDateTime(2026, DECEMBER, 4, 17, 0))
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
        val e = event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2027, NOVEMBER, 16, 11, 0))
        assertFalse(e.isAllOnOneDay())
    }

    @Test
    fun `an event a year long is split into a piece per day`() {
        // 2026-11-16 to 2027-11-16: 365 days later, so 366 days with a piece.
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2027, NOVEMBER, 16, 11, 0)).splitToMultipleEvents()
        assertEquals(366, pieces.size)
        assertEquals("2026-11-16T10:00 .. 2026-11-16T23:59:59", listOf(pieces.first()).spans().single())
        assertEquals("2027-11-16T00:00 .. 2027-11-16T11:00", listOf(pieces.last()).spans().single())
    }

    @Test
    fun `a multi-decade event splits iteratively without overflowing the stack`() {
        // 2026-01-01 to 2046-01-01: 20 years (5 leap years: 2028, 2032, 2036, 2040, 2044) = 7305 days + 1.
        val pieces = event(LocalDateTime(2026, JANUARY, 1, 9, 0), LocalDateTime(2046, JANUARY, 1, 10, 0))
            .splitToMultipleEvents()
        assertEquals(7306, pieces.size)
        assertEquals(1, pieces.first().multiDayThisPart)
        assertEquals(7306, pieces.last().multiDayThisPart)
        assertEquals(7306, pieces.last().multiDayTotalParts)
    }

    @Test
    fun `an event inside one day is all on one day`() {
        assertTrue(event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2026, NOVEMBER, 16, 11, 0)).isAllOnOneDay())
    }

    // --- the piece numbers ---

    @Test
    fun `each piece knows its number and how many pieces there are`() {
        // Not across a month end, so this doesn't hit #14.
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 20, 0), LocalDateTime(2026, NOVEMBER, 18, 10, 0)).splitToMultipleEvents()
        assertEquals(listOf(1, 2, 3), pieces.map { it.multiDayThisPart })
        assertEquals(listOf(3, 3, 3), pieces.map { it.multiDayTotalParts })
    }

    @Test
    fun `an event of two pieces says so on both`() {
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 20, 0), LocalDateTime(2026, NOVEMBER, 17, 2, 0)).splitToMultipleEvents()
        assertEquals(listOf(1, 2), pieces.map { it.multiDayThisPart })
        assertEquals(listOf(2, 2), pieces.map { it.multiDayTotalParts })
    }

    @Test
    fun `an event on one day is one piece of one`() {
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2026, NOVEMBER, 16, 11, 0)).splitToMultipleEvents()
        assertEquals(1, pieces.size)
        assertEquals(1, pieces.single().multiDayThisPart)
        assertEquals(1, pieces.single().multiDayTotalParts)
    }

    @Test
    fun `splitting a piece again keeps its part number and total`() {
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 20, 0), LocalDateTime(2026, NOVEMBER, 18, 10, 0)).splitToMultipleEvents()
        pieces.forEach { piece ->
            assertEquals(listOf(piece), piece.splitToMultipleEvents())
        }
    }

    @Test
    fun `subdivisions can be looked up by already-split pieces`() {
        // CalendarEventEditScreen (and the future #12 layout fix) splits events before passing them
        // to AgendaCalendarLayout, which then feeds them to SubdivisionCalculator and looks up result[piece].
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 20, 0), LocalDateTime(2026, NOVEMBER, 18, 10, 0)).splitToMultipleEvents()
        val calculator = SubdivisionCalculator(logger, maxSubdivisionsPerDay = 4)
        pieces.forEach { calculator.contributeEventToCalculation(it) }
        val placed = calculator.calculateAllSubdivisions()
        pieces.forEach { piece ->
            assertTrue("Expected SubdivisionCalculator result to contain $piece", piece in placed)
        }
    }

    @Test
    fun `pieces dropped at the start still number remaining pieces from 1`() {
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 23, 59, 59), LocalDateTime(2026, NOVEMBER, 17, 1, 0))
            .splitToMultipleEvents()
        assertEquals(1, pieces.size)
        assertEquals(1, pieces.single().multiDayThisPart)
        assertEquals(1, pieces.single().multiDayTotalParts)
    }

    // --- an event that ends at midnight ---

    @Test
    fun `an event ending at midnight has no empty piece on the next day`() {
        // Not across a month end, so this doesn't hit #14.
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2026, NOVEMBER, 17, 0, 0)).splitToMultipleEvents()
        assertEquals(1, pieces.size)
        assertEquals(LocalDate(2026, NOVEMBER, 16), pieces.single().getStartLocalDate())
        assertEquals(1, pieces.single().multiDayTotalParts)
    }

    @Test
    fun `an event of several days ending at midnight has a piece per day it's on`() {
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2026, NOVEMBER, 18, 0, 0)).splitToMultipleEvents()
        assertEquals(
            listOf(LocalDate(2026, NOVEMBER, 16), LocalDate(2026, NOVEMBER, 17)),
            pieces.map { it.getStartLocalDate() }
        )
    }

    @Test
    fun `the agenda's subdivisions can be worked out with an event ending at midnight`() {
        val calculator = SubdivisionCalculator(logger, maxSubdivisionsPerDay = 4)
        calculator.contributeEventToCalculation(event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2026, NOVEMBER, 17, 0, 0)))
        calculator.contributeEventToCalculation(event(LocalDateTime(2026, NOVEMBER, 17, 9, 0), LocalDateTime(2026, NOVEMBER, 17, 10, 0)))
        // Threw NoSuchElementException on the empty piece's slots.
        val placed = calculator.calculateAllSubdivisions()
        assertEquals(2, placed.size)
    }

    // --- the hours an event covers: every hour it touches ---

    private fun slots(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int) =
        event(
            LocalDateTime(2026, NOVEMBER, 16, startHour, startMinute),
            LocalDateTime(2026, NOVEMBER, 16, endHour, endMinute),
        ).getConstituentSlots()

    @Test
    fun `an event within one hour covers that hour`() {
        assertEquals(setOf(10), slots(10, 0, 10, 30))
    }

    @Test
    fun `a 10-00 to 10-30 event's box runs from hour 10's divider to hour 11's`() {
        // The layout draws a box from below bar[getStartHour()] to above bar[getEndHour()];
        // with both 10, its bottom would be above its top.
        val meeting = event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2026, NOVEMBER, 16, 10, 30))
        assertEquals(10 to 11, meeting.getStartHour() to meeting.getEndHour())
    }

    private fun boxHours(start: LocalDateTime, end: LocalDateTime) =
        event(start, end).let { it.getStartHour() to it.getEndHour() }

    @Test
    fun `a box for whole hours ends at the divider of the hour it ends on`() {
        assertEquals(9 to 12, boxHours(LocalDateTime(2026, NOVEMBER, 16, 9, 0), LocalDateTime(2026, NOVEMBER, 16, 12, 0)))
    }

    @Test
    fun `a box ending partway through an hour runs to the next hour's divider`() {
        assertEquals(10 to 12, boxHours(LocalDateTime(2026, NOVEMBER, 16, 10, 30), LocalDateTime(2026, NOVEMBER, 16, 11, 15)))
    }

    @Test
    fun `the box of a piece running to the end of the day ends at hour 24`() {
        val first = event(LocalDateTime(2026, NOVEMBER, 16, 20, 0), LocalDateTime(2026, NOVEMBER, 17, 2, 0))
            .splitToMultipleEvents().first()
        assertEquals(20 to 24, first.getStartHour() to first.getEndHour())
    }

    @Test
    fun `an event starting and ending partway through hours covers both hours`() {
        assertEquals(setOf(10, 11), slots(10, 30, 11, 15))
    }

    @Test
    fun `a zero-length event covers its hour`() {
        assertEquals(setOf(10), slots(10, 0, 10, 0))
    }

    @Test
    fun `an event ending on the hour during a DST fall-back still covers its hour`() {
        val previous = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Toronto"))
            // 2026-11-01 01:30 EDT (05:30Z) -> 01:00 EST (06:00Z): end > start, same wall-clock hour 1.
            val fallBack = AgendaCalendarEventData(
                headerText = "DST fall-back",
                start = Instant.parse("2026-11-01T05:30:00Z"),
                end = Instant.parse("2026-11-01T06:00:00Z"),
                color = Color.Red,
            )
            assertEquals(setOf(1), fallBack.getConstituentSlots())
            assertEquals(1 to 2, fallBack.getStartHour() to fallBack.getEndHour())
        } finally {
            java.util.TimeZone.setDefault(previous)
        }
    }

    @Test
    fun `an event of whole hours covers just those hours`() {
        assertEquals(setOf(9, 10, 11), slots(9, 0, 12, 0))
    }

    @Test
    fun `the pieces of a split event cover their hours to the end of the day`() {
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 20, 0), LocalDateTime(2026, NOVEMBER, 17, 2, 0)).splitToMultipleEvents()
        assertEquals(listOf(setOf(20, 21, 22, 23), setOf(0, 1)), pieces.map { it.getConstituentSlots() })
    }

    @Test
    fun `the agenda's subdivisions can be worked out with events shorter than an hour`() {
        val calculator = SubdivisionCalculator(logger, maxSubdivisionsPerDay = 4)
        val meeting = event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2026, NOVEMBER, 16, 10, 30))
        val overlapping = event(LocalDateTime(2026, NOVEMBER, 16, 10, 15), LocalDateTime(2026, NOVEMBER, 16, 10, 45))
        val zeroLength = event(LocalDateTime(2026, NOVEMBER, 16, 14, 0), LocalDateTime(2026, NOVEMBER, 16, 14, 0))
        listOf(meeting, overlapping, zeroLength).forEach { calculator.contributeEventToCalculation(it) }
        // Threw NoSuchElementException on their empty slots.
        val placed = calculator.calculateAllSubdivisions()
        assertEquals(3, placed.size)
        // The two meetings overlap in hour 10, so they're side by side, not on top of each other.
        assertTrue(placed[meeting] != placed[overlapping])
    }

    // --- the times on an event's box ---

    @Test
    fun `minutes under ten have a leading zero`() {
        assertEquals("10:05 - 11:30", event(LocalDateTime(2026, NOVEMBER, 16, 10, 5), LocalDateTime(2026, NOVEMBER, 16, 11, 30)).getBodyText())
    }

    @Test
    fun `times are hours and minutes with two digits each`() {
        assertEquals("09:00 - 17:00", event(LocalDateTime(2026, NOVEMBER, 16, 9, 0), LocalDateTime(2026, NOVEMBER, 16, 17, 0)).getBodyText())
    }

    @Test
    fun `each piece of a split event shows its number and its own times`() {
        val pieces = event(LocalDateTime(2026, NOVEMBER, 16, 20, 0), LocalDateTime(2026, NOVEMBER, 18, 10, 0)).splitToMultipleEvents()
        assertEquals(
            listOf(
                "(1 / 3) 20:00 - 23:59",
                "(2 / 3) 00:00 - 23:59",
                "(3 / 3) 00:00 - 10:00",
            ),
            pieces.map { it.getBodyText() }
        )
    }

    // --- #15: which days of the agenda an event is on ---

    @Test
    fun `an event on New Year's Day is visible in a view starting before New Year`() {
        val e = event(LocalDateTime(2027, JANUARY, 1, 10, 0), LocalDateTime(2027, JANUARY, 1, 11, 0))
        assertTrue(e.isVisibleOnCalendar(LocalDate(2026, DECEMBER, 30), numberOfDaysVisible = 3))
    }

    @Test
    fun `an event on Dec 31 is visible in a view starting Dec 30`() {
        val e = event(LocalDateTime(2026, DECEMBER, 31, 10, 0), LocalDateTime(2026, DECEMBER, 31, 11, 0))
        assertTrue(e.isVisibleOnCalendar(LocalDate(2026, DECEMBER, 30), numberOfDaysVisible = 3))
    }

    @Test
    fun `an event on the same days a year later isn't visible`() {
        val e = event(LocalDateTime(2027, NOVEMBER, 17, 10, 0), LocalDateTime(2027, NOVEMBER, 17, 11, 0))
        assertFalse(e.isVisibleOnCalendar(LocalDate(2026, NOVEMBER, 16), numberOfDaysVisible = 3))
    }

    @Test
    fun `an event the day after the view isn't visible`() {
        val e = event(LocalDateTime(2026, NOVEMBER, 19, 10, 0), LocalDateTime(2026, NOVEMBER, 19, 11, 0))
        assertFalse(e.isVisibleOnCalendar(LocalDate(2026, NOVEMBER, 16), numberOfDaysVisible = 3))
    }

    @Test
    fun `a multi-day event over New Year is visible in a view starting on New Year's Day`() {
        // Crosses Dec 31, so it also needs #14 fixed.
        val e = event(LocalDateTime(2026, DECEMBER, 31, 20, 0), LocalDateTime(2027, JANUARY, 1, 2, 0))
        assertTrue(e.isVisibleOnCalendar(LocalDate(2027, JANUARY, 1), numberOfDaysVisible = 3))
    }

    @Test
    fun `a multi-day event on the same days a year later isn't visible`() {
        val e = event(LocalDateTime(2027, NOVEMBER, 16, 20, 0), LocalDateTime(2027, NOVEMBER, 17, 2, 0))
        assertFalse(e.isVisibleOnCalendar(LocalDate(2026, NOVEMBER, 16), numberOfDaysVisible = 3))
    }

    @Test
    fun `an event on Jan 2 is visible in a 4-day view from Dec 30`() {
        val e = event(LocalDateTime(2027, JANUARY, 2, 10, 0), LocalDateTime(2027, JANUARY, 2, 11, 0))
        assertTrue(e.isVisibleOnCalendar(LocalDate(2026, DECEMBER, 30), numberOfDaysVisible = 4))
    }

    @Test
    fun `an event the day before the view isn't visible`() {
        val e = event(LocalDateTime(2026, DECEMBER, 29, 10, 0), LocalDateTime(2026, DECEMBER, 29, 11, 0))
        assertFalse(e.isVisibleOnCalendar(LocalDate(2026, DECEMBER, 30), numberOfDaysVisible = 3))
    }

    @Test
    fun `a multi-day event starting before the view is visible on the days it reaches`() {
        val e = event(LocalDateTime(2026, DECEMBER, 29, 20, 0), LocalDateTime(2026, DECEMBER, 30, 2, 0))
        assertTrue(e.isVisibleOnCalendar(LocalDate(2026, DECEMBER, 30), numberOfDaysVisible = 3))
    }

    // --- #15: the column (0 = the view's first day) an event is drawn in, null if not in the view ---

    @Test
    fun `an event on the view's first day is in column 0`() {
        val e = event(LocalDateTime(2026, DECEMBER, 30, 10, 0), LocalDateTime(2026, DECEMBER, 30, 11, 0))
        assertEquals(0, e.dayColumn(LocalDate(2026, DECEMBER, 30), numberOfDays = 3))
    }

    @Test
    fun `an event on New Year's Day is in column 2 of a view from Dec 30`() {
        val e = event(LocalDateTime(2027, JANUARY, 1, 10, 0), LocalDateTime(2027, JANUARY, 1, 11, 0))
        assertEquals(2, e.dayColumn(LocalDate(2026, DECEMBER, 30), numberOfDays = 3))
    }

    @Test
    fun `an event on Jan 2 is in column 3 of a 4-day view from Dec 30`() {
        val e = event(LocalDateTime(2027, JANUARY, 2, 10, 0), LocalDateTime(2027, JANUARY, 2, 11, 0))
        assertEquals(3, e.dayColumn(LocalDate(2026, DECEMBER, 30), numberOfDays = 4))
    }

    @Test
    fun `an event the day after the view has no column`() {
        // Was clamped to numberOfDays: one past the last column.
        val e = event(LocalDateTime(2026, NOVEMBER, 19, 10, 0), LocalDateTime(2026, NOVEMBER, 19, 11, 0))
        assertNull(e.dayColumn(LocalDate(2026, NOVEMBER, 16), numberOfDays = 3))
    }

    @Test
    fun `an event the day before the view has no column`() {
        // Was clamped to 0: drawn on the view's first day.
        val e = event(LocalDateTime(2026, NOVEMBER, 15, 10, 0), LocalDateTime(2026, NOVEMBER, 15, 11, 0))
        assertNull(e.dayColumn(LocalDate(2026, NOVEMBER, 16), numberOfDays = 3))
    }

    @Test
    fun `an event on the same day a year later has no column`() {
        val e = event(LocalDateTime(2027, NOVEMBER, 16, 10, 0), LocalDateTime(2027, NOVEMBER, 16, 11, 0))
        assertNull(e.dayColumn(LocalDate(2026, NOVEMBER, 16), numberOfDays = 3))
    }

    @Test
    fun `the pieces of an event over New Year are in their days' columns`() {
        val pieces = event(LocalDateTime(2026, DECEMBER, 31, 20, 0), LocalDateTime(2027, JANUARY, 1, 2, 0))
            .splitToMultipleEvents()
        assertEquals(listOf(1, 2), pieces.map { it.dayColumn(LocalDate(2026, DECEMBER, 30), numberOfDays = 3) })
    }

    // --- #12: multi-day events in SubdivisionCalculator and visible-piece filtering ---

    @Test
    fun `visible pieces of a multi-day event spanning before and past the view all have subdivisions`() {
        val conference = event(LocalDateTime(2026, NOVEMBER, 13, 9, 0), LocalDateTime(2026, NOVEMBER, 16, 12, 0))
        val nightDrive = event(LocalDateTime(2026, NOVEMBER, 15, 22, 0), LocalDateTime(2026, NOVEMBER, 16, 2, 0))
        val startDay = LocalDate(2026, NOVEMBER, 14)
        val numberOfDays = 2 // Nov 14, Nov 15

        val visiblePieces = listOf(conference, nightDrive)
            .flatMap { it.splitToMultipleEvents() }
            .filter { it.dayColumn(startDay, numberOfDays) != null }

        assertEquals(3, visiblePieces.size) // conference day 2 & 3, nightDrive day 1
        assertEquals(listOf(0, 1, 1), visiblePieces.map { it.dayColumn(startDay, numberOfDays) })

        val calculator = SubdivisionCalculator(logger, maxSubdivisionsPerDay = 4)
        visiblePieces.forEach { calculator.contributeEventToCalculation(it) }
        val placed = calculator.calculateAllSubdivisions()

        visiblePieces.forEach { piece ->
            assertTrue("Expected placement for $piece", piece in placed)
        }
        // Conference day 3 (all day Nov 15) and nightDrive day 1 (22:00-23:59 Nov 15) overlap on Nov 15.
        assertTrue(placed[visiblePieces[1]] != placed[visiblePieces[2]])
    }

    @Test
    fun `SubdivisionCalculator skips a corrupt multi-day event whose end is before start`() {
        val broken = event(LocalDateTime(2026, NOVEMBER, 17, 10, 0), LocalDateTime(2026, NOVEMBER, 16, 9, 0))
        val good = event(LocalDateTime(2026, NOVEMBER, 16, 10, 0), LocalDateTime(2026, NOVEMBER, 16, 11, 0))
        val calculator = SubdivisionCalculator(logger, maxSubdivisionsPerDay = 4)
        calculator.contributeEventToCalculation(broken)
        calculator.contributeEventToCalculation(good)

        val placed = calculator.calculateAllSubdivisions()
        assertEquals(1, placed.size)
        assertTrue(good in placed)
    }
}
