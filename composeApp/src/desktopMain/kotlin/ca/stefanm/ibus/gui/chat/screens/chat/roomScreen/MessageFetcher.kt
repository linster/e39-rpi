package ca.stefanm.ibus.gui.chat.screens.chat.roomScreen

import ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat.MatrixMediaTransfer
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.flatten
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.client.room.toFlowList
import de.connect2x.trixnity.client.store.TimelineEvent
import de.connect2x.trixnity.client.user
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.EmptyEventContent
import de.connect2x.trixnity.core.model.events.MessageEventContent
import de.connect2x.trixnity.core.model.events.RedactedRoomEventContent
import de.connect2x.trixnity.core.model.events.StateEventContent
import de.connect2x.trixnity.core.model.events.UnknownEventContent
import de.connect2x.trixnity.core.model.events.m.room.ImageInfo
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.crypto.olm.MegolmEncryptionService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant

private const val TIMELINE_DEBOUNCE_MS = 150L
private const val TIMELINE_MAX_EVENTS = 50

internal fun formatDecryptionFailure(error: Throwable?): String = when (error) {
    is TimelineEvent.TimelineEventContentError.DecryptionTimeout ->
        "Unable to decrypt (timed out waiting for room key - verify device)"
    is TimelineEvent.TimelineEventContentError.DecryptionAlgorithmNotSupported ->
        "Unable to decrypt (unsupported algorithm)"
    is TimelineEvent.TimelineEventContentError.DecryptionError -> when (val inner = error.error) {
        is MegolmEncryptionService.DecryptMegolmError.MegolmKeyNotFound ->
            "Unable to decrypt (missing room key - verify device)"
        is MegolmEncryptionService.DecryptMegolmError.MegolmKeyUnknownMessageIndex ->
            "Unable to decrypt (message key index unavailable)"
        is MegolmEncryptionService.DecryptMegolmError.MegolmKeyWithheld ->
            "Unable to decrypt (room key withheld)"
        else -> {
            val detail = inner.message?.takeIf { it.isNotBlank() } ?: inner::class.simpleName ?: "decryption error"
            "Unable to decrypt ($detail)"
        }
    }
    null -> "Unable to decrypt (missing room key - verify device)"
    else -> {
        val detail = error.message?.takeIf { it.isNotBlank() } ?: error::class.simpleName ?: "decryption error"
        "Unable to decrypt ($detail)"
    }
}

