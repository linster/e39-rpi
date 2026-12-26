package ca.stefanm.ibus.gui.chat.screens.chat.roomScreen

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.StateObject
import androidx.compose.runtime.snapshots.StateRecord
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.ChatRoomScreen
import com.javadocmd.simplelatlng.LatLng
import kotlin.time.Instant
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.m.room.EncryptedFile
import java.io.File


//All these are also a StateObject so that compose can update when they are in a list
data class MessageAuthor(val name : String? = null, val userId: UserId) : StateObject {
    val backingList = mutableStateListOf(name, userId.full)
    override val firstStateRecord: StateRecord
        get() = backingList.firstStateRecord

    override fun prependStateRecord(value: StateRecord) {
        backingList.prependStateRecord(value)
    }
}
data class MessageMetadata(
    val time : Instant,
    val eventId : EventId,
    val isEncrypted : Boolean = false
) : StateObject {
    val backingList = mutableStateListOf(time.toEpochMilliseconds().toString(), eventId.full, isEncrypted)
    override val firstStateRecord: StateRecord
        get() = backingList.firstStateRecord

    override fun prependStateRecord(value: StateRecord) {
        backingList.prependStateRecord(value)
    }
}

sealed class ChatMessage(
    val author : MessageAuthor,
    val metadata: MessageMetadata
) : StateObject{
    class EmptyMessage(author: MessageAuthor, metadata: MessageMetadata) : ChatMessage(author, metadata), StateObject {
        val backingList = mutableStateListOf(author, metadata)
        override val firstStateRecord: StateRecord
            get() = backingList.firstStateRecord

        override fun prependStateRecord(value: StateRecord) {
            backingList.prependStateRecord(value)
        }
    }
    class TextChat(
        val contents : String,
        author: MessageAuthor,
        metadata: MessageMetadata
    ) : ChatMessage(author, metadata) , StateObject {
        val backingList = mutableStateListOf(contents, author, metadata)
        override val firstStateRecord: StateRecord
            get() = backingList.firstStateRecord

        override fun prependStateRecord(value: StateRecord) {
            backingList.prependStateRecord(value)
        }
    }

    class ImageMessage(
        val text : String,
        val image : EncryptedFile?,
        val imageFileSize : Long?,
        author: MessageAuthor,
        metadata: MessageMetadata,
        val url : String? = null,
        val fileName : String? = null,
        val mimeType : String? = null,
    ) : ChatMessage(author, metadata), StateObject {
        val displayName: String
            get() = fileName?.takeIf { it.isNotBlank() } ?: text.takeIf { it.isNotBlank() } ?: "image.jpg"

        val mxcUri: String
            get() = image?.url ?: url.orEmpty()

        val backingList = mutableStateListOf(text, image?.url ?: url, author, metadata)
        override val firstStateRecord: StateRecord
            get() = backingList.firstStateRecord

        override fun prependStateRecord(value: StateRecord) {
            backingList.prependStateRecord(value)
        }
    }

    class MediaMessage(
        val body: String,
        val fileName: String?,
        val mimeType: String?,
        val fileSize: Long?,
        val encryptedFile: EncryptedFile?,
        val url: String?,
        val isVideo: Boolean,
        author: MessageAuthor,
        metadata: MessageMetadata,
    ) : ChatMessage(author, metadata), StateObject {
        val displayName: String
            get() = fileName?.takeIf { it.isNotBlank() }
                ?: body.takeIf { it.isNotBlank() }
                ?: if (isVideo) "video.mp4" else "attachment"

        val mxcUri: String
            get() = encryptedFile?.url ?: url.orEmpty()

        val backingList = mutableStateListOf(body, encryptedFile?.url ?: url, author, metadata)
        override val firstStateRecord: StateRecord
            get() = backingList.firstStateRecord

        override fun prependStateRecord(value: StateRecord) {
            backingList.prependStateRecord(value)
        }
    }

    class PollMessage(
        val question : String,
        val pollItems : List<PollItem>,
        author: MessageAuthor,
        metadata: MessageMetadata
    ) : ChatMessage(author, metadata), StateObject {
        data class PollItem(
            val title : String,
            val votes : Int
        ) : StateObject {
            val backingList = mutableStateListOf(toString())
            override val firstStateRecord: StateRecord
            get() = backingList.firstStateRecord

            override fun prependStateRecord(value: StateRecord) {
                backingList.prependStateRecord(value)
            }
        }

        val backingList = mutableStateListOf(question, *pollItems.toTypedArray())
        override val firstStateRecord: StateRecord
            get() = backingList.firstStateRecord

        override fun prependStateRecord(value: StateRecord) {
            backingList.prependStateRecord(value)
        }
    }

    class GeoLocation(
        val latLng: LatLng,
        author: MessageAuthor,
        metadata: MessageMetadata,
        val label: String = "%.5f, %.5f".format(latLng.latitude, latLng.longitude),
    ) : ChatMessage(author, metadata), StateObject {
        val backingList = mutableStateListOf(latLng.toString(), label, author, metadata)
        override val firstStateRecord: StateRecord
            get() = backingList.firstStateRecord

        override fun prependStateRecord(value: StateRecord) {
            backingList.prependStateRecord(value)
        }
    }
}