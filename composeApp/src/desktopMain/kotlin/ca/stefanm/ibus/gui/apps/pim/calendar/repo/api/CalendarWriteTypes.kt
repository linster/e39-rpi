package ca.stefanm.ibus.gui.pim.calendar.repo.api

import androidx.compose.ui.graphics.Color
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** When an event happens, for creating or changing it. */
sealed interface EventTimes {
    /** [start] before [end]; stored in [zone] (repeats keep their local time across DST there). */
    data class Timed(
        val start: Instant,
        val end: Instant,
        val zone: TimeZone = TimeZone.currentSystemDefault(),
    ) : EventTimes

    /** Whole days, [startDate] up to (not including) [endDateExclusive]. */
    data class AllDay(val startDate: LocalDate, val endDateExclusive: LocalDate) : EventTimes
}

/** Which part of a repeating event a change or deletion is for. */
enum class EventScope {
    /** Only the occurrence shown (an exception in the iCalendar sense). */
    THIS_OCCURRENCE,
    /** The whole series (or the event, if it doesn't repeat). */
    WHOLE_SERIES,
}

/** A calendar the HMI can show and (unless [readOnly]) write to. */
data class CalendarInfo(
    val id: String,
    val name: String,
    val accountName: String,
    val color: Color,
    val readOnly: Boolean,
    val hasEvents: Boolean,
    val hasTodos: Boolean,
    /** True when the calendar's backing store supports inline binary ATTACH parts (CalDAV / iCal). */
    val supportsAttachments: Boolean = false,
) {
    /** True when the HMI can attach local files to events in this calendar (#243). */
    val canAcceptAttachments: Boolean get() = hasEvents && !readOnly && supportsAttachments
}

/** Shared size limits matching `e39-rpi-pim`'s `CalendarService` attachment validation (#243). */
object CalendarAttachmentLimits {
    const val MAX_SINGLE_ATTACHMENT_BYTES: Long = 5L * 1024L * 1024L
    const val MAX_TOTAL_ATTACHMENT_BYTES: Long = 10L * 1024L * 1024L
}

/** Lightweight metadata for one attachment on a calendar event (bytes fetched via `GetEventAttachment`). */
data class EventAttachmentInfo(
    val index: Int,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isInline: Boolean,
    val uri: String = "",
)

/** Local file queued to be uploaded as an inline binary calendar attachment on save (#243). */
data class PendingCalendarAttachment(
    val file: java.io.File,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

/** Raw inline binary attachment bytes sent to `CreateEvent` / `UpdateEvent`. */
data class OutgoingEventAttachment(
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OutgoingEventAttachment) return false
        return filename == other.filename && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/** Raw bytes returned by `CalendarService.GetEventAttachment`. */
data class DownloadedEventAttachment(
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DownloadedEventAttachment) return false
        return filename == other.filename && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/** A to-do from the PIM bridge. IDs and [revision] are the bridge's (opaque). */
data class TodoItem(
    val id: String,
    val calendarId: String,
    /** Sent back with changes; the bridge refuses them if the to-do changed meanwhile. */
    val revision: Long,
    val summary: String,
    val description: String,
    /** Due at a time, or on a day ([dueDate]), or neither. */
    val due: Instant?,
    val dueDate: LocalDate?,
    val completed: Boolean,
    val completedAt: Instant?,
    /** 0 = none, 1 = highest .. 9 = lowest. */
    val priority: Int,
    val percentComplete: Int,
    val color: Color,
    val readOnly: Boolean,
    val recurring: Boolean,
)
