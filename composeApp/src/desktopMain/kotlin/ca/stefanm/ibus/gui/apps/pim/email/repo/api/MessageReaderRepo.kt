package ca.stefanm.ibus.gui.pim.email.repo.api

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.pim.email.repo.MailAttachment
import ca.stefanm.ibus.gui.pim.email.repo.MailFolder
import ca.stefanm.ibus.gui.pim.email.repo.MailFolderRole
import ca.stefanm.ibus.gui.pim.email.repo.MailMessage
import ca.stefanm.ibus.gui.pim.email.repo.MailRepository
import ca.stefanm.ibus.gui.pim.email.repo.MailSummary
import java.io.File
import javax.inject.Inject

/** A message as the reader shows it. */
data class ReaderContent(
    val message: MailMessage,
    /** Label and value: From, To, Cc, Date (empty ones left out). */
    val headers: List<Pair<String, String>>,
    /** "invoice.pdf (182 KB)". */
    val attachments: List<String>,
    /** The folder it's in (null if unknown): what deleting does depends on it. */
    val folder: MailFolder?,
) {
    val summary: MailSummary get() = message.summary
    val subject: String get() = message.summary.subject.ifBlank { "(no subject)" }
    /** Deleting from the trash is for good. */
    val inTrash: Boolean get() = folder?.role == MailFolderRole.TRASH
}

/**
 * Reading one message and what can be done with it from the reader. The
 * actions return the message's new state, so a screen can show it without
 * reloading.
 */
