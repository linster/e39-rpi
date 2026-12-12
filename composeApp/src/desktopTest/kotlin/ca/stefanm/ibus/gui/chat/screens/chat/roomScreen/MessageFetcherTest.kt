package ca.stefanm.ibus.gui.chat.screens.chat.roomScreen

import de.connect2x.trixnity.client.store.TimelineEvent
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.ClientEvent
import de.connect2x.trixnity.core.model.events.RoomEventContent
import de.connect2x.trixnity.core.model.events.m.ReactionEventContent
import de.connect2x.trixnity.core.model.events.m.RelatesTo
import de.connect2x.trixnity.core.model.events.m.room.EncryptedMessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.core.model.keys.MegolmMessageValue
import de.connect2x.trixnity.crypto.olm.MegolmEncryptionService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