internal fun timelineEventToChatMessage(
    timelineEvent: TimelineEvent,
    senderDisplayName: String,
): ChatMessage {
    val event = timelineEvent.event
    val author = MessageAuthor(
        name = senderDisplayName,
        userId = event.sender,
    )
    val metadata = MessageMetadata(
        time = Instant.fromEpochMilliseconds(event.originTimestamp),
        eventId = event.id,
    )

    val contentResult = timelineEvent.content
    if (contentResult == null) {
        return ChatMessage.TextChat(
            contents = "Decrypting...",
            author = author,
            metadata = metadata.copy(isEncrypted = true),
        )
    }

    if (contentResult.isFailure) {
        val error = contentResult.exceptionOrNull()
        if (error is TimelineEvent.TimelineEventContentError.NoContent) {
            return ChatMessage.EmptyMessage(author, metadata)
        }
        return ChatMessage.TextChat(
            contents = formatDecryptionFailure(error),
            author = author,
            metadata = metadata.copy(isEncrypted = true),
        )
    }

    return when (val content = contentResult.getOrNull()) {
        null -> ChatMessage.TextChat(
            contents = "Decrypting...",
            author = author,
            metadata = metadata.copy(isEncrypted = true),
        )

        is RoomMessageEventContent -> {
            when (content) {
                is RoomMessageEventContent.FileBased.Image -> ChatMessage.ImageMessage(
                    text = content.body,
                    image = content.file,
                    imageFileSize = content.info?.size ?: 0L,
                    author = author,
                    metadata = metadata.copy(isEncrypted = content.file != null),
                    url = content.url,
                    fileName = content.fileName,
                    mimeType = content.info?.mimeType,
                )
                is RoomMessageEventContent.FileBased.Video -> ChatMessage.MediaMessage(
                    body = content.body,
                    fileName = content.fileName,
                    mimeType = content.info?.mimeType ?: "video/mp4",
                    fileSize = content.info?.size,
                    encryptedFile = content.file,
                    url = content.url,
                    isVideo = true,
                    author = author,
                    metadata = metadata.copy(isEncrypted = content.file != null),
                )
                is RoomMessageEventContent.FileBased -> {
                    if (content.info is ImageInfo) {
                        ChatMessage.ImageMessage(
                            text = content.body,
                            image = content.file,
                            imageFileSize = content.info?.size ?: 0L,
                            author = author,
                            metadata = metadata.copy(isEncrypted = content.file != null),
                            url = content.url,
                            fileName = content.fileName,
                            mimeType = content.info?.mimeType,
                        )
                    } else {
                        ChatMessage.MediaMessage(
                            body = content.body,
                            fileName = content.fileName,
                            mimeType = content.info?.mimeType,
                            fileSize = content.info?.size,
                            encryptedFile = content.file,
                            url = content.url,
                            isVideo = content.info?.mimeType?.startsWith("video/", ignoreCase = true) == true,
                            author = author,
                            metadata = metadata.copy(isEncrypted = content.file != null),
                        )
                    }
                }
                is RoomMessageEventContent.Location -> {
                    val latLng = MatrixMediaTransfer.parseGeoUriLatLng(content.geoUri)
                    if (latLng != null) {
                        ChatMessage.GeoLocation(
                            latLng = latLng,
                            author = author,
                            metadata = metadata,
                            label = content.body.takeIf { it.isNotBlank() }
                                ?: "%.5f, %.5f".format(latLng.latitude, latLng.longitude),
                        )
                    } else {
                        ChatMessage.TextChat(
                            contents = content.body,
                            author = author,
                            metadata = metadata,
                        )
                    }
                }
                else -> ChatMessage.TextChat(
                    contents = content.body,
                    author = author,
                    metadata = metadata,
                )
            }
        }

        is MessageEventContent,
        is RedactedRoomEventContent,
        is StateEventContent,
        is UnknownEventContent,
        EmptyEventContent -> ChatMessage.EmptyMessage(author, metadata)
    }
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
suspend fun MessageFetcher(
    room: RoomId,
    matrixClient: MatrixClient,
    logger: Logger,
    onNewMessages: (List<ChatMessage>) -> Unit,
) {
    val authorNameCache = ConcurrentHashMap<UserId, String>()

    suspend fun resolveAuthorName(userId: UserId): String {
        authorNameCache[userId]?.let { return it }
        val resolved = matrixClient.user.getById(room, userId).first()?.name ?: userId.full
        authorNameCache[userId] = resolved
        return resolved
    }

    // toFlowList emits incremental lists (1, 2, ..., 50) while walking the timeline backwards;
    // debouncing avoids O(N^2) re-subscriptions and H2 user lookups on room open while still
    // keeping each event's Flow<TimelineEvent> live via flatten() so later decryptions update.
    matrixClient.room.getLastTimelineEvents(room)
        .toFlowList(MutableStateFlow(TIMELINE_MAX_EVENTS))
        .debounce(TIMELINE_DEBOUNCE_MS)
        .mapLatest { timelineEvents ->
            timelineEvents.map { timelineEventFlow ->
                timelineEventFlow.map { timelineEvent ->
                    val displayName = resolveAuthorName(timelineEvent.event.sender)
                    timelineEventToChatMessage(timelineEvent, displayName)
                }
            }
        }
        .flatten()
        .conflate()
        .collect { messages ->
            onNewMessages(messages.asReversed())
        }
}
