package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.gui.apps.actionRouter.MapPointRequest
import ca.stefanm.ibus.gui.chat.service.DripfeedAwareRoomMessageSerializer
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.Base64

/**
 * Pure JSON parser/builder for `nix-dripfeed`'s Matrix-native events (`linster/nix-dripfeed#14`):
 *  - `m.room.message` extensions: `dev.esquilax.dripfeed.article` + `dev.esquilax.dripfeed.remote_card` (v2 & v1)
 *  - `dev.esquilax.card.rpc` outgoing requests
 *  - `dev.esquilax.card.rpc_result` incoming replies (`reader`, `comments`, `pdf`, `poll`)
 */
object DripfeedMatrixEventParser {

    fun parseArticleMessage(
        raw: JsonObject,
        accountId: MatrixAccountId,
        roomId: RoomId,
        roomName: String,
        eventId: EventId,
        originTimestampMs: Long,
    ): DripfeedMatrixArticle? {
        val articleExt = raw[DripfeedAwareRoomMessageSerializer.ARTICLE_EXTENSION_KEY] as? JsonObject
        val cardExt = raw[DripfeedAwareRoomMessageSerializer.REMOTE_CARD_EXTENSION_KEY] as? JsonObject
        if (articleExt == null && cardExt == null) return null

        val plainBody = raw["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val parsedBody = parsePlainBodyFallback(plainBody)

        val articleId = articleExt?.get("article_id")?.jsonPrimitive?.longOrNull ?: 0L
        val feedId = articleExt?.get("feed_id")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val source = articleExt?.get("source")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: parsedBody.source
            ?: roomName
        val canonicalUrl = articleExt?.get("canonical_url")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: parsedBody.url
            ?: ""
        val publishedAtMs = articleExt?.get("published_at_ms")?.jsonPrimitive?.longOrNull
        val hasHnComments = articleExt?.get("has_hn_comments")?.jsonPrimitive?.booleanOrNull ?: false
        val pdfMode = DripfeedPdfMode.fromWireName(articleExt?.get("pdf_mode")?.jsonPrimitive?.contentOrNull)
        val pdfMxcUri = articleExt?.get("pdf_mxc_uri")?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("mxc://") }

        val defaultProfile = DripfeedCardDisplayProfile.fromWireName(
            cardExt?.get("default_profile")?.jsonPrimitive?.contentOrNull
                ?: cardExt?.get("profile")?.jsonPrimitive?.contentOrNull
        ) ?: DripfeedCardDisplayProfile.E39_400X234

        val actions = (cardExt?.get("actions")?.jsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: emptyList()

        val profilesMap = linkedMapOf<DripfeedCardDisplayProfile, DripfeedRemoteCardPayload>()

        // v2 multi-profile map: dev.esquilax.dripfeed.remote_card.profiles
        val profilesObj = cardExt?.get("profiles") as? JsonObject
        if (profilesObj != null) {
            for ((profileKey, elem) in profilesObj) {
                val profile = DripfeedCardDisplayProfile.fromWireName(profileKey) ?: continue
                val pObj = elem as? JsonObject ?: continue
                val payload = decodeCardPayload(profile, pObj) ?: continue
                profilesMap[profile] = payload
            }
        }

        // v1 backwards-compatible top-level payload_b64 fallback
        if (profilesMap.isEmpty() && cardExt != null) {
            val single = decodeCardPayload(defaultProfile, cardExt)
            if (single != null) {
                profilesMap[defaultProfile] = single
            }
        }

        val mapPoint = extractMapPointMetadata(raw, articleExt, cardExt)

        return DripfeedMatrixArticle(
            accountId = accountId,
            roomId = roomId,
            roomName = roomName,
            eventId = eventId,
            originTimestampMs = originTimestampMs,
            articleId = articleId,
            feedId = feedId,
            source = source,
            title = parsedBody.title.ifBlank { "(Untitled article)" },
            summary = parsedBody.summary,
            canonicalUrl = canonicalUrl,
            publishedAtMs = publishedAtMs,
            hasHnComments = hasHnComments,
            pdfMode = pdfMode,
            pdfMxcUri = pdfMxcUri,
            defaultProfile = defaultProfile,
            actions = actions,
            remoteCardProfiles = profilesMap,
            mapPoint = mapPoint,
        )
    }

    /**
     * Extracts optional generic geographic metadata from a Matrix card message (`location` JSON
     * object, RFC 5870 `geo_uri`, or direct `lat`+`lon` fields) with zero domain-specific logic (#234).
     */
    private fun extractMapPointMetadata(
        raw: JsonObject,
        articleExt: JsonObject?,
        cardExt: JsonObject?,
    ): MapPointRequest? {
        val sources = listOfNotNull(articleExt, cardExt, raw)
        for (src in sources) {
            (src["location"] as? JsonObject)?.let { locObj ->
                MatrixRemoteCardActionDispatcher.parseMapPointJsonObject(locObj)?.let { return it }
            }
            src["geo_uri"]?.jsonPrimitive?.contentOrNull?.let { uri ->
                MatrixRemoteCardActionDispatcher.parseMapPointPayload(uri)?.let { return it }
            }
            if (src["lat"] != null && (src["lon"] != null || src["lng"] != null)) {
                MatrixRemoteCardActionDispatcher.parseMapPointJsonObject(src)?.let { return it }
            }
        }
        return null
    }

    fun parseRpcResult(
        raw: JsonObject,
        eventId: EventId,
        originTimestampMs: Long,
    ): DripfeedRpcResult? {
        val requestId = raw["request_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val op = raw["op"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        val ok = raw["ok"]?.jsonPrimitive?.booleanOrNull ?: false
        val targetEventId = (raw["m.relates_to"] as? JsonObject)
            ?.get("event_id")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?.let(::EventId)
        val articleId = raw["article_id"]?.jsonPrimitive?.longOrNull
        val error = raw["error"]?.jsonPrimitive?.contentOrNull

        val reader = (raw["reader"] as? JsonObject)?.let(::parseReaderContent)
        val comments = (raw["comments"] as? JsonObject)?.let(::parseCommentThread)
        val pollSummary = (raw["poll_summary"] as? JsonObject)?.let(::parsePollSummary)

        val pdfMxcUri = raw["pdf_mxc_uri"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("mxc://") }
        val pdfFilename = raw["filename"]?.jsonPrimitive?.contentOrNull
        val pdfLayout = raw["layout"]?.jsonPrimitive?.contentOrNull
        val pdfIncludesComments = raw["include_comments"]?.jsonPrimitive?.booleanOrNull ?: false
        val pdfCached = raw["cached"]?.jsonPrimitive?.booleanOrNull ?: false

        return DripfeedRpcResult(
            eventId = eventId,
            requestId = requestId,
            op = op,
            ok = ok,
            targetEventId = targetEventId,
            articleId = articleId,
            error = error,
            reader = reader,
            comments = comments,
            pdfMxcUri = pdfMxcUri,
            pdfFilename = pdfFilename,
            pdfLayout = pdfLayout,
            pdfIncludesComments = pdfIncludesComments,
            pdfCached = pdfCached,
            pollSummary = pollSummary,
            originTimestampMs = originTimestampMs,
        )
    }

    fun buildRpcContent(
        requestId: String,
        op: String,
        targetEventId: EventId? = null,
        args: Map<String, JsonElement> = emptyMap(),
    ): JsonObject = buildJsonObject {
        put("request_id", requestId)
        put("op", op)
        if (args.isNotEmpty()) {
            put(
                "args",
                buildJsonObject {
                    for ((k, v) in args) put(k, v)
                },
            )
        }
        if (targetEventId != null) {
            put(
                "m.relates_to",
                buildJsonObject {
                    put("rel_type", "m.reference")
                    put("event_id", targetEventId.full)
                },
            )
        }
    }

    private fun decodeCardPayload(
        profile: DripfeedCardDisplayProfile,
        obj: JsonObject,
    ): DripfeedRemoteCardPayload? {
        val b64 = obj["payload_b64"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val mxc = obj["payload_mxc_uri"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("mxc://") }
        val bytes = b64?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: ByteArray(0)
        if (bytes.isEmpty() && mxc == null) return null
        val w = obj["width_px"]?.jsonPrimitive?.intOrNull ?: profile.widthPx
        val h = obj["height_px"]?.jsonPrimitive?.intOrNull ?: profile.heightPx
        val sz = obj["size_bytes"]?.jsonPrimitive?.intOrNull ?: bytes.size
        return DripfeedRemoteCardPayload(
            profile = profile,
            widthPx = w,
            heightPx = h,
            sizeBytes = sz,
            payloadB64 = b64.orEmpty(),
            bytes = bytes,
            payloadMxcUri = mxc,
        )
    }

    private fun parseReaderContent(obj: JsonObject): DripfeedReaderContent = DripfeedReaderContent(
        articleId = obj["articleId"]?.jsonPrimitive?.longOrNull ?: 0L,
        title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        byline = obj["byline"]?.jsonPrimitive?.contentOrNull,
        siteName = obj["siteName"]?.jsonPrimitive?.contentOrNull,
        sourceUrl = obj["sourceUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        excerpt = obj["excerpt"]?.jsonPrimitive?.contentOrNull,
        paragraphs = obj["paragraphs"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        wordCount = obj["wordCount"]?.jsonPrimitive?.intOrNull ?: 0,
        fetchedAtEpochMs = obj["fetchedAtEpochMs"]?.jsonPrimitive?.longOrNull ?: 0L,
    )

    private fun parseCommentThread(obj: JsonObject): DripfeedCommentThread = DripfeedCommentThread(
        source = obj["source"]?.jsonPrimitive?.contentOrNull ?: "Hacker News",
        found = obj["found"]?.jsonPrimitive?.booleanOrNull ?: false,
        itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull,
        itemUrl = obj["itemUrl"]?.jsonPrimitive?.contentOrNull,
        title = obj["title"]?.jsonPrimitive?.contentOrNull,
        author = obj["author"]?.jsonPrimitive?.contentOrNull,
        points = obj["points"]?.jsonPrimitive?.intOrNull,
        totalComments = obj["totalComments"]?.jsonPrimitive?.intOrNull ?: 0,
        comments = obj["comments"]?.jsonArray?.mapNotNull { (it as? JsonObject)?.let(::parseCommentNode) }.orEmpty(),
    )

    private fun parseCommentNode(obj: JsonObject): DripfeedCommentNode = DripfeedCommentNode(
        id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        author = obj["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        createdAtEpochMs = obj["createdAtEpochMs"]?.jsonPrimitive?.longOrNull,
        depth = obj["depth"]?.jsonPrimitive?.intOrNull ?: 0,
        children = obj["children"]?.jsonArray?.mapNotNull { (it as? JsonObject)?.let(::parseCommentNode) }.orEmpty(),
    )

    private fun parsePollSummary(obj: JsonObject): DripfeedPollSummary = DripfeedPollSummary(
        feedsPolled = obj["feedsPolled"]?.jsonPrimitive?.intOrNull ?: 0,
        newArticlesPosted = obj["newArticlesPosted"]?.jsonPrimitive?.intOrNull ?: 0,
        duplicatesSkipped = obj["duplicatesSkipped"]?.jsonPrimitive?.intOrNull ?: 0,
        seededSilently = obj["seededSilently"]?.jsonPrimitive?.intOrNull ?: 0,
        fuzzySuppressed = obj["fuzzySuppressed"]?.jsonPrimitive?.intOrNull ?: 0,
        errors = obj["errors"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
    )

    private data class ParsedPlainBody(
        val source: String?,
        val title: String,
        val summary: String,
        val url: String?,
    )

    /**
     * `MatrixMessageFormatter.formatArticleMessage` formats `body` as:
     * `[Source] Headline\nSummary...\nhttps://canonical-url`
     */
    private fun parsePlainBodyFallback(body: String): ParsedPlainBody {
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return ParsedPlainBody(null, "", "", null)

        val firstLine = lines.first()
        val (source, title) = if (firstLine.startsWith("[") && firstLine.contains("] ")) {
            val end = firstLine.indexOf("] ")
            firstLine.substring(1, end).trim() to firstLine.substring(end + 2).trim()
        } else {
            null to firstLine
        }

        val lastLine = lines.lastOrNull()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val summaryLines = lines.drop(1).let { rest ->
            if (lastLine != null && rest.isNotEmpty() && rest.last() == lastLine) rest.dropLast(1) else rest
        }
        return ParsedPlainBody(
            source = source,
            title = title,
            summary = summaryLines.joinToString("\n"),
            url = lastLine,
        )
    }
}
