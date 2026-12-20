package ca.stefanm.ibus.gui.chat.service

import de.connect2x.trixnity.core.model.events.MessageEventContent
import de.connect2x.trixnity.core.model.events.m.Mentions
import de.connect2x.trixnity.core.model.events.m.RelatesTo
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.core.serialization.events.EventContentSerializerMappings
import de.connect2x.trixnity.core.serialization.events.MessageEventContentSerializerMapping
import de.connect2x.trixnity.core.serialization.events.default
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Typed [MessageEventContent] for outgoing `dev.esquilax.card.rpc` events (#202) so Trixnity's
 * H2 outbox (`ExposedRoomOutboxMessageRepository`) can persist and retry card RPC requests offline.
 */
data class DripfeedCardRpcEventContent(
    val raw: JsonObject,
    override val relatesTo: RelatesTo? = null,
    override val mentions: Mentions? = null,
    override val externalUrl: String? = null,
) : MessageEventContent {
    override fun copyWith(relatesTo: RelatesTo?): MessageEventContent = copy(relatesTo = relatesTo)

    object Serializer : KSerializer<DripfeedCardRpcEventContent> {
        override val descriptor: SerialDescriptor = JsonObject.serializer().descriptor

        override fun deserialize(decoder: Decoder): DripfeedCardRpcEventContent {
            require(decoder is JsonDecoder) { "DripfeedCardRpcEventContent.Serializer requires JsonDecoder" }
            val obj = decoder.decodeJsonElement().jsonObject
            return DripfeedCardRpcEventContent(raw = obj)
        }

        override fun serialize(encoder: Encoder, value: DripfeedCardRpcEventContent) {
            require(encoder is JsonEncoder) { "DripfeedCardRpcEventContent.Serializer requires JsonEncoder" }
            encoder.encodeJsonElement(value.raw)
        }
    }
}

/**
 * Custom `m.room.message` serializer for Trixnity (#202) that preserves Dripfeed's custom
 * top-level extension objects (`dev.esquilax.dripfeed.article`, `dev.esquilax.dripfeed.remote_card`)
 * losslessly inside [RoomMessageEventContent.Unknown.raw] across sync and H2 persistence.
 *
 * - Normal Matrix chat messages (without `dev.esquilax.dripfeed.*` keys) delegate straight to
 *   [RoomMessageEventContent.Serializer] untouched.
 * - Dripfeed `m.notice` events still implement [RoomMessageEventContent] with their plain-text
 *   [RoomMessageEventContent.body] intact, so Matrix Chat renders them cleanly while Newsreader
 *   reads the full v2 multi-profile RemoteCompose card & `pdf_mxc_uri` metadata from `raw`.
 */
object DripfeedAwareRoomMessageSerializer : KSerializer<RoomMessageEventContent> {

    const val ARTICLE_EXTENSION_KEY = "dev.esquilax.dripfeed.article"
    const val REMOTE_CARD_EXTENSION_KEY = "dev.esquilax.dripfeed.remote_card"
    const val RPC_EVENT_TYPE = "dev.esquilax.card.rpc"

    override val descriptor: SerialDescriptor = RoomMessageEventContent.Serializer.descriptor

    override fun deserialize(decoder: Decoder): RoomMessageEventContent {
        require(decoder is JsonDecoder) { "DripfeedAwareRoomMessageSerializer requires JsonDecoder" }
        val jsonObj: JsonObject = decoder.decodeJsonElement().jsonObject
        val hasDripfeedExt = ARTICLE_EXTENSION_KEY in jsonObj || REMOTE_CARD_EXTENSION_KEY in jsonObj
        if (!hasDripfeedExt) {
            return decoder.json.decodeFromJsonElement(RoomMessageEventContent.Serializer, jsonObj)
        }

        val msgType = jsonObj["msgtype"]?.jsonPrimitive?.contentOrNull ?: "m.notice"
        val body = jsonObj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val format = jsonObj["format"]?.jsonPrimitive?.contentOrNull
        val formattedBody = jsonObj["formatted_body"]?.jsonPrimitive?.contentOrNull
        val relatesTo = jsonObj["m.relates_to"]?.let {
            runCatching { decoder.json.decodeFromJsonElement(RelatesTo.serializer(), it) }.getOrNull()
        }
        val mentions = jsonObj["m.mentions"]?.let {
            runCatching { decoder.json.decodeFromJsonElement(Mentions.serializer(), it) }.getOrNull()
        }
        val externalUrl = jsonObj["external_url"]?.jsonPrimitive?.contentOrNull

        return RoomMessageEventContent.Unknown(
            type = msgType,
            body = body,
            raw = jsonObj,
            format = format,
            formattedBody = formattedBody,
            relatesTo = relatesTo,
            mentions = mentions,
            externalUrl = externalUrl,
        )
    }

    override fun serialize(encoder: Encoder, value: RoomMessageEventContent) {
        if (value is RoomMessageEventContent.Unknown && encoder is JsonEncoder) {
            encoder.encodeJsonElement(value.raw)
            return
        }
        RoomMessageEventContent.Serializer.serialize(encoder, value)
    }
}

/**
 * Koin module registering [DripfeedAwareRoomMessageSerializer] for `m.room.message` and
 * [DripfeedCardRpcEventContent.Serializer] for `dev.esquilax.card.rpc` while keeping every
 * other default Trixnity mapping intact.
 */
fun createDripfeedEventSerializerModule(): Module = module {
    single<EventContentSerializerMappings> {
        val base = EventContentSerializerMappings.default
        val updatedMessages = base.message
            .filterNot { it.type == "m.room.message" || it.type == DripfeedAwareRoomMessageSerializer.RPC_EVENT_TYPE }
            .toSet() +
            MessageEventContentSerializerMapping(
                type = "m.room.message",
                kClass = RoomMessageEventContent::class,
                serializer = DripfeedAwareRoomMessageSerializer,
            ) +
            MessageEventContentSerializerMapping(
                type = DripfeedAwareRoomMessageSerializer.RPC_EVENT_TYPE,
                kClass = DripfeedCardRpcEventContent::class,
                serializer = DripfeedCardRpcEventContent.Serializer,
            )
        object : EventContentSerializerMappings by base {
            override val message: Set<MessageEventContentSerializerMapping> = updatedMessages
        }
    }
}
