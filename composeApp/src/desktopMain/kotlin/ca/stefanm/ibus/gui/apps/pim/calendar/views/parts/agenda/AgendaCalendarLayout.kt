package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.constraintlayout.compose.*
import ca.stefanm.ibus.di.DaggerApplicationComponent
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import com.kizitonwose.calendar.core.plusDays
import kotlinx.datetime.*
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.char
import java.time.format.TextStyle
import java.util.*
import kotlin.time.Clock

//Need a custom modifier that can be placed in a chain that allows slot bars to be set from not here.

interface AgendaCalendarBoxModifierDescription {

}

/**
 * The smallest start hour (0..23) whose measured row top reaches or exceeds
 * [maxScrollValue], so pressing down stops once the bottom of 11 PM is visible
 * instead of accumulating dead clicks past the bottom (#94).
 */
internal fun maxScrollableStartHour(slotTops: Map<Int, Int>, maxScrollValue: Int): Int {
    if (maxScrollValue <= 0) return 0
    for (hour in 0..23) {
        val top = slotTops[hour] ?: return 23
        if (top >= maxScrollValue) return hour
    }
    return 23
}

/**
 * Returns [maxScrollableStartHour] only once the scroll container has completed its first layout
 * pass (`viewportSize > 0`, valid [maxScrollValue], and all 24 hour dividers positioned).
 *
 * Before layout, `scrollState.viewportSize` is `0` and `scrollState.maxValue` is not yet measured;
 * returning `null` prevents callers from clamping a non-zero initial `startHour` back to `0` (#278).
 */
internal fun measuredMaxScrollableStartHour(
    slotTops: Map<Int, Int>,
    viewportSize: Int,
    maxScrollValue: Int,
): Int? {
    if (viewportSize <= 0 || maxScrollValue == Int.MAX_VALUE) return null
    if ((0..23).any { it !in slotTops }) return null
    return maxScrollableStartHour(slotTops, maxScrollValue)
}

