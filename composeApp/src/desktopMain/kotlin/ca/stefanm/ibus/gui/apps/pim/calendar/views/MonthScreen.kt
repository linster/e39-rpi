package ca.stefanm.ibus.gui.pim.calendar.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.menu.widgets.halveIfNotPixelDoubled
import ca.stefanm.ibus.gui.pim.calendar.views.parts.CalendarStatusBanner
import ca.stefanm.ibus.gui.pim.calendar.views.parts.NorthButtonRow
import ca.stefanm.ibus.gui.pim.calendar.views.parts.calendarStatusMessage
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.gui.docs.CalendarScreenDocPartition
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.pim.calendar.repo.api.MonthViewRepo
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaCalendarEventData
import ca.stefanm.ibus.lib.logging.Logger
import androidx.compose.material.Text
import androidx.compose.ui.unit.sp
import com.kizitonwose.calendar.compose.HorizontalCalendar
import com.kizitonwose.calendar.compose.rememberCalendarState
import kotlinx.coroutines.launch
import java.time.format.TextStyle
import java.util.*
import javax.inject.Inject

import com.kizitonwose.calendar.core.*
import kotlinx.datetime.*
import javax.inject.Named

import kotlin.time.Clock


@ScreenDoc(
    screenName = "MonthScreen",
    description = "Calendar month view",
    navigatesTo = []
)
@ScreenDoc.AllowsGoBack
@CalendarScreenDocPartition
@AutoDiscover
class MonthScreen @Inject constructor(
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerService: KnobListenerService,
    private val calendarOptionsMenu: CalendarOptionsMenu,
    private val monthViewRepo: MonthViewRepo,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "MonthScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = MonthScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        Column(
            Modifier
                .fillMaxSize()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
        ) {
            MonthCalendar()
        }
    }

    @Composable
    fun MonthCalendar() {


        val currentMonth = remember { mutableStateOf(YearMonth.now()) }
        val startMonth = remember(currentMonth) { currentMonth.value.minusMonths(50) }
        val endMonth = remember(currentMonth) { currentMonth.value.plusMonths(50) }

        val daysOfTheWeek = remember { daysOfWeek() }

        // The grid shows some days of the previous and next months too.
        // Remembered: each call queries the PIM bridge and watches it.
        val eventsByDay = remember(currentMonth.value) {
            val firstOfMonth = LocalDate(currentMonth.value.year, currentMonth.value.month, 1)
            monthViewRepo.eventsByDay(
                firstDay = firstOfMonth.minus(7, DateTimeUnit.DAY),
                lastDay = firstOfMonth.plus(1, DateTimeUnit.MONTH).plus(13, DateTimeUnit.DAY),
            )
        }.collectAsState(emptyMap()).value
        val status = remember { monthViewRepo.status() }.collectAsState(null).value
        val statusBanner = status?.let { calendarStatusMessage(it.connectionState, it.summary) }

        val state = rememberCalendarState(
            startMonth = startMonth,
            endMonth = endMonth,
            firstVisibleMonth = currentMonth.value,
            firstDayOfWeek = daysOfTheWeek.first(),

            )

        val scope = rememberCoroutineScope()

        val knobState = setupListener(
            knobListenerService,
            logger,
            "monthScreen"
        )


        //Try the MonthContainer

        Column {

            NorthButtonRow(
                knobState = knobState,
                timePeriodLabel = currentMonth.value.let { yearMonth ->
                    " ${
                        yearMonth.month.toJavaMonth().getDisplayName(TextStyle.FULL, Locale.getDefault())
                    } ${yearMonth.year}"
                },
                onMenuClicked = {
                    calendarOptionsMenu.showCalendarOptionsMenu()
                },
                onPreviousClicked = {
                    scope.launch {
                        val newMonth = currentMonth.value.minusMonths(1)
                        currentMonth.value = newMonth
                        state.scrollToMonth(currentMonth.value)
                    }
                },
                onNextClicked = {
                    scope.launch {
                        val newMonth = currentMonth.value.plusMonths(1)
                        currentMonth.value = newMonth
                        state.scrollToMonth(currentMonth.value)
                    }
                }
            )

            CalendarStatusBanner(statusBanner)

            Row(
                modifier = Modifier
                    .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                    .fillMaxWidth()
            ) {
                for (day in daysOfTheWeek) {
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = day.toJavaDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                        onClicked = {}
                    )
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val weekCount = state.firstVisibleMonth.weekDays.size.coerceAtLeast(5)
                val cellHeight = (maxHeight / weekCount).coerceAtLeast(24.dp.halveIfNotPixelDoubled())
                HorizontalCalendar(
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    userScrollEnabled = true,
                    calendarScrollPaged = false,
                    dayContent = @Composable { day ->

                        KnobObserverBuilder(knobState) { allocatedIndex: Int, currentIndex: Int ->
                            CalendarDay(
                                day = day,
                                events = eventsByDay[day.date].orEmpty(),
                                isSelected = allocatedIndex == currentIndex,
                                cellHeight = cellHeight,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {}
                            )
                        }
                    }
                )
            }
        }

    }
}
@Composable
fun CalendarDay(
    day : CalendarDay,
    events : List<AgendaCalendarEventData>,
    isSelected : Boolean,
    cellHeight : Dp = 50.dp.halveIfNotPixelDoubled(),
    onClicked : () -> Unit
) {

    // The whole date, not just the day of the year: the same date in another year isn't today (#17).
    val isToday : Boolean = day.date ==
            Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date

    Box(
        modifier = Modifier
            // Today is only a label colour on screen; this says it for accessibility and the UI
            // test probe (its ScreenText.description).
            .semantics { if (isToday) contentDescription = "Today" }
            .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
            .fillMaxWidth()
            .border(3.dp.halveIfNotPixelDoubled(), if (!isSelected) Color.White else ThemeWrapper.ThemeHandle.current.colors.selectedColor)
            .height(cellHeight),
        contentAlignment = Alignment.Center
    ) {
        Row {
            MenuItem(
                boxModifier = Modifier.weight(1f),
                label = day.date.dayOfMonth.toString(),
                labelColor = if (isSelected || isToday) {
                    ThemeWrapper.ThemeHandle.current.colors.selectedColor
                } else {
                    ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE
                },
                onClicked = { onClicked() }
            )
            // Event chips: a colour mark for each of the first few events.
            Column(
                modifier = Modifier.padding(end = 4.dp.halveIfNotPixelDoubled()),
                verticalArrangement = Arrangement.spacedBy(2.dp.halveIfNotPixelDoubled())
            ) {
                events.take(MAX_EVENT_CHIPS).forEach { event ->
                    Box(Modifier.size(width = 16.dp.halveIfNotPixelDoubled(), height = 8.dp.halveIfNotPixelDoubled()).background(event.color))
                }
                if (events.size > MAX_EVENT_CHIPS) {
                    Text(
                        "+${events.size - MAX_EVENT_CHIPS}",
                        color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                        fontSize = 10.sp.halveIfNotPixelDoubled()
                    )
                }
            }
        }
    }
}

private const val MAX_EVENT_CHIPS = 3

//TODO clicking on a day should open a side menu with a quick list
//TODO of the events on that day.
//TODO, there should also be a button to open the week view for the week
//TODO that contains that day



