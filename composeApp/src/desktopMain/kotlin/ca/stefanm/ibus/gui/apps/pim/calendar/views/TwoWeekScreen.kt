package ca.stefanm.ibus.gui.pim.calendar.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.gui.docs.CalendarScreenDocPartition
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.halveIfNotPixelDoubled
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.pim.calendar.repo.api.MonthViewRepo
import ca.stefanm.ibus.gui.pim.calendar.views.parts.CalendarStatusBanner
import ca.stefanm.ibus.gui.pim.calendar.views.parts.NorthButtonRow
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaCalendarEventData
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.formatAgendaDateRange
import ca.stefanm.ibus.gui.pim.calendar.views.parts.calendarStatusMessage
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaMonth
import kotlinx.datetime.toLocalDateTime
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject
import javax.inject.Named
import kotlin.time.Clock

/** One event line rendered inside a day cell of [TwoWeekScreen]. */
internal data class TwoWeekCellEvent(
    val title: String,
    /** Empty for all-day events; "HH:MM" (or "↪" for a multi-day continuation) for timed events. */
    val timeLabel: String,
    val allDay: Boolean,
    val color: androidx.compose.ui.graphics.Color,
)

/** Partitioned and capped events for one day cell. */
internal data class TwoWeekDayCellModel(
    val visible: List<TwoWeekCellEvent>,
    val overflowCount: Int,
)

/**
 * Two-week calendar view (#18): a 4-week [SmoothScroll.GridScroll] showing
 * 2 weeks at a time (Sun–Sat). Each row starts with a narrow week-opener cell
 * that opens that week's 7-day [WeekScreen]; each day cell lists its all-day
 * and timed events and opens that day's 1-day [WeekScreen].
 */
