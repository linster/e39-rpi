package ca.stefanm.ibus.gui.pim.calendar.views.editor

import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarEventRef
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaCalendarEventData
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(kotlin.time.ExperimentalTime::class, ExperimentalUuidApi::class)
internal class CalendarEventEditPreviewTest {

    private val zone = TimeZone.currentSystemDefault()

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Instant =
        LocalDateTime(day, LocalTime(hour, minute)).toInstant(zone)

    private fun ref(
        eventId: String,
        recurrenceId: Instant? = null,
        calendarId: String = "cal-1",
        revision: Long = 1,
        recurring: Boolean = recurrenceId != null,
    ) = CalendarEventRef(
        eventId = eventId,
        recurrenceId = recurrenceId,
        calendarId = calendarId,
        revision = revision,
        readOnly = false,
        recurring = recurring,
    )

    private fun event(
        name: String,
        start: Instant,
        end: Instant,
        eventRef: CalendarEventRef? = null,
    ) = AgendaCalendarEventData(
        headerText = name,
        start = start,
        end = end,
        color = Color.Blue,
        eventRef = eventRef,
    )

    @Test
    fun editedEventAppearsOnceAlongsideOtherEvents() {
        val day = LocalDate(2026, 11, 16)
        val solo = event("Solo", at(day, 10), at(day, 12), ref("ev-1"))
        val neighbor = event("Neighbor", at(day, 14), at(day, 16), ref("ev-2"))

        val preview = CalendarEventEditScreen.previewEventsForEditor(listOf(solo, neighbor), solo)
        assertEquals(listOf("Neighbor", "Solo"), preview.map { it.headerText })
    }

    @Test
    fun editedEventWithChangedNameAndTimesStillReplacesOriginal() {
        val day = LocalDate(2026, 11, 16)
        val original = event("Standup", at(day, 9), at(day, 10), ref("ev-1", revision = 2))
        val modified = original.copy(headerText = "Standup (moved)", start = at(day, 11), end = at(day, 12))

        val preview = CalendarEventEditScreen.previewEventsForEditor(listOf(original), modified)
        assertEquals(1, preview.size)
        assertEquals("Standup (moved)", preview.single().headerText)
        assertEquals(at(day, 11), preview.single().start)
    }

    @Test
    fun recurringEventExcludesOnlyMatchingOccurrence() {
        val day1 = LocalDate(2026, 11, 16)
        val day2 = LocalDate(2026, 11, 17)
        val occ1 = event("Daily", at(day1, 9), at(day1, 10), ref("series-1", recurrenceId = at(day1, 9)))
        val occ2 = event("Daily", at(day2, 9), at(day2, 10), ref("series-1", recurrenceId = at(day2, 9)))

        val editedOcc1 = occ1.copy(headerText = "Daily (edited)")
        val preview = CalendarEventEditScreen.previewEventsForEditor(listOf(occ1, occ2), editedOcc1)
        assertEquals(2, preview.size)
        assertEquals(listOf("Daily", "Daily (edited)"), preview.map { it.headerText })
        assertEquals(at(day2, 9), preview[0].start)
        assertEquals(at(day1, 9), preview[1].start)
    }

    @Test
    fun multiDayEventIsExcludedAndSplitOnce() {
        val d1 = LocalDate(2026, 11, 16)
        val d3 = LocalDate(2026, 11, 18)
        val trip = event("Trip", at(d1, 10), at(d3, 15), ref("ev-trip"))

        val preview = CalendarEventEditScreen.previewEventsForEditor(listOf(trip), trip)
        assertEquals(3, preview.size)
        assertEquals(listOf(1, 2, 3), preview.map { it.multiDayThisPart })
        assertTrue(preview.all { it.multiDayTotalParts == 3 })
    }

    @Test
    fun newEventKeepsAllExistingEvents() {
        val day = LocalDate(2026, 11, 16)
        val existing = event("Existing", at(day, 10), at(day, 11), ref("ev-1"))
        val created = event("New", at(day, 13), at(day, 15), eventRef = null)

        val preview = CalendarEventEditScreen.previewEventsForEditor(listOf(existing), created)
        assertEquals(listOf("Existing", "New"), preview.map { it.headerText })

        val incomplete = CalendarEventEditScreen.previewEventsForEditor(listOf(existing), null)
        assertEquals(listOf("Existing"), incomplete.map { it.headerText })
    }

    @Test
    fun sameEventIdInDifferentCalendarIsNotExcluded() {
        val day = LocalDate(2026, 11, 16)
        val cal1 = event("A", at(day, 10), at(day, 11), ref("ev-1", calendarId = "cal-1"))
        val cal2 = event("B", at(day, 10), at(day, 11), ref("ev-1", calendarId = "cal-2"))

        assertFalse(CalendarEventEditScreen.isSameEventOccurrence(cal1, cal2))
        val preview = CalendarEventEditScreen.previewEventsForEditor(listOf(cal1, cal2), cal1)
        assertEquals(listOf("B", "A"), preview.map { it.headerText })
    }

    @OptIn(ExperimentalUuidApi::class)
    @Test
    fun matchesByUuidWhenEventRefIsNull() {
        val day = LocalDate(2026, 11, 16)
        val id = Uuid.random()
        val a = AgendaCalendarEventData("A", at(day, 10), at(day, 11), Color.Blue, eventUuid = id)
        val b = a.copy(headerText = "A edited")

        assertTrue(CalendarEventEditScreen.isSameEventOccurrence(a, b))
        val preview = CalendarEventEditScreen.previewEventsForEditor(listOf(a), b)
        assertEquals(listOf("A edited"), preview.map { it.headerText })
    }
}
