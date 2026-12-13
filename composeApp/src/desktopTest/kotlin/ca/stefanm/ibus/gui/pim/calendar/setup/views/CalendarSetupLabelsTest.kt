package ca.stefanm.ibus.gui.pim.calendar.setup.views

import androidx.compose.ui.graphics.Color
import ca.stefanm.e39pim.v1.AkonadiState
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.PimBackendSettings
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.BridgeSummary
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.ConnectionState
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

internal class CalendarSetupLabelsTest {

    @Test
    fun statusLinesOmitInlineCalendarListSoButtonsStayVisible() {
        val settings = PimBackendSettings(host = "localhost", port = 50052)
        val summary = BridgeSummary(
            akonadiState = AkonadiState.AKONADI_STATE_RUNNING.name,
            brokenReason = "",
            bridgeVersion = "5e00b54",
            akonadiVersion = "26.04.0",
            calendars = (1..26).map { "Calendar $it" },
        )

        val lines = CalendarSetupLabels.statusLines(settings, ConnectionState.Connected("localhost:50052"), summary)

        assertEquals(3, lines.size)
        assertEquals("PIM bridge: localhost:50052", lines[0])
        assertEquals("Status: connected", lines[1])
        assertEquals("Akonadi: running, KDE 26.04.0, bridge 5e00b54", lines[2])
        assertFalse(lines.any { it.contains("Calendar 1") })
        assertEquals("Calendars (26)...", CalendarSetupLabels.calendarsButtonLabel(ConnectionState.Connected("localhost:50052"), summary))
    }

    @Test
    fun statusLinesShowStartingPimBackendWhenOnDemandStarting() {
        val settings = PimBackendSettings(host = "localhost", port = 50052)
        val lines = CalendarSetupLabels.statusLines(
            settings = settings,
            state = ConnectionState.Unavailable("localhost:50052", "Connection refused"),
            summary = null,
            pimBackendState = BackendRunState.STARTING,
        )
        assertEquals(listOf("PIM bridge: localhost:50052", "Status: starting PIM backend..."), lines)
    }

    @Test
    fun calendarsButtonLabelOmitsCountWhenUnavailable() {
        assertEquals(
            "Calendars...",
            CalendarSetupLabels.calendarsButtonLabel(ConnectionState.Unavailable("localhost:50052", "Connection refused"), null),
        )
    }

    @Test
    fun calendarLineAndDetailsFormatTagsCleanly() {
        val writable = CalendarInfo("1", "Personal", "Google", Color.Blue, readOnly = false, hasEvents = true, hasTodos = false)
        assertEquals("Personal", CalendarSetupLabels.calendarLine(writable))
        assertEquals(listOf("Account: Google", "Contains: Events", "Access: Writable"), CalendarSetupLabels.calendarDetails(writable))

        val readOnlyTasks = CalendarInfo("2", "Birthdays", "Google", Color.Red, readOnly = true, hasEvents = false, hasTodos = true)
        assertEquals("Birthdays (Tasks, read-only)", CalendarSetupLabels.calendarLine(readOnlyTasks))
        assertEquals(listOf("Account: Google", "Contains: Tasks", "Access: Read-only"), CalendarSetupLabels.calendarDetails(readOnlyTasks))
    }
}
