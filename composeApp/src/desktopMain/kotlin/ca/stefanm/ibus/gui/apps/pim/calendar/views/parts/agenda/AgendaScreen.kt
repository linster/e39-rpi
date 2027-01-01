package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.gui.pim.calendar.views.parts.CalendarStatusBanner
import ca.stefanm.ibus.gui.pim.calendar.views.parts.NorthButtonRowWithScroll
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.lib.logging.Logger
import com.kizitonwose.calendar.core.minusDays
import com.kizitonwose.calendar.core.plusDays
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.*
import kotlinx.datetime.TimeZone
import java.time.format.TextStyle
import java.util.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

internal fun formatAgendaDateRange(start: LocalDate, numberOfDays: Int): String {
    fun labelForDay(day: LocalDate) =
        "${day.day} ${day.month.toJavaMonth().getDisplayName(TextStyle.SHORT_STANDALONE, Locale.CANADA)}"

    val end = start.plusDays((numberOfDays - 1).coerceAtLeast(0))
    return if (end == start) labelForDay(start) else "${labelForDay(start)} - ${labelForDay(end)}"
}

/**
 * Initial agenda scroll hour (`0..maxStartHour`) when opening the calendar day/week view (#278).
 *
 * Defaults to the current local hour so opening the agenda lands on the current time of day
 * rather than midnight (`12:00 AM`).
 */
internal fun initialAgendaStartHour(
    currentHour: Int = Clock.System.now()
        .toLocalDateTime(TimeZone.currentSystemDefault())
        .hour,
    maxStartHour: Int = 23,
): Int {
    val upperBound = maxStartHour.coerceIn(0, 23)
    return currentHour.coerceIn(0, upperBound)
}

@Composable
fun AgendaScreen(
    knobListenerService : KnobListenerService,
    logger : Logger,
    numberOfDays : Int,
    eventData: List<AgendaCalendarEventData>,
    onMenuClicked : () -> Unit = {},
    startDay : LocalDate? = null,
    onStartDayChanged : ((LocalDate) -> Unit)? = null,
    statusBanner : String? = null,
    initialStartHour : Int? = null,
) {
    val scope = rememberCoroutineScope()

    val knobState = setupListener(
        knobListenerService,
        logger,
        "agendaScreen"
    )

    val fallbackStartDay = remember {
        mutableStateOf(
            Clock.System.now()
                .toLocalDateTime(TimeZone.currentSystemDefault())
                .date
        )
    }
    val currentStartDay = startDay ?: fallbackStartDay.value

    val timePeriodLabel = formatAgendaDateRange(currentStartDay, numberOfDays)

    val currentlySelectedEventLabel = remember { mutableStateOf("Event") }

    val agendaCalendarLayoutHeader = remember(timePeriodLabel) { mutableStateOf(timePeriodLabel) }
    var headerResetJob by remember { mutableStateOf<Job?>(null) }

    val startHour = remember {
        mutableStateOf(
            initialAgendaStartHour(
                currentHour = initialStartHour ?: Clock.System.now()
                    .toLocalDateTime(TimeZone.currentSystemDefault())
                    .hour
            )
        )
    }
    val maxStartHour = remember { mutableStateOf(23) }

    fun moveStartDay(next: LocalDate) {
        headerResetJob?.cancel()
        if (onStartDayChanged != null) {
            onStartDayChanged(next)
        } else {
            fallbackStartDay.value = next
        }
    }

    key(Unit) {
        Column(Modifier.fillMaxSize()) {
            NorthButtonRowWithScroll(
                knobState = knobState,
                timePeriodLabel = agendaCalendarLayoutHeader.value,
                onPreviousClicked = {
                    moveStartDay(currentStartDay.minusDays(numberOfDays))
                },
                onNextClicked = {
                    moveStartDay(currentStartDay.plusDays(numberOfDays))
                },
                onMenuClicked = { onMenuClicked() },
                onUpClicked = {
                    startHour.value = (startHour.value - 1).coerceIn(0..maxStartHour.value)
                },
                onDownClicked = {
                    startHour.value = (startHour.value + 1).coerceIn(0..maxStartHour.value)
                }
            )
            CalendarStatusBanner(statusBanner)
            AgendaCalendarLayout(
                modifier = Modifier.weight(1f),
                knobState = knobState,
                numberOfDays = numberOfDays,
                startDay = currentStartDay,
                events = eventData,
                startHour = startHour.value,
                onScrollToHour = { hour -> startHour.value = hour.coerceIn(0..maxStartHour.value) },
                onMaxStartHourChanged = { max ->
                    val clampedMax = max.coerceIn(0, 23)
                    maxStartHour.value = clampedMax
                    if (startHour.value > clampedMax) startHour.value = clampedMax
                },
                onCalendarItemSelectedChange = { event ->
                    currentlySelectedEventLabel.value = "Event: ${event.headerText}, ${event.getBodyText()}"
                    headerResetJob?.cancel()
                    headerResetJob = scope.launch {
                        agendaCalendarLayoutHeader.value = currentlySelectedEventLabel.value
                        delay(2.seconds)
                        agendaCalendarLayoutHeader.value = timePeriodLabel
                    }
                }
            )
        }
    }

}