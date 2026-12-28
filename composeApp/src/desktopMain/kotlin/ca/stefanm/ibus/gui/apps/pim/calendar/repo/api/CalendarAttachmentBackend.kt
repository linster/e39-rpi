package ca.stefanm.ibus.gui.pim.calendar.repo.api

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaCalendarEventData
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Capability-gated calendar attachment operations shared between [ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository],
 * `CalendarAttachFileActionHandler`, and `CalendarEventEditScreen` (#243).
 */
interface CalendarAttachmentBackend {
    /** Latest cached calendar list (updated whenever calendars are fetched or change notices arrive). */
    val cachedCalendars: StateFlow<List<CalendarInfo>>

    /**
     * Synchronous capability check for `ActionHandler.canHandle()`: true only when at least one
     * cached writable calendar supports inline binary attachments (e.g. CalDAV / local `.ics`,
     * never Google Calendar or read-only calendars).
     */
    fun hasWritableAttachmentCalendar(): Boolean

    /** Returns whether the specific [calendarId] is writable and supports attachments. */
    fun calendarSupportsAttachments(calendarId: String): Boolean

    /** Fetches fresh calendars from the bridge and updates [cachedCalendars]. */
    suspend fun calendars(): Result<List<CalendarInfo>>

    /** First writable calendar with `supportsAttachments == true`. */
    suspend fun defaultAttachmentCalendar(): Result<CalendarInfo>

    /** Upcoming event occurrences in writable attachment-capable calendars over the next [horizonDays]. */
    suspend fun upcomingAttachmentEvents(horizonDays: Int = 30): Result<List<AgendaCalendarEventData>>

    /** Fetches lightweight attachment metadata for [ref] via `GetEvent`. */
    suspend fun getEventAttachments(ref: CalendarEventRef): Result<List<EventAttachmentInfo>>

    /** Downloads one inline binary attachment to a local cache file under `e39CacheFolder/calendar/attachments`. */
    suspend fun downloadEventAttachmentToFile(
        ref: CalendarEventRef,
        attachment: EventAttachmentInfo,
        cacheRoot: File = defaultAttachmentCacheRoot(),
    ): Result<File>

    /** Appends [file] as an inline binary attachment onto an existing event via `UpdateEvent`. */
    suspend fun addAttachmentToEvent(
        ref: CalendarEventRef,
        scope: EventScope = EventScope.THIS_OCCURRENCE,
        file: File,
        displayName: String,
        mimeTypeHint: String? = null,
    ): Result<AgendaCalendarEventData>

    companion object {
        fun defaultAttachmentCacheRoot(): File =
            File(ConfigurationStorage.e39CacheFolder, "calendar/attachments")

        fun isImageAttachment(attachment: EventAttachmentInfo): Boolean {
            if (!attachment.isInline) return false
            if (attachment.mimeType.trim().lowercase().startsWith("image/")) return true
            return MimeTools.mimeTypeForFileName(attachment.filename)?.startsWith("image/") == true
        }

        fun attachmentActionSubject(
            backend: CalendarAttachmentBackend,
            ref: CalendarEventRef,
            attachment: EventAttachmentInfo,
            cacheRoot: File = defaultAttachmentCacheRoot(),
        ): ActionSubject.CalendarAttachmentFile = ActionSubject.CalendarAttachmentFile(
            eventId = ref.eventId,
            recurrenceId = ref.recurrenceId,
            attachmentIndex = attachment.index,
            displayName = attachment.filename.ifBlank { "(unnamed ${attachment.mimeType})" },
            mimeTypeHint = attachment.mimeType.ifBlank { null },
            sizeBytes = attachment.sizeBytes.takeIf { it > 0L },
            downloadToFile = { _, _, _ -> backend.downloadEventAttachmentToFile(ref, attachment, cacheRoot) },
        )

        /**
         * Builds an [ActionSubject.ImageCollection] for all inline image attachments on an event
         * (plus any unsaved local image [pendingAdditions]), or `null` when fewer than 1 image exists.
         */
        fun imageCollectionForEvent(
            backend: CalendarAttachmentBackend,
            eventTitle: String,
            ref: CalendarEventRef?,
            existing: List<EventAttachmentInfo>,
            pendingAdditions: List<PendingCalendarAttachment> = emptyList(),
            cacheRoot: File = defaultAttachmentCacheRoot(),
        ): ActionSubject.ImageCollection? {
            val items = buildList<ActionSubject.ActionFile> {
                if (ref != null) {
                    existing.filter(::isImageAttachment).forEach { att ->
                        add(attachmentActionSubject(backend, ref, att, cacheRoot))
                    }
                }
                pendingAdditions.forEach { pending ->
                    val isImg = pending.mimeType.trim().lowercase().startsWith("image/") ||
                        MimeTools.mimeTypeForFileName(pending.displayName)?.startsWith("image/") == true
                    if (isImg) {
                        add(
                            ActionSubject.FileManagerFile(
                                file = pending.file,
                                allowModify = false,
                                explicitMimeTypeHint = pending.mimeType,
                            )
                        )
                    }
                }
            }
            if (items.isEmpty()) return null
            return ActionSubject.ImageCollection(
                title = eventTitle.ifBlank { "Event Pictures" },
                subtitle = "Calendar Event",
                items = items,
            )
        }

        fun readLocalAttachment(
            file: File,
            displayName: String = file.name,
            mimeTypeHint: String? = null,
        ): Result<PendingCalendarAttachment> = runCatching {
            require(file.isFile && file.canRead()) { "File is not readable: ${file.name}" }
            val size = file.length()
            require(size > 0L) { "File is empty: ${file.name}" }
            require(size <= CalendarAttachmentLimits.MAX_SINGLE_ATTACHMENT_BYTES) {
                "File exceeds 5 MB calendar attachment limit"
            }
            val cleanName = displayName.trim().ifBlank { file.name }
            val mime = mimeTypeHint?.trim()?.takeIf { it.isNotEmpty() }
                ?: MimeTools.mimeTypeForFileName(cleanName)
                ?: "application/octet-stream"
            PendingCalendarAttachment(
                file = file,
                displayName = cleanName,
                mimeType = mime,
                sizeBytes = size,
            )
        }

        fun toOutgoingAttachment(pending: PendingCalendarAttachment): Result<OutgoingEventAttachment> = runCatching {
            require(pending.file.isFile && pending.file.canRead()) {
                "Attachment file is no longer readable: ${pending.displayName}"
            }
            val bytes = pending.file.readBytes()
            require(bytes.size.toLong() <= CalendarAttachmentLimits.MAX_SINGLE_ATTACHMENT_BYTES) {
                "${pending.displayName} exceeds 5 MB calendar attachment limit"
            }
            OutgoingEventAttachment(
                filename = pending.displayName,
                mimeType = pending.mimeType,
                bytes = bytes,
            )
        }
    }
}
