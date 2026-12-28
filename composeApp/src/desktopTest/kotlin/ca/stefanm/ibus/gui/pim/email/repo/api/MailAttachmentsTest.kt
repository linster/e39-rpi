@file:OptIn(kotlin.time.ExperimentalTime::class)

package ca.stefanm.ibus.gui.pim.email.repo.api

import ca.stefanm.ibus.gui.pim.email.repo.FakeMailRepository
import ca.stefanm.ibus.gui.pim.email.repo.MailAddress
import ca.stefanm.ibus.gui.pim.email.repo.MailAttachment
import ca.stefanm.ibus.gui.pim.email.repo.MailAttachmentPayload
import ca.stefanm.ibus.gui.pim.email.repo.MailFolderRole
import ca.stefanm.ibus.gui.pim.email.repo.MailRepository
import ca.stefanm.ibus.gui.pim.email.repo.OutgoingMail
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

internal class MailAttachmentsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun fakeMailRepositoryDownloadsSampleAttachmentsAndRoundTripsOutgoingAttachments() = runBlocking {
        val mail = FakeMailRepository()
        val folders = mail.folders().first()
        val inbox = folders.first { it.accountName == "Home" && it.role == MailFolderRole.INBOX }
        val sgi = mail.messages(inbox.id, 50).first().messages.first { it.subject == "Insurance documents" }

        val msg = mail.getMessage(sgi.id, markSeen = false).getOrThrow()
        assertEquals(1, msg.attachments.size)
        assertEquals("policy.pdf", msg.attachments[0].filename)
        assertEquals("application/pdf", msg.attachments[0].mimeType)

        val pdfPayload = mail.getAttachment(sgi.id, 0).getOrThrow()
        assertEquals("policy.pdf", pdfPayload.filename)
        assertTrue(String(pdfPayload.bytes, Charsets.US_ASCII).startsWith("%PDF-1.4"))
        assertTrue(mail.getAttachment(sgi.id, 99).isFailure)

        // Multi-photo sample email in Car club folder
        val club = folders.first { it.accountName == "Home" && it.name == "Car club" }
        val meet = mail.messages(club.id, 50).first().messages.first { it.subject == "Spring meet in Regina" }
        val meetMsg = mail.getMessage(meet.id, markSeen = false).getOrThrow()
        assertEquals(3, meetMsg.attachments.size)
        val pngPayload = mail.getAttachment(meet.id, 0).getOrThrow()
        assertEquals("image/png", pngPayload.mimeType)
        assertEquals(0x89.toByte(), pngPayload.bytes[0])

        // Outgoing attachment round-trip
        val raw = byteArrayOf(1, 2, 3, 4, 5)
        val outId = mail.send(
            OutgoingMail(
                to = listOf(MailAddress("Anna", "anna@example.com")),
                subject = "Attached note",
                text = "See attached.",
                attachments = listOf(MailAttachmentPayload("note.bin", "application/octet-stream", raw)),
            )
        ).getOrThrow()
        val sentMsg = mail.getMessage(outId, markSeen = false).getOrThrow()
        assertTrue(sentMsg.summary.hasAttachments)
        assertEquals(1, sentMsg.attachments.size)
        val fetched = mail.getAttachment(outId, 0).getOrThrow()
        assertArrayEquals(raw, fetched.bytes)

        // Over 25 MiB cap is rejected cleanly
        val huge = mail.send(
            OutgoingMail(
                to = listOf(MailAddress("Anna", "anna@example.com")),
                subject = "Too big",
                text = "",
                attachments = listOf(
                    MailAttachmentPayload(
                        "huge.bin",
                        "application/octet-stream",
                        ByteArray((MailRepository.MAX_TOTAL_ATTACHMENT_BYTES + 1).toInt()),
                    )
                ),
            )
        )
        assertTrue(huge.isFailure)
    }

    @Test
    fun messageReaderRepoMaterializesAndSanitizesAttachmentFiles() = runBlocking {
        val mail = FakeMailRepository()
        val mailbox = MailboxListRepo(mail)
        val reader = MessageReaderRepo(mail, mailbox)

        val inbox = mail.folders().first().first { it.accountName == "Home" && it.role == MailFolderRole.INBOX }
        val sgi = mail.messages(inbox.id, 50).first().messages.first { it.subject == "Insurance documents" }
        val content = reader.open(sgi.id).getOrThrow()
        val att = content.message.attachments.single()

        val cacheDir = tempFolder.newFolder("mail-cache")
        val subject = reader.attachmentActionSubject(sgi.id, att, cacheRoot = cacheDir)
        assertEquals("policy.pdf", subject.displayName)
        assertEquals("application/pdf", subject.mimeTypeHint)

        val file = subject.materializeToFile().getOrThrow()
        assertTrue(file.isFile)
        assertTrue(file.canonicalPath.startsWith(cacheDir.canonicalPath + File.separator))
        assertTrue(file.name.endsWith("policy.pdf"))
        assertTrue(String(file.readBytes(), Charsets.US_ASCII).startsWith("%PDF-1.4"))

        // Filename sanitization blocks path traversal
        assertEquals("passwd", MessageReaderRepo.sanitizeFilename("../../etc/passwd", "fallback"))
        assertEquals("fallback", MessageReaderRepo.sanitizeFilename("...", "fallback"))
        val unsafe = MailAttachment(0, "../../../evil.pdf", "application/pdf", 0L)
        val sanitizedFile = reader.downloadAttachmentToFile(sgi.id, unsafe, cacheRoot = cacheDir).getOrThrow()
        assertTrue(sanitizedFile.canonicalPath.startsWith(cacheDir.canonicalPath + File.separator))
    }
}