@ApplicationScope
class MessageReaderRepo @Inject constructor(
    private val mail: MailRepository,
    private val mailbox: MailboxListRepo,
) {
    /** Loads it (may download it first) and marks it read. */
    suspend fun open(messageId: String): Result<ReaderContent> = mail.getMessage(messageId, markSeen = true).map { message ->
        ReaderContent(message, headersOf(message), attachmentsOf(message), mailbox.folderOf(message.summary))
    }

    suspend fun setSeen(summary: MailSummary, seen: Boolean): Result<MailSummary> =
        mail.setSeen(listOf(summary.id), seen).map { summary.copy(seen = seen) }

    suspend fun setFlagged(summary: MailSummary, flagged: Boolean): Result<MailSummary> =
        mail.setFlagged(listOf(summary.id), flagged).map { summary.copy(flagged = flagged) }

    suspend fun moveTargets(summary: MailSummary): List<MailFolder> = mailbox.moveTargets(summary)

    suspend fun move(summary: MailSummary, folder: MailFolder): Result<Unit> = mail.move(listOf(summary.id), folder.id)

    /** To the trash; for good if it's there already. */
    suspend fun delete(summary: MailSummary): Result<Unit> = mail.trash(listOf(summary.id))

    /**
     * Downloads [attachment] of [messageId] via `MailService.GetAttachment` into a per-message
     * local cache file (reusing an existing cached copy when size matches) (#242).
     */
    suspend fun downloadAttachmentToFile(
        messageId: String,
        attachment: MailAttachment,
        cacheRoot: File = defaultAttachmentCacheRoot(),
    ): Result<File> = runCatching {
        val safeMsgDir = File(cacheRoot, sanitizePathSegment(messageId, fallback = "msg"))
        safeMsgDir.mkdirs()
        val safeName = sanitizeFilename(attachment.filename, fallback = "attachment-${attachment.index}")
        val target = File(safeMsgDir, "${attachment.index}_$safeName")
        if (target.isFile && attachment.sizeBytes > 0L && target.length() == attachment.sizeBytes) {
            return Result.success(target)
        }
        val payload = mail.getAttachment(messageId, attachment.index).getOrThrow()
        val finalName = sanitizeFilename(
            payload.filename.ifBlank { attachment.filename },
            fallback = "attachment-${attachment.index}",
        )
        val outFile = File(safeMsgDir, "${attachment.index}_$finalName")
        val tmpFile = File(safeMsgDir, ".tmp_${attachment.index}_${System.nanoTime()}")
        tmpFile.writeBytes(payload.bytes)
        if (outFile.exists()) outFile.delete()
        if (!tmpFile.renameTo(outFile)) {
            outFile.writeBytes(payload.bytes)
            tmpFile.delete()
        }
        outFile
    }

    /** Wraps [attachment] of [messageId] as an [ActionSubject.MailAttachmentFile] for `ActionRouter`. */
    fun attachmentActionSubject(
        messageId: String,
        attachment: MailAttachment,
        cacheRoot: File = defaultAttachmentCacheRoot(),
    ): ActionSubject.MailAttachmentFile = ActionSubject.MailAttachmentFile(
        messageId = messageId,
        attachmentIndex = attachment.index,
        displayName = attachment.filename.ifBlank { "(unnamed ${attachment.mimeType})" },
        mimeTypeHint = attachment.mimeType.ifBlank { null },
        sizeBytes = attachment.sizeBytes.takeIf { it > 0L },
        downloadToFile = { _, _ -> downloadAttachmentToFile(messageId, attachment, cacheRoot) },
    )

    /**
     * Builds an [ActionSubject.ImageCollection] for all picture attachments on [message],
     * or `null` if the message has no picture attachments (#242).
     */
    fun imageCollectionSubject(
        message: MailMessage,
        cacheRoot: File = defaultAttachmentCacheRoot(),
    ): ActionSubject.ImageCollection? {
        val images = imageAttachmentsOf(message.attachments)
        if (images.isEmpty()) return null
        val title = message.summary.subject.ifBlank { "Email Pictures" }
        return ActionSubject.ImageCollection(
            title = title,
            subtitle = "From: ${message.summary.from.display}",
            items = images.map { attachmentActionSubject(message.summary.id, it, cacheRoot) },
        )
    }

    companion object {
        private val UNSAFE_SEGMENT = Regex("[^A-Za-z0-9._-]+")
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")

        fun isImageAttachment(attachment: MailAttachment): Boolean {
            if (attachment.mimeType.trim().lowercase().startsWith("image/")) return true
            val ext = attachment.filename.substringAfterLast('.', "").lowercase()
            return ext in IMAGE_EXTENSIONS
        }

        fun imageAttachmentsOf(attachments: List<MailAttachment>): List<MailAttachment> =
            attachments.filter(::isImageAttachment)

        fun defaultAttachmentCacheRoot(): File =
            File(ConfigurationStorage.e39CacheFolder, "mail/attachments")

        internal fun sanitizePathSegment(raw: String, fallback: String): String =
            raw.trim().replace(UNSAFE_SEGMENT, "_").trim('.', '_').ifEmpty { fallback }

        internal fun sanitizeFilename(raw: String, fallback: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
            val cleaned = base.replace(Regex("[\\r\\n\\u0000]"), "").replace(Regex("[^A-Za-z0-9._ -]"), "_")
            return cleaned.trimStart('.').trim().ifEmpty { fallback }
        }

        /** Human-readable attachment label: `"policy.pdf (519 B)"`. */
        fun attachmentLabel(attachment: MailAttachment): String =
            "${attachment.filename.ifBlank { "(unnamed ${attachment.mimeType})" }} (${MailFormat.size(attachment.sizeBytes)})"
        /** The message after [current] in [ids] (a list page), going [forward] (older) or back (newer); null at the ends. */
        fun neighbour(ids: List<String>, current: String, forward: Boolean): String? {
            val i = ids.indexOf(current)
            if (i < 0) return null
            return ids.getOrNull(if (forward) i + 1 else i - 1)
        }

        fun headersOf(message: MailMessage): List<Pair<String, String>> = buildList {
            add("From" to message.summary.from.toString())
            if (message.summary.to.isNotEmpty()) add("To" to MailFormat.addresses(message.summary.to, max = 5))
            if (message.cc.isNotEmpty()) add("Cc" to MailFormat.addresses(message.cc, max = 5))
            add("Date" to MailFormat.fullDate(message.summary.date))
        }

        fun attachmentsOf(message: MailMessage): List<String> =
            message.attachments.map { attachmentLabel(it) }
    }
}
