package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.constraintlayout.compose.*
import ca.stefanm.ibus.di.DaggerApplicationComponent
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarEventRef
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.CalendarEventBox
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.datetime.*
import kotlin.math.floor
import kotlin.math.min
import kotlin.time.Instant
import kotlin.uuid.Uuid

//Need to split some model into many things that can be placed into the layout

data class AgendaCalendarEventData(
    val headerText : String,

    //The start instance of the event. Must be before the end.
    //Multi-day events have this updated for when the box should be drawn
    val start : Instant,

    //The end instance of the event. Must be after the start.
    //Multi-day events have this updated for when the box should be drawn
    val end : Instant,

    val color: Color,

    val eventUuid: Uuid? = null,

    val onClick : (event : AgendaCalendarEventData) -> Unit = {},

    //True if we only care about the days and not the time.
    val allDayEvent : Boolean = false,

    val multiDayThisPart : Int = 1,
    val multiDayTotalParts : Int = 1, //TODO actually calculate this by subtracting the LocaleDate day numbers.

    // The event in the PIM bridge this shows; null for events not from it.
    val eventRef : CalendarEventRef? = null,
) {


    private val TAG = "AgendaCalendarEventData"
    private val logger by lazy {
        DaggerApplicationComponent.create().logger()
    }

    val startTime = start.toLocalDateTime(TimeZone.currentSystemDefault())

    private val endTime = end.toLocalDateTime(TimeZone.currentSystemDefault())

    /** Return the local date of the start of the event */
    fun getStartLocalDate() : LocalDate {
        return startTime.date
    }

    fun getEndLocalDate() : LocalDate {
        return endTime.date
    }

    fun getLengthInHours() : Int {
        return start.periodUntil(end, TimeZone.currentSystemDefault()).hours
    }

    fun isAllOnOneDay() : Boolean {
        //You could have an event < 24 hours, but span two days, so don't just use the Period.
        return getStartLocalDate() == getEndLocalDate()
    }

    fun getBodyText() : String {
        val times = "${startTime.emitHourText()} - ${endTime.emitHourText()}"
        return if (multiDayTotalParts > 1) {
            "($multiDayThisPart / $multiDayTotalParts) $times"
        } else {
            times
        }
    }

    private fun LocalDateTime.emitHourText() : String {
        return "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
    }

    fun getStartHour() : Int {
        return startTime.hour
    }

    /**
     * The hour after the last one the event touches: its box ends at that hour's divider.
     * 10:00-10:30 is 11, 09:00-12:00 is 12, and 24 (the end of the day) for a piece ending
     * at 23:59:59 or an event running into the next day.
     */
    fun getEndHour() : Int {
        return lastHourTouched() + 1
    }

    /** The last hour (0-23) of its start day that the event touches. */
    private fun lastHourTouched() : Int {
        if (!isAllOnOneDay()) {
            return 23
        }
        // An end exactly on the hour doesn't touch that hour, unless the event has no length.
        val endsOnTheHour = endTime.time == LocalTime(endTime.hour, 0)
        return if (endsOnTheHour && end > start) endTime.hour - 1 else endTime.hour
    }

    /** The event as one piece per day it's on, each with its number and the number of pieces. */
    fun splitToMultipleEvents() : List<AgendaCalendarEventData> {
        // An event ending at exactly midnight leaves an empty 00:00-00:00 piece on the next day.
        val pieces = splitIntoDays().filter { it.end > it.start }.ifEmpty { listOf(this) }
        return pieces.map { it.copy(multiDayTotalParts = pieces.size) }
    }

    /** One piece per day, numbered from [multiDayThisPart]; the total isn't set. */
    private fun splitIntoDays() : List<AgendaCalendarEventData> {
        //start from the start, and see when we cross a dateline. truncate the event and add it to an accumulator. Repeat
        //for what's left until done
        //TODO

        if (isAllOnOneDay()) {
            return listOf(this)
        }

        if (end < start) {
            logger.w(TAG, "splitToMultipleEvents, end before start")
            return listOf(this)
        }

        //Take the first event, split the rest.
        //We're going to assume the event starts at some point today, and runs over midnight to tomorrow. It might
        //also run for another day too.

        //Take the start, set the time to midnight, then make it to an instant.
        val endOfDayToday = LocalDateTime(startTime.date, LocalTime(hour = 23, minute = 59, second = 59)).toInstant(
            TimeZone.currentSystemDefault())

        if (end > endOfDayToday) {
            // Make the "today" part of the event
            val newEventToday = AgendaCalendarEventData(
                headerText = headerText,
                start = start,
                end = endOfDayToday,
                color = color,
                onClick = onClick,
                eventUuid = eventUuid,
                eventRef = eventRef,
                allDayEvent = allDayEvent,
                multiDayThisPart = multiDayThisPart,
                multiDayTotalParts = multiDayTotalParts
            )
            //Fabricate a new event that begins right after `endofDayToday` and runs until end.

            //The start of the following day (rolls over into the next month and year: #14).
            val newStart = startTime.date.plus(1, DateTimeUnit.DAY)
                .atStartOfDayIn(TimeZone.currentSystemDefault())
            val newEventSplittable = AgendaCalendarEventData(
                headerText = headerText,
                start = newStart,
                end = end,
                color = color,
                onClick = onClick,
                eventUuid = eventUuid,
                eventRef = eventRef,
                allDayEvent = allDayEvent,
                multiDayThisPart = multiDayThisPart + 1,
                multiDayTotalParts = multiDayTotalParts
            )
            return listOf(
                newEventToday,
                *newEventSplittable.splitIntoDays().toTypedArray()
            )
        }

        return listOf(this)
    }

    fun isVisibleOnCalendar(startDayVisible: LocalDate, numberOfDaysVisible: Int) : Boolean {
        //If the event is not visible based on the incoming start date and number of days visible, return false
        if (isAllOnOneDay()) {
            //Assume start and end are on the same day
            return startTime.dayOfYear in (startDayVisible.dayOfYear until startDayVisible.dayOfYear + numberOfDaysVisible)
        } else {
            val startDays = splitToMultipleEvents().map { it.start.toLocalDateTime(TimeZone.currentSystemDefault()).dayOfYear }
            return setOf(*startDays.toTypedArray())
                .intersect(
                    (startDayVisible.dayOfYear until startDayVisible.dayOfYear + numberOfDaysVisible).toSet()
                )
                .isNotEmpty()
        }
    }

    /**
     * The column (0 = [startDay]) of a [numberOfDays]-day agenda that the event is drawn in,
     * or null if it isn't in the view.
     *
     * TODO #15: still the layout's old expression: compares days of the year (wrong across
     *  New Year and for other years) and clamps instead of returning null (an event a day
     *  outside the view gets column 0 or numberOfDays, one past the last). Never null yet.
     */
    fun dayColumn(startDay: LocalDate, numberOfDays: Int) : Int? {
        return (startTime.dayOfYear - startDay.dayOfYear).coerceIn(0..numberOfDays)
    }

    /**
     * The hours (0-23) the event touches: 10:00-10:30 is {10}, 10:30-11:15 is {10, 11},
     * 09:00-12:00 is {9, 10, 11}. Empty for an event over several days (split it first).
     */
    fun getConstituentSlots() : Set<Int> {
        if (!isAllOnOneDay()) {
            return emptySet()
        }
        return (startTime.hour..lastHourTouched()).toSet()
    }
}