@Composable
fun AgendaCalendarLayout(
    modifier: Modifier = Modifier,
    knobState : KnobObserverBuilderState,
    events : List<AgendaCalendarEventData> = listOf(),

    startDay : LocalDate = Clock.System.now()
        .toLocalDateTime(TimeZone.currentSystemDefault())
        .date,

    //Number of days to display past the startDay
    numberOfDays : Int = 3,

    startHour : Int,

    onDayScroll : (minHour : Int, maxHour : Int) -> Unit = { _, _ -> },
    onScrollToHour : (hour : Int) -> Unit = {},
    onMaxStartHourChanged : (maxHour : Int) -> Unit = {},
    onCalendarItemSelectedChange : (event : AgendaCalendarEventData) -> Unit = {}
) {

    val scrollState = rememberScrollState(0)
    val density = LocalDensity.current
    var leftColumnWidthPx by remember { mutableStateOf(0) }
    val slotTops = remember { mutableStateMapOf<Int, Int>() }

    val maxStartHour = measuredMaxScrollableStartHour(
        slotTops = slotTops,
        viewportSize = scrollState.viewportSize,
        maxScrollValue = scrollState.maxValue,
    )
    LaunchedEffect(maxStartHour) {
        if (maxStartHour != null) {
            onMaxStartHourChanged(maxStartHour)
        }
    }

    LaunchedEffect(startHour, scrollState.viewportSize, scrollState.maxValue, slotTops[startHour]) {
        if (scrollState.viewportSize > 0 && scrollState.maxValue != Int.MAX_VALUE && !scrollState.isScrollInProgress) {
            val target = slotTops[startHour]
                ?: ((startHour / 24f) * (scrollState.maxValue + scrollState.viewportSize)).toInt()
            scrollState.scrollTo(target.coerceIn(0, scrollState.maxValue))
        }
    }

    Column(modifier = modifier) {
        // Fixed day header row above the scrollable hours (#94): always visible
        // and never covers the 11 PM row.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leftColumnWidthPx > 0) {
                Spacer(Modifier.width(with(density) { leftColumnWidthPx.toDp() }))
            } else {
                Box(Modifier.padding(start = 8.dp, end = 8.dp)) {
                    SlotLabel(Modifier.alpha(0f), "12:00 AM")
                }
            }
            Row(Modifier.weight(1f)) {
                (0 until numberOfDays).forEach { dayNumber ->
                    val day = startDay.plusDays(dayNumber)
                    val label = "${
                        day
                            .dayOfWeek
                            .toJavaDayOfWeek()
                            .getDisplayName(TextStyle.SHORT_STANDALONE, Locale.CANADA)
                    } ${day.day} ${day.month.toJavaMonth().getDisplayName(TextStyle.SHORT_STANDALONE, Locale.CANADA)}"

                    DayHeaderChip(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 1.dp),
                        label = label,
                    )
                }
            }
        }

        ConstraintLayout(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(scrollState)) outer@{

            val minHour = 0
            val maxHour = 23

            val slotBarRefs = mutableMapOf<Int, ConstrainedLayoutReference>()
            val slotLabelRefs = mutableMapOf<Int, ConstrainedLayoutReference>()

            val rowGap = 4.dp
            val labelTopGap = 1.dp
            val labelStartGap = 4.dp
            val bottomGap = 2.dp

            ((minHour)..maxHour).forEach { hour ->
                slotBarRefs[hour] = createRef()
                slotLabelRefs[hour] = createRef()
                SlotDivider(
                    Modifier
                        .constrainAs(slotBarRefs[hour]!!) {
                            start.linkTo(parent.start)
                            end.linkTo(parent.end)
                            if (hour == minHour) {
                                //Link to parent because it's the first bar
                                top.linkTo(parent.top)
                            } else {
                                top.linkTo(slotLabelRefs[hour - 1]!!.bottom, margin = rowGap)
                            }
                        }
                        .onGloballyPositioned { slotTops[hour] = it.positionInParent().y.toInt() }
                )

                val labelString = LocalTime(hour = hour, minute = 0, second = 0, nanosecond = 0).format(
                    LocalTime.Format {
                        amPmHour()
                        char(':')
                        minute()
                        char(' ')
                        amPmMarker("AM", "PM")
                    }
                )
                SlotLabel(label = labelString, modifier = Modifier.constrainAs(slotLabelRefs[hour]!!) {
                    top.linkTo(slotBarRefs[hour]!!.bottom, margin = labelTopGap)
                    start.linkTo(parent.start, margin = labelStartGap)
                })

            }

            // A divider under the last hour, for boxes that run to the end of the day (getEndHour() 24).
            slotBarRefs[maxHour + 1] = createRef()
            SlotDivider(
                Modifier
                    .constrainAs(slotBarRefs[maxHour + 1]!!) {
                        start.linkTo(parent.start)
                        end.linkTo(parent.end)
                        top.linkTo(slotLabelRefs[maxHour]!!.bottom, margin = rowGap)
                        bottom.linkTo(parent.bottom, margin = bottomGap)
                    }
                    .onGloballyPositioned { slotTops[maxHour + 1] = it.positionInParent().y.toInt() }
            )

            //Create a barrier to the right of the time slot labels
            val slotLabelBarrier = createEndBarrier(*slotLabelRefs.values.toTypedArray(), margin = labelStartGap)

            val slotLabelBarrierDivider = createRef()
            VerticalDivider(
                Modifier
                    .constrainAs(slotLabelBarrierDivider) {
                        start.linkTo(slotLabelBarrier)
                    }
                    .onGloballyPositioned { leftColumnWidthPx = it.positionInParent().x.toInt() }
            )

            // 4 subdivisions per day means each day has subdivision indices 0, 1, 2, 3.
            // which means that given indices
            ///    0, 1, 2, 3, 4, 5, 6, 7, 8, 9
            //     D  .  .  .  D  .  .  .  D  .
            val subdivisionsPerDay = 4

            val dayRefs = mutableMapOf<Int, ConstrainedLayoutReference>()
            (0..(numberOfDays * subdivisionsPerDay)).forEach { dayNumber ->
                dayRefs[dayNumber] = createRef()
            }

            val daysChain = createHorizontalChain(*dayRefs.values.toTypedArray(), chainStyle = ChainStyle.SpreadInside)
            constrain(daysChain) {
                absoluteLeft.linkTo(slotLabelBarrier)
                absoluteRight.linkTo(parent.absoluteRight)
            }

            (0..(numberOfDays * (subdivisionsPerDay + 0))).forEach { dayNumber ->
                if (dayNumber % subdivisionsPerDay == 0) {
                    VerticalDivider(
                        Modifier.constrainAs(dayRefs[dayNumber]!!) {
                            top.linkTo(parent.top)
                            bottom.linkTo(parent.bottom)
                            height = Dimension.fillToConstraints
                        }
                    )
                } else {
                    //Invisible structural nonsense. Without this ConstraintLayout blows up and idk why.
                    VerticalDivider(
                        Modifier.constrainAs(dayRefs[dayNumber]!!) {
                            top.linkTo(parent.top)
                            bottom.linkTo(parent.bottom)
                            height = Dimension.fillToConstraints
                        },
                        colorOverride = Color.Transparent
                    )
                }
            }

            val logger = remember { DaggerApplicationComponent.create().logger() }
            val subdivisionCalculator = SubdivisionCalculator(
                logger,
                maxSubdivisionsPerDay = subdivisionsPerDay
            )


            val visiblePieces = events
                .flatMap { it.splitToMultipleEvents() }
                .filter { it.dayColumn(startDay, numberOfDays) != null }

            visiblePieces.forEach { piece ->
                subdivisionCalculator.contributeEventToCalculation(piece)
            }

            val result = subdivisionCalculator.calculateAllSubdivisions()

            visiblePieces.forEach { piece ->
                val dayNumber = piece.dayColumn(startDay, numberOfDays) ?: return@forEach
                val placement = result[piece]
                if (placement == null) {
                    logger.w("AgendaCalendarLayout", "Skipping event with no subdivision placement: ${piece.headerText}")
                    return@forEach
                }
                val startBar = slotBarRefs[piece.getStartHour()]
                val endBar = slotBarRefs[piece.getEndHour()]
                val startDayRef = dayRefs[(dayNumber * subdivisionsPerDay) + placement.first]
                val endDayRef = dayRefs[(dayNumber * subdivisionsPerDay) + placement.last]
                if (startBar == null || endBar == null || startDayRef == null || endDayRef == null) {
                    logger.w(
                        "AgendaCalendarLayout",
                        "Skipping event with out-of-range bounds: ${piece.headerText} " +
                            "(day=$dayNumber, hours=${piece.getStartHour()}..${piece.getEndHour()}, subdivisions=$placement)"
                    )
                    return@forEach
                }

                val ref = createRef()
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    val isSelected = allocatedIndex == currentIndex

                    LaunchedEffect(isSelected, piece) {
                        if (isSelected) {
                            onCalendarItemSelectedChange(piece)
                            if (scrollState.viewportSize > 0) {
                                val fallbackSlotHeight = (scrollState.maxValue + scrollState.viewportSize) / 24f
                                val eventTop = slotTops[piece.getStartHour()]?.toFloat()
                                    ?: (piece.getStartHour() * fallbackSlotHeight)
                                val eventBottom = slotTops[piece.getEndHour()]?.toFloat()
                                    ?: (piece.getEndHour() * fallbackSlotHeight)
                                val viewTop = scrollState.value.toFloat()
                                val viewBottom = (scrollState.value + scrollState.viewportSize).toFloat()
                                if (eventBottom <= viewTop || eventTop >= viewBottom) {
                                    onScrollToHour(piece.getStartHour().coerceIn(0..23))
                                }
                            }
                        }
                    }

                    CalendarEventBox(
                        modifier = Modifier.constrainAs(ref) {

                            top.linkTo(startBar.bottom)
                            bottom.linkTo(endBar.top)
                            height = Dimension.fillToConstraints

                            start.linkTo(startDayRef.start)
                            end.linkTo(endDayRef.end)
                            width = Dimension.fillToConstraints
                        },
                        header = piece.headerText,
                        body = piece.getBodyText(),
                        isSelected = isSelected,
                        baseColor = piece.color,
                        onClick = CallWhen(currentIndexIs = allocatedIndex) {
                            piece.onClick(piece)
                        }
                    )
                }
            }
        }
    }

}