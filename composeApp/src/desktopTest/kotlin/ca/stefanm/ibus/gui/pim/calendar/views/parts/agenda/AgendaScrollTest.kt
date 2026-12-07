package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import org.junit.Assert.assertEquals
import org.junit.Test

internal class AgendaScrollTest {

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
}