//
class SubdivisionCalculator(
    private val logger: Logger,
    private val maxSubdivisionsPerDay : Int,

) {

    private val rawEvents = mutableSetOf<AgendaCalendarEventData>()
    fun contributeEventToCalculation(event: AgendaCalendarEventData) {
        rawEvents.add(event)
    }

    //Maybe keep track of number of subdivision subtractions while calculating and then allocate the subdivisions
    //at the very end.

    private val eventsToSubtractions : MutableMap<AgendaCalendarEventData, Int> = mutableMapOf()

    private val eventsPlaced : MutableMap<AgendaCalendarEventData, IntRange> = mutableMapOf()


    fun calculateAllSubdivisions() : MutableMap<AgendaCalendarEventData, IntRange> {

        val allEventsSplitToSingleDayEvents = rawEvents.map { it.splitToMultipleEvents() }.flatten()

        val eventsByStartDate = allEventsSplitToSingleDayEvents.groupBy(
            keySelector = { it.getStartLocalDate() },
            valueTransform = { it }
        )


        eventsByStartDate.keys.forEach { date ->


            val events = eventsByStartDate[date]!!
            events.forEach { event ->
                eventsToSubtractions[event] = events.count {
                    it.getConstituentSlots().intersect(event.getConstituentSlots()).isNotEmpty()
                } - 1 /* Remove the overlap with our-self */
            }
            //We have the width of each event now, but don't know where to place it.

            events.forEach { event ->
                //If subtractions >= numSubdivisions, set subtractions to zero and just let the events overlap.
                if ((eventsToSubtractions[event] ?: 0) >= maxSubdivisionsPerDay) {
                    eventsToSubtractions[event] = 0
                }
            }

            val slotToWidthAlreadyPlaced : MutableMap<Int, Int> = mutableMapOf()

            events.sortedBy { it.getConstituentSlots().min() }.forEach { event ->

                val maxWidth = maxSubdivisionsPerDay
                val subtractions = eventsToSubtractions[event] ?: 0
                //TODO subtractions means "how many other events would this event ever overlap with?
                //TODO which means the event width should be something like the maxWidth / (subtractions + 1)
                // 1 subtraction -> event Width = 2 = 4/2 = 2
                // 2 subtractions -> event width = 4/3 = 1.33 -> floor -> 1
                // 3 subtractions -> eventWidth = 1
                // 4 subtractions -> eventWidth = maxWidth
                val eventWidth = if (subtractions == maxWidth) {
                    maxWidth
                } else {
                    floor(maxWidth.toFloat() / (subtractions + 1)).toInt()
                }

                //instead of doing by number of events placed, find the max of the eventWidths for each overlap.
                val leftMostSubdivision = event.getConstituentSlots().maxOf { slotToWidthAlreadyPlaced[it] ?: 0 }
                val rightMostSubdivision = eventWidth + leftMostSubdivision

                eventsPlaced[event] = leftMostSubdivision .. rightMostSubdivision
                event.getConstituentSlots().forEach {
                    slotToWidthAlreadyPlaced[it] = (slotToWidthAlreadyPlaced[it] ?: 0).plus(eventWidth)
                }
            }
        }
        return eventsPlaced
    }
}