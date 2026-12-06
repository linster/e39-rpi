package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import ca.stefanm.ibus.gui.pim.calendar.views.parts.NorthButtonRowWithScroll
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.pim.calendar.views.parts.NorthButtonRowWithScroll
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

@Composable
fun AgendaScreen(
    knobListenerService : KnobListenerService,
    logger : Logger,
    numberOfDays : Int,
    eventData: List<AgendaCalendarEventData>,
    onMenuClicked : () -> Unit = {}
) {
    val scope = rememberCoroutineScope()

    val knobState = setupListener(
        knobListenerService,
        logger,
        "agendaScreen"
    )

    val startDay = remember {
        mutableStateOf(
            Clock.System.now()
                .toLocalDateTime(TimeZone.currentSystemDefault())
                .toJavaLocalDateTime()
                .toLocalDate()
                .toKotlinLocalDate()
        )
    }

    fun getLabelForDateRange(start : LocalDate, numberOfDays: Int) : String {
        fun labelForDay(day : LocalDate) =
            "${day.day} ${day.month.toJavaMonth().getDisplayName(TextStyle.SHORT_STANDALONE, Locale.CANADA)}"

        return "${labelForDay(start)} - ${labelForDay(start.plusDays(numberOfDays))}"
    }

    val timePeriodLabel = remember { mutableStateOf(getLabelForDateRange(startDay.value, numberOfDays)) }

    val currentlySelectedEventLabel = remember { mutableStateOf("Event") }

    val agendaCalendarLayoutHeader = remember(timePeriodLabel.value) { mutableStateOf(timePeriodLabel.value) }
    var headerResetJob by remember { mutableStateOf<Job?>(null) }

    val startHour = remember { mutableStateOf(0) }

    key(Unit) {
        Column {
            NorthButtonRowWithScroll(
                knobState = knobState,
                timePeriodLabel = agendaCalendarLayoutHeader.value,
                onPreviousClicked = {
                    startDay.value = startDay.value.minusDays(1 * numberOfDays)
                    timePeriodLabel.value = getLabelForDateRange(startDay.value, numberOfDays)
                },
                onNextClicked = {
                    startDay.value = startDay.value.plusDays(1 * numberOfDays)
                    timePeriodLabel.value = getLabelForDateRange(startDay.value, numberOfDays)
                },
                onMenuClicked = { onMenuClicked() },
                onUpClicked = {
                    startHour.value = (startHour.value - 1).coerceIn(0 until 23)
                },
                onDownClicked = {
                    startHour.value = (startHour.value + 1).coerceIn(0 until 23)
                }
            )
            AgendaCalendarLayout(
                knobState = knobState,
                numberOfDays = numberOfDays,
                startDay = startDay.value,
                events = eventData,
                startHour = startHour.value,
                onScrollToHour = { hour -> startHour.value = hour.coerceIn(0 until 23) },
                onCalendarItemSelectedChange = { event ->
                    currentlySelectedEventLabel.value = "Event: ${event.headerText}, ${event.getBodyText()}"
                    headerResetJob?.cancel()
                    headerResetJob = scope.launch {
                        agendaCalendarLayoutHeader.value = currentlySelectedEventLabel.value
                        delay(2.seconds)
                        agendaCalendarLayoutHeader.value = timePeriodLabel.value
                    }
                }
            )
        }
    }

}