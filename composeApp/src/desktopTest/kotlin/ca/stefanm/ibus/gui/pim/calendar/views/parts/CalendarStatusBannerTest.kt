package ca.stefanm.ibus.gui.pim.calendar.views.parts

import ca.stefanm.e39pim.v1.AkonadiState
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.BridgeSummary
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.ConnectionState
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

internal class CalendarStatusBannerTest {

    private fun summary(
        state: AkonadiState,
        brokenReason: String = "",
        calendars: List<String> = listOf("Personal (Local)"),
    ) = BridgeSummary(
        akonadiState = state.name,
        brokenReason = brokenReason,
        bridgeVersion = "1.0",
        akonadiVersion = "6.0",
        calendars = calendars,
    )

    @Test
    fun healthyAndConnectingShowNoBanner() {
        assertNull(calendarStatusMessage(ConnectionState.Connecting, null))
        assertNull(calendarStatusMessage(ConnectionState.Connected("localhost:50052"), null))
        assertNull(
            calendarStatusMessage(
                ConnectionState.Connected("localhost:50052"),
                summary(AkonadiState.AKONADI_STATE_RUNNING, calendars = listOf("Test calendar (Local)")),
            )
        )
    }

    @Test
    fun unavailableExplainsWhy() {
        assertEquals(
            "Calendar not reachable: Connection refused",
            calendarStatusMessage(ConnectionState.Unavailable("localhost:50052", "Connection refused"), null),
        )
        assertEquals(
            "Calendar not reachable",
            calendarStatusMessage(ConnectionState.Unavailable("localhost:50052", "  "), null),
        )
    }

    @Test
    fun startingPimBackendShowsFriendlyBannerInsteadOfConnectionRefused() {
        assertEquals(
            "Starting PIM backend...",
            calendarStatusMessage(ConnectionState.Connecting, null, BackendRunState.STARTING),
        )
        assertEquals(
            "Starting PIM backend...",
            calendarStatusMessage(
                ConnectionState.Unavailable("localhost:50052", "Connection refused"),
                null,
                BackendRunState.STARTING,
            ),
        )
        assertEquals(
            "Stopping PIM backend...",
            calendarStatusMessage(ConnectionState.Connecting, null, BackendRunState.STOPPING),
        )
        // Once connected, normal Akonadi status wins even if backend state lags briefly.
        assertNull(
            calendarStatusMessage(
                ConnectionState.Connected("localhost:50052"),
                summary(AkonadiState.AKONADI_STATE_RUNNING),
                BackendRunState.STARTING,
            )
        )
    }

    @Test
    fun akonadiStatesAndNoCalendars() {
        val connected = ConnectionState.Connected("localhost:50052")
        assertEquals(
            "No calendars yet: add one in Calendar → Setup",
            calendarStatusMessage(connected, summary(AkonadiState.AKONADI_STATE_RUNNING, calendars = emptyList())),
        )
        assertEquals(
            "Calendar starting...",
            calendarStatusMessage(connected, summary(AkonadiState.AKONADI_STATE_STARTING, calendars = emptyList())),
        )
        assertEquals(
            "Calendar upgrading...",
            calendarStatusMessage(connected, summary(AkonadiState.AKONADI_STATE_UPGRADING, calendars = emptyList())),
        )
        assertEquals(
            "Calendar stopping...",
            calendarStatusMessage(connected, summary(AkonadiState.AKONADI_STATE_STOPPING, calendars = emptyList())),
        )
        assertEquals(
            "Calendar service isn't running",
            calendarStatusMessage(connected, summary(AkonadiState.AKONADI_STATE_NOT_RUNNING, calendars = emptyList())),
        )
        assertEquals(
            "Calendar error: DB failed",
            calendarStatusMessage(connected, summary(AkonadiState.AKONADI_STATE_BROKEN, brokenReason = "DB failed", calendars = emptyList())),
        )
        assertEquals(
            "Calendar error",
            calendarStatusMessage(connected, summary(AkonadiState.AKONADI_STATE_BROKEN, brokenReason = "", calendars = emptyList())),
        )
        assertEquals(
            "Calendar isn't ready",
            calendarStatusMessage(connected, summary(AkonadiState.AKONADI_STATE_UNSPECIFIED, calendars = emptyList())),
        )
    }
}
