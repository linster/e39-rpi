package ca.stefanm.ibus.gui.pim.calendar.views.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.e39pim.v1.AkonadiState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.BridgeSummary
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.ConnectionState
import ca.stefanm.ibus.lib.system.backends.BackendRunState

/**
 * One-line explanation for why a calendar screen has no events (#19, #193), or null
 * when the bridge and Akonadi are running with at least one calendar.
 */
internal fun calendarStatusMessage(
    state: ConnectionState,
    summary: BridgeSummary?,
    pimBackendState: BackendRunState = BackendRunState.UNAVAILABLE,
): String? {
    if (state !is ConnectionState.Connected) {
        when (pimBackendState) {
            BackendRunState.STARTING -> return "Starting PIM backend..."
            BackendRunState.STOPPING -> return "Stopping PIM backend..."
            else -> Unit
        }
    }
    return when (state) {
        is ConnectionState.Connecting -> null
        is ConnectionState.Unavailable -> {
            val reason = state.reason.trim()
            if (reason.isEmpty()) "Calendar not reachable" else "Calendar not reachable: $reason"
        }
        is ConnectionState.Connected -> {
            if (summary == null) {
                null
            } else {
                when (summary.akonadiState) {
                    AkonadiState.AKONADI_STATE_RUNNING.name ->
                        if (summary.calendars.isEmpty()) "No calendars yet: add one in Calendar → Setup" else null
                    AkonadiState.AKONADI_STATE_STARTING.name -> "Calendar starting..."
                    AkonadiState.AKONADI_STATE_UPGRADING.name -> "Calendar upgrading..."
                    AkonadiState.AKONADI_STATE_STOPPING.name -> "Calendar stopping..."
                    AkonadiState.AKONADI_STATE_NOT_RUNNING.name -> "Calendar service isn't running"
                    AkonadiState.AKONADI_STATE_BROKEN.name -> {
                        val reason = summary.brokenReason.trim()
                        if (reason.isEmpty()) "Calendar error" else "Calendar error: $reason"
                    }
                    else -> "Calendar isn't ready"
                }
            }
        }
    }
}

/** One-line banner shown on calendar screens when the PIM bridge or Akonadi isn't ready (#19). */
@Composable
fun CalendarStatusBanner(message: String?) {
    if (message.isNullOrBlank()) return
    val theme = ThemeWrapper.ThemeHandle.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(theme.colors.sideMenuBorder)
            .padding(
                horizontal = 6.dp,
                vertical = 2.dp,
            ),
    ) {
        Text(
            text = message,
            color = theme.colors.TEXT_WHITE,
            fontSize = (theme.smallItem.fontSize.value * 0.85f).sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
