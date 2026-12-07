package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

internal class AgendaDateRangeTest {

    @Test
    fun inclusiveEndDate() {
        assertEquals("12 Nov - 14 Nov", formatAgendaDateRange(LocalDate(2026, 11, 12), 3))
        assertEquals("15 Nov - 17 Nov", formatAgendaDateRange(LocalDate(2026, 11, 15), 3))
        assertEquals("12 Nov - 18 Nov", formatAgendaDateRange(LocalDate(2026, 11, 12), 7))
        assertEquals("12 Nov", formatAgendaDateRange(LocalDate(2026, 11, 12), 1))
    }

    @Test
    fun crossesMonthAndYearBoundaries() {
        assertEquals("30 Nov - 2 Dec", formatAgendaDateRange(LocalDate(2026, 11, 30), 3))
        assertEquals("30 Dec - 1 Jan", formatAgendaDateRange(LocalDate(2026, 12, 30), 3))
        assertEquals("28 Feb - 2 Mar", formatAgendaDateRange(LocalDate(2026, 2, 28), 3))
        assertEquals("28 Feb - 1 Mar", formatAgendaDateRange(LocalDate(2028, 2, 28), 3))
    }
}
