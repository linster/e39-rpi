package ca.stefanm.ibus.gui.chat.screens.chat.roomScreen

import ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat.MatrixMediaTransfer
import com.javadocmd.simplelatlng.LatLng
import de.connect2x.trixnity.client.store.TimelineEvent
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.ClientEvent
import de.connect2x.trixnity.core.model.events.RoomEventContent
import de.connect2x.trixnity.core.model.events.m.ReactionEventContent
import de.connect2x.trixnity.core.model.events.m.RelatesTo
import de.connect2x.trixnity.core.model.events.m.room.EncryptedMessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.FileInfo
import de.connect2x.trixnity.core.model.events.m.room.ImageInfo
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.VideoInfo
import de.connect2x.trixnity.core.model.keys.MegolmMessageValue
import de.connect2x.trixnity.crypto.olm.MegolmEncryptionService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFetcherTest {

    private val roomId = RoomId("!room:example.org")
    private val sender = UserId("@alice:example.org")
    private val eventId = EventId("\$evt1")

    private fun makeTimelineEvent(
        content: Result<RoomEventContent>?,
        rawContent: de.connect2x.trixnity.core.model.events.MessageEventContent =
            EncryptedMessageEventContent.MegolmEncryptedMessageEventContent(
                ciphertext = MegolmMessageValue("abc"),
                sessionId = "sess1",
            ),
    ): TimelineEvent = TimelineEvent(
        event = ClientEvent.RoomEvent.MessageEvent(
            content = rawContent,
            id = eventId,
            sender = sender,
            roomId = roomId,
            originTimestamp = 1_700_000_000_000L,
        ),
        content = content,
        previousEventId = null,
        nextEventId = null,
        gap = null,
    )

    @Test
    fun pendingDecryptionShowsDecryptingPlaceholder() {
        val msg = timelineEventToChatMessage(makeTimelineEvent(content = null), "Alice")
        assertTrue(msg is ChatMessage.TextChat)
        val text = msg as ChatMessage.TextChat
        assertEquals("Decrypting...", text.contents)
        assertEquals("Alice", text.author.name)
        assertTrue(text.metadata.isEncrypted)
    }

    @Test
    fun missingMegolmKeyShowsActionableFailureMessage() {
        val err = TimelineEvent.TimelineEventContentError.DecryptionError(
            MegolmEncryptionService.DecryptMegolmError.MegolmKeyNotFound()
        )
        val msg = timelineEventToChatMessage(makeTimelineEvent(content = Result.failure(err)), "Alice")
        assertTrue(msg is ChatMessage.TextChat)
        val text = msg as ChatMessage.TextChat
        assertTrue(text.contents.contains("missing room key", ignoreCase = true))
        assertTrue(text.contents.contains("verify device", ignoreCase = true))
        assertTrue(text.metadata.isEncrypted)
    }

    @Test
    fun decryptionTimeoutShowsTimeoutFailureMessage() {
        val msg = timelineEventToChatMessage(
            makeTimelineEvent(content = Result.failure(TimelineEvent.TimelineEventContentError.DecryptionTimeout)),
            "Alice",
        )
        assertTrue(msg is ChatMessage.TextChat)
        val text = msg as ChatMessage.TextChat
        assertTrue(text.contents.contains("timed out", ignoreCase = true))
        assertTrue(text.metadata.isEncrypted)
    }

    @Test
    fun decryptedTextMessageRendersBody() {
        val body = RoomMessageEventContent.TextBased.Text("Hello CM0!")
        val msg = timelineEventToChatMessage(makeTimelineEvent(content = Result.success(body)), "Alice")
        assertTrue(msg is ChatMessage.TextChat)
        val text = msg as ChatMessage.TextChat
        assertEquals("Hello CM0!", text.contents)
        assertEquals("Alice", text.author.name)
        assertFalse(text.metadata.isEncrypted)
    }

    @Test
    fun reactionEventMapsToEmptyMessage() {
        val reaction = ReactionEventContent(
            relatesTo = RelatesTo.Annotation(eventId = EventId("\$other"), key = "+1")
        )
        val msg = timelineEventToChatMessage(
            makeTimelineEvent(content = Result.success(reaction), rawContent = reaction),
            "Alice",
        )
        assertTrue(msg is ChatMessage.EmptyMessage)
    }

    @Test
    fun imageVideoFileAndLocationMessagesMapToShareableChatMessages() {
        val img = RoomMessageEventContent.FileBased.Image(
            body = "e39.jpg",
            fileName = "e39.jpg",
            info = ImageInfo(mimeType = "image/jpeg", size = 12345L),
            url = "mxc://home/img1",
        )
        val imgMsg = timelineEventToChatMessage(makeTimelineEvent(Result.success(img)), "Alice")
        assertTrue(imgMsg is ChatMessage.ImageMessage)
        imgMsg as ChatMessage.ImageMessage
        assertEquals("e39.jpg", imgMsg.displayName)
        assertEquals("mxc://home/img1", imgMsg.mxcUri)
        assertEquals("image/jpeg", imgMsg.mimeType)

        val vid = RoomMessageEventContent.FileBased.Video(
            body = "drive.mp4",
            fileName = "drive.mp4",
            info = VideoInfo(mimeType = "video/mp4", size = 987654L),
            url = "mxc://home/vid1",
        )
        val vidMsg = timelineEventToChatMessage(makeTimelineEvent(Result.success(vid)), "Alice")
        assertTrue(vidMsg is ChatMessage.MediaMessage)
        vidMsg as ChatMessage.MediaMessage
        assertTrue(vidMsg.isVideo)
        assertEquals("drive.mp4", vidMsg.displayName)
        assertEquals("video/mp4", vidMsg.mimeType)
        assertEquals("mxc://home/vid1", vidMsg.mxcUri)

        val pdf = RoomMessageEventContent.FileBased.File(
            body = "manual.pdf",
            fileName = "manual.pdf",
            info = FileInfo(mimeType = "application/pdf", size = 4096L),
            url = "mxc://home/pdf1",
        )
        val pdfMsg = timelineEventToChatMessage(makeTimelineEvent(Result.success(pdf)), "Alice")
        assertTrue(pdfMsg is ChatMessage.MediaMessage)
        pdfMsg as ChatMessage.MediaMessage
        assertFalse(pdfMsg.isVideo)
        assertEquals("manual.pdf", pdfMsg.displayName)
        assertEquals("application/pdf", pdfMsg.mimeType)

        val loc = RoomMessageEventContent.Location(
            body = "Parliament Hill",
            geoUri = "geo:45.423594,-75.700929;u=10",
        )
        val locMsg = timelineEventToChatMessage(makeTimelineEvent(Result.success(loc)), "Alice")
        assertTrue(locMsg is ChatMessage.GeoLocation)
        locMsg as ChatMessage.GeoLocation
        assertEquals("Parliament Hill", locMsg.label)
        assertEquals(45.423594, locMsg.latLng.latitude, 1e-6)
        assertEquals(-75.700929, locMsg.latLng.longitude, 1e-6)

        val formatted = MatrixMediaTransfer.formatGeoUri(LatLng(45.3189, -75.9156))
        val parsed = MatrixMediaTransfer.parseGeoUriLatLng(formatted)!!
        assertEquals(45.3189, parsed.latitude, 1e-5)
        assertEquals(-75.9156, parsed.longitude, 1e-5)
        assertNull(MatrixMediaTransfer.parseGeoUriLatLng("geo:999.0,-75.0"))
    }
}