@ScreenDoc(
    screenName = "TwoWeekScreen",
    description = "Calendar two-week grid view (4-week scroll, 2 visible at once)",
    navigatesTo = [
        ScreenDoc.NavigateTo(WeekScreen::class),
    ]
)
@ScreenDoc.AllowsGoBack
@CalendarScreenDocPartition
@AutoDiscover
class TwoWeekScreen @Inject constructor(
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerService: KnobListenerService,
    private val calendarOptionsMenu: CalendarOptionsMenu,
    private val monthViewRepo: MonthViewRepo,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "TwoWeekScreen"
        const val WEEKS_IN_GRID = 4
        const val STEP_WEEKS = 2
        const val MAX_EVENTS_PER_CELL = 5
        private const val WEEK_OPENER_WEIGHT = 0.55f
        private val COLUMN_WEIGHTS = listOf(WEEK_OPENER_WEIGHT, 1f, 1f, 1f, 1f, 1f, 1f, 1f)
        private val WEEKDAY_LABELS = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

        /** The Sunday on or before [date] (matches MonthScreen's Sun–Sat grid). */
        internal fun sundayOfWeek(date: LocalDate): LocalDate {
            val daysBack = date.dayOfWeek.isoDayNumber % 7
            return date.minus(daysBack, DateTimeUnit.DAY)
        }

        /** Week-of-year number for a Sun–Sat week row (e.g. 49 for "W49"). */
        internal fun weekNumberOf(weekStart: LocalDate): Int =
            weekStart.toJavaLocalDate().get(WeekFields.SUNDAY_START.weekOfWeekBasedYear())

        /** Day header inside a cell: "6 Dec" on the first cell or the 1st of a month, else "7". */
        internal fun dayCellLabel(day: LocalDate, isFirstCell: Boolean): String =
            if (isFirstCell || day.day == 1) {
                "${day.day} ${day.month.toJavaMonth().getDisplayName(TextStyle.SHORT_STANDALONE, Locale.CANADA)}"
            } else {
                day.day.toString()
            }

        /** All-day events first (by title), then timed events (by start time), capped to [maxShown]. */
        internal fun cellEventsForDay(
            events: List<AgendaCalendarEventData>,
            day: LocalDate,
            zone: TimeZone = TimeZone.currentSystemDefault(),
            maxShown: Int = MAX_EVENTS_PER_CELL,
        ): TwoWeekDayCellModel {
            val allDay = events
                .filter { it.allDayEvent }
                .sortedBy { it.headerText.lowercase() }
                .map { TwoWeekCellEvent(it.headerText, "", allDay = true, color = it.color) }

            val timed = events
                .filterNot { it.allDayEvent }
                .sortedWith(compareBy({ it.start }, { it.headerText.lowercase() }))
                .map { event ->
                    val startLocal = event.start.toLocalDateTime(zone)
                    val timeLabel = if (startLocal.date == day) {
                        "%02d:%02d".format(startLocal.hour, startLocal.minute)
                    } else {
                        "↪"
                    }
                    TwoWeekCellEvent(event.headerText, timeLabel, allDay = false, color = event.color)
                }

            val combined = allDay + timed
            return TwoWeekDayCellModel(
                visible = combined.take(maxShown),
                overflowCount = (combined.size - maxShown).coerceAtLeast(0),
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = TwoWeekScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val zone = TimeZone.currentSystemDefault()
        val today = Clock.System.now().toLocalDateTime(zone).date
        val gridStart = remember { mutableStateOf(sundayOfWeek(today)) }
        val gridEnd = gridStart.value.plus(WEEKS_IN_GRID * 7 - 1, DateTimeUnit.DAY)

        val eventsByDay = remember(gridStart.value) {
            monthViewRepo.eventsByDay(firstDay = gridStart.value, lastDay = gridEnd)
        }.collectAsState(emptyMap()).value
        val status = remember { monthViewRepo.status() }.collectAsState(null).value
        val statusBanner = status?.let { calendarStatusMessage(it.connectionState, it.summary) }

        val knobState = setupListener(knobListenerService, logger, TAG)
        val colors = ThemeWrapper.ThemeHandle.current.colors

        val gridItems: List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit> =
            buildList {
                for (weekIndex in 0 until WEEKS_IN_GRID) {
                    val weekStart = gridStart.value.plus(weekIndex * 7, DateTimeUnit.DAY)
                    val weekNum = weekNumberOf(weekStart)
                    add { allocatedIndex, currentIndex ->
                        WeekOpenerCell(
                            weekNumber = weekNum,
                            weekStart = weekStart,
                            isSelected = allocatedIndex == currentIndex,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                WeekScreen.openWithParameters(
                                    navigationNodeTraverser,
                                    WeekScreen.WeekScreenParameters(numberOfDays = 7, startDay = weekStart),
                                )
                            },
                        )
                    }
                    for (dayOffset in 0 until 7) {
                        val day = weekStart.plus(dayOffset, DateTimeUnit.DAY)
                        val cellModel = cellEventsForDay(eventsByDay[day].orEmpty(), day, zone)
                        val label = dayCellLabel(day, isFirstCell = weekIndex == 0 && dayOffset == 0)
                        add { allocatedIndex, currentIndex ->
                            TwoWeekDayCell(
                                label = label,
                                isToday = day == today,
                                model = cellModel,
                                isSelected = allocatedIndex == currentIndex,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    WeekScreen.openWithParameters(
                                        navigationNodeTraverser,
                                        WeekScreen.WeekScreenParameters(numberOfDays = 1, startDay = day),
                                    )
                                },
                            )
                        }
                    }
                }
            }

        Column(
            Modifier
                .fillMaxSize()
                .background(colors.menuBackground)
        ) {
            NorthButtonRow(
                knobState = knobState,
                timePeriodLabel = formatAgendaDateRange(gridStart.value, WEEKS_IN_GRID * 7),
                onPreviousClicked = { gridStart.value = gridStart.value.minus(STEP_WEEKS * 7, DateTimeUnit.DAY) },
                onNextClicked = { gridStart.value = gridStart.value.plus(STEP_WEEKS * 7, DateTimeUnit.DAY) },
                onMenuClicked = { calendarOptionsMenu.showCalendarOptionsMenu() },
            )
            CalendarStatusBanner(statusBanner)
            WeekdayHeaderRow()
            SmoothScroll.GridScroll(
                modifier = Modifier.fillMaxWidth().weight(1f),
                knobState = knobState,
                tag = TAG,
                logger = logger,
                rowHeightFraction = 0.5f,
                columnWeights = COLUMN_WEIGHTS,
                items = gridItems,
            )
        }
    }

    @Composable
    private fun WeekdayHeaderRow() {
        val theme = ThemeWrapper.ThemeHandle.current
        val scrollbarReserve = 18.dp.halveIfNotPixelDoubled()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.colors.menuBackground)
                .padding(end = scrollbarReserve, top = 2.dp.halveIfNotPixelDoubled(), bottom = 2.dp.halveIfNotPixelDoubled()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(WEEK_OPENER_WEIGHT), contentAlignment = Alignment.Center) {
                Text(
                    text = "Wk",
                    color = theme.colors.textMenuColorAccent,
                    fontSize = (theme.smallItem.fontSize.value * 0.7f).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            WEEKDAY_LABELS.forEach { dayName ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = dayName,
                        color = theme.colors.TEXT_WHITE,
                        fontSize = (theme.smallItem.fontSize.value * 0.75f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    @Composable
    private fun WeekOpenerCell(
        weekNumber: Int,
        weekStart: LocalDate,
        isSelected: Boolean,
        onClicked: () -> Unit,
    ) {
        val theme = ThemeWrapper.ThemeHandle.current
        val weekLabel = formatAgendaDateRange(weekStart, 7)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    selected = isSelected
                    contentDescription = "Week $weekNumber ($weekLabel)"
                }
                .clickable { onClicked() }
                .background(theme.colors.sideMenuBorder.copy(alpha = 0.3f))
                .border(
                    width = if (isSelected) 3.dp.halveIfNotPixelDoubled() else 1.dp,
                    color = if (isSelected) theme.colors.selectedColor else theme.colors.sideMenuBorder,
                )
                .padding(2.dp.halveIfNotPixelDoubled()),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "W$weekNumber",
                    color = if (isSelected) theme.colors.selectedColor else theme.colors.TEXT_WHITE,
                    fontSize = (theme.smallItem.fontSize.value * 0.72f).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    text = "▸",
                    color = if (isSelected) theme.colors.selectedColor else theme.colors.textMenuColorAccent,
                    fontSize = (theme.smallItem.fontSize.value * 0.8f).sp,
                    maxLines = 1,
                )
            }
        }
    }

    @Composable
    private fun TwoWeekDayCell(
        label: String,
        isToday: Boolean,
        model: TwoWeekDayCellModel,
        isSelected: Boolean,
        onClicked: () -> Unit,
    ) {
        val theme = ThemeWrapper.ThemeHandle.current
        val pad = 4.dp.halveIfNotPixelDoubled()
        val gap = 2.dp.halveIfNotPixelDoubled()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    selected = isSelected
                    if (isToday) contentDescription = "Today"
                }
                .clickable { onClicked() }
                .background(theme.colors.menuBackground)
                .border(
                    width = if (isSelected) 3.dp.halveIfNotPixelDoubled() else 1.dp,
                    color = if (isSelected) theme.colors.selectedColor else theme.colors.sideMenuBorder,
                )
                .padding(pad),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    color = if (isToday || isSelected) theme.colors.selectedColor else theme.colors.TEXT_WHITE,
                    fontSize = (theme.smallItem.fontSize.value * 0.75f).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (model.overflowCount > 0) {
                    Text(
                        text = "+${model.overflowCount}",
                        color = theme.colors.textMenuColorAccent,
                        fontSize = (theme.smallItem.fontSize.value * 0.6f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }

            model.visible.forEach { event ->
                if (event.allDay) {
                    AllDayEventStrip(event)
                } else {
                    TimedEventRow(event)
                }
            }
        }
    }

    @Composable
    private fun AllDayEventStrip(event: TwoWeekCellEvent) {
        val theme = ThemeWrapper.ThemeHandle.current
        val barWidth = 3.dp.halveIfNotPixelDoubled()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(event.color.copy(alpha = 0.35f), RoundedCornerShape(3.dp))
                .padding(end = 3.dp.halveIfNotPixelDoubled()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(barWidth)
                    .height(14.dp.halveIfNotPixelDoubled())
                    .background(event.color)
            )
            Spacer(Modifier.width(3.dp.halveIfNotPixelDoubled()))
            Text(
                text = event.title,
                color = theme.colors.TEXT_WHITE,
                fontSize = (theme.smallItem.fontSize.value * 0.6f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    private fun TimedEventRow(event: TwoWeekCellEvent) {
        val theme = ThemeWrapper.ThemeHandle.current
        val barWidth = 3.dp.halveIfNotPixelDoubled()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(barWidth)
                    .height(12.dp.halveIfNotPixelDoubled())
                    .background(event.color)
            )
            Spacer(Modifier.width(3.dp.halveIfNotPixelDoubled()))
            Text(
                text = "${event.timeLabel} ${event.title}",
                color = theme.colors.TEXT_WHITE,
                fontSize = (theme.smallItem.fontSize.value * 0.58f).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
