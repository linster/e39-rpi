package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.LocationSubjectFactory
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowMediaScanner
import ca.stefanm.ibus.gui.apps.immich.ImmichPhotoGridScreen
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.remoteCompose.RcSceneDocument
import ca.stefanm.ibus.gui.menu.widgets.remoteCompose.RcSceneModifier
import ca.stefanm.ibus.gui.menu.widgets.remoteCompose.RcSceneNode
import ca.stefanm.ibus.gui.menu.widgets.remoteCompose.RemoteComposeCardDecoder
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject

/**
 * Outcome of dispatching a RemoteCompose card HostAction through Matrix (#203).
 */
sealed class RemoteCardActionResult {
    data class Dispatched(val summary: String) : RemoteCardActionResult()
    data class OpenDetails(val eventId: EventId, val payload: String?) : RemoteCardActionResult()
    data class OpenedMxcFile(val file: File) : RemoteCardActionResult()
    data class OpenedMapPoint(val request: MapPointRequest) : RemoteCardActionResult()
    data class Failed(val message: String) : RemoteCardActionResult()
}

/**
 * Reusable generic Matrix HostAction dispatcher for RemoteCompose cards (#203).
 *
 * Bridges RemoteCompose `HostNamedActionOperation` callbacks directly onto [MatrixNewsreaderRepository]
 * (Trixnity + H2 outbox + `OkioMediaStore`), making the same renderer usable inside both the
 * standalone Newsreader app and Matrix Chat (`#187`):
 *  - `matrix:react` (payload: emoji key like `"✅"`, `"🔖"`) → `m.reaction` via Trixnity outbox
 *  - `matrix:redact` → `m.room.redaction`
 *  - `matrix:rpc` (payload: JSON `{"op":"...","args":{...}}` or bare op string) → `dev.esquilax.card.rpc`
 *  - `matrix:open_mxc` (payload: `mxc://...` or JSON `{"mxc":"mxc://...","filename":"...","mimeType":"..."}`) →
 *    download via `OkioMediaStore` & delegate to [ActionRouter.dispatch] (`VIEW`) (#236)
 *  - `map:show_poi` (payload: JSON `{"lat":...,"lon":...,"label":...}` or `geo:lat,lon?q=...` URI) →
 *    delegated to [ActionRouter.dispatch] (`VIEW` / `MAP`) (#234, #236)
 *  - `dripfeed:view_more` / `dripfeed:open` → returns [RemoteCardActionResult.OpenDetails]
 *  - Legacy `dripfeed:dismiss` / `dripfeed:bookmark` → mapped to `matrix:react` (`✅` / `🔖`)
 */
@ApplicationScope
class MatrixRemoteCardActionDispatcher @Inject constructor(
    private val repository: MatrixNewsreaderRepository,
    private val actionRouter: ActionRouter,
    private val locationSubjectFactory: LocationSubjectFactory,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
) {
    companion object {
        private const val TAG = "MatrixCardActionDisp"
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Parses a `map:show_poi` payload as either a JSON object (`lat`, `lon`/`lng`, `label`,
         * `subtitle`, `address`) or an RFC 5870 `geo:<lat>,<lon>[;params][?q=<label>]` URI (#234).
         */
        fun parseMapPointPayload(payload: String?): MapPointRequest? {
            val trimmed = payload?.trim().orEmpty()
            if (trimmed.isEmpty()) return null

            if (trimmed.startsWith("geo:", ignoreCase = true)) {
                return parseGeoUri(trimmed)
            }
            if (trimmed.startsWith("{")) {
                val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
                return parseMapPointJsonObject(obj)
            }
            return null
        }

        internal fun parseMapPointJsonObject(obj: JsonObject): MapPointRequest? {
            val lat = obj["lat"]?.jsonPrimitive?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
            val lon = (obj["lon"] ?: obj["lng"])?.jsonPrimitive?.let {
                it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull()
            }
            if ((lat != null) != (lon != null)) return null
            if (lat != null && lon != null && (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0)) {
                return null
            }
            val label = obj["label"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val subtitle = obj["subtitle"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val address = obj["address"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            return MapPointRequest(
                lat = lat,
                lon = lon,
                label = label,
                subtitle = subtitle,
                address = address,
            ).takeIf { it.isValid }
        }

        private fun parseGeoUri(uri: String): MapPointRequest? {
            val body = uri.substring(4)
            val qIdx = body.indexOf('?')
            val coordPartRaw = if (qIdx >= 0) body.substring(0, qIdx) else body
            val queryPart = if (qIdx >= 0) body.substring(qIdx + 1) else ""

            // Strip RFC 5870 optional parameters like ";crs=wgs84;u=10"
            val coordPart = coordPartRaw.substringBefore(';')
            val coords = coordPart.split(',')
            if (coords.size < 2) return null
            val lat = coords[0].trim().toDoubleOrNull() ?: return null
            val lon = coords[1].trim().toDoubleOrNull() ?: return null
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                return null
            }

            val params = queryPart.split('&')
                .filter { it.isNotBlank() }
                .associate { pair ->
                    val eq = pair.indexOf('=')
                    val k = if (eq >= 0) pair.substring(0, eq) else pair
                    val v = if (eq >= 0) pair.substring(eq + 1) else ""
                    k.lowercase() to runCatching { URLDecoder.decode(v, StandardCharsets.UTF_8) }.getOrDefault(v)
                }

            // Standard Android/RFC geo query forms: ?q=Label or ?q=lat,lon(Label)
            val rawQ = params["q"]?.trim()?.takeIf { it.isNotEmpty() }
            val qLabel = rawQ?.let { q ->
                val parenMatch = Regex("""^\s*[-+]?\d+(?:\.\d+)?\s*,\s*[-+]?\d+(?:\.\d+)?\s*\((.+)\)\s*$""").matchEntire(q)
                parenMatch?.groupValues?.get(1)?.trim() ?: q
            }
            val label = params["label"]?.trim()?.takeIf { it.isNotEmpty() } ?: qLabel
            val subtitle = params["subtitle"]?.trim()?.takeIf { it.isNotEmpty() }
            val address = params["address"]?.trim()?.takeIf { it.isNotEmpty() }

            return MapPointRequest(
                lat = lat,
                lon = lon,
                label = label,
                subtitle = subtitle,
                address = address,
            )
        }

        /**
         * Generically extracts the first valid `map:show_poi` / `geo:` [MapPointRequest] declared
         * inside a decoded RemoteCompose [RcSceneDocument] (zero domain-specific logic, #234).
         */
        fun extractMapPointFromScene(scene: RcSceneDocument): MapPointRequest? {
            fun walk(node: RcSceneNode): MapPointRequest? {
                for (mod in node.modifiers) {
                    if (mod is RcSceneModifier.ClickHostAction) {
                        val action = mod.actionName.trim()
                        val parsed = when {
                            action == DripfeedMatrixActions.MAP_SHOW_POI -> parseMapPointPayload(mod.payload)
                            action.startsWith("geo:", ignoreCase = true) -> parseMapPointPayload(action)
                            else -> null
                        }
                        if (parsed != null) return parsed
                    }
                }
                val children = when (node) {
                    is RcSceneNode.Box -> node.children
                    is RcSceneNode.Column -> node.children
                    is RcSceneNode.Row -> node.children
                    is RcSceneNode.Text, is RcSceneNode.Image, is RcSceneNode.Spacer -> emptyList()
                }
                for (child in children) {
                    walk(child)?.let { return it }
                }
                return null
            }
            return walk(scene.root)
        }

        /** Decodes raw `.rc` bytes and extracts any embedded `map:show_poi` / `geo:` action payload. */
        fun extractMapPointFromRcBytes(rcBytes: ByteArray): MapPointRequest? {
            if (rcBytes.isEmpty()) return null
            val scene = runCatching { RemoteComposeCardDecoder.decode(rcBytes) }.getOrNull() ?: return null
            return extractMapPointFromScene(scene)
        }

        internal data class ParsedMxcPayload(
            val mxcUri: String,
            val filename: String?,
            val mimeType: String?,
        )

        internal fun parseMxcPayload(payload: String?): ParsedMxcPayload? {
            val trimmed = payload?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("mxc://")) {
                return ParsedMxcPayload(mxcUri = trimmed, filename = null, mimeType = null)
            }
            if (trimmed.startsWith("{")) {
                val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
                val mxc = (obj["mxc"] ?: obj["uri"] ?: obj["url"])?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.startsWith("mxc://") } ?: return null
                val filename = (obj["filename"] ?: obj["name"])?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.isNotEmpty() }
                val mimeType = (obj["mimeType"] ?: obj["mime_type"])?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.isNotEmpty() }
                return ParsedMxcPayload(mxcUri = mxc, filename = filename, mimeType = mimeType)
            }
            return null
        }

        private fun isImageMxcPayload(parsed: ParsedMxcPayload): Boolean {
            if (parsed.mimeType?.trim()?.lowercase()?.startsWith("image/") == true) return true
            val ext = parsed.filename?.substringAfterLast('.', "")?.lowercase().orEmpty()
            return ext in SlideshowMediaScanner.IMAGE_EXTENSIONS
        }

        /**
         * Generically extracts all image references from a decoded RemoteCompose [RcSceneDocument]:
         * both `matrix:open_mxc` image actions and embedded [RcSceneNode.Image] bitmaps (#255).
         */
        fun extractImagesFromScene(scene: RcSceneDocument): List<ExtractedCardImage> {
            val seenMxc = LinkedHashSet<String>()
            val seenBitmaps = LinkedHashSet<Int>()
            val out = mutableListOf<ExtractedCardImage>()

            fun walk(node: RcSceneNode) {
                for (mod in node.modifiers) {
                    if (mod is RcSceneModifier.ClickHostAction &&
                        mod.actionName.trim() == DripfeedMatrixActions.MATRIX_OPEN_MXC
                    ) {
                        val parsed = parseMxcPayload(mod.payload)
                        if (parsed != null && isImageMxcPayload(parsed) && seenMxc.add(parsed.mxcUri)) {
                            out += ExtractedCardImage.MxcImage(
                                mxcUri = parsed.mxcUri,
                                filename = parsed.filename,
                                mimeType = parsed.mimeType,
                            )
                        }
                    }
                }
                if (node is RcSceneNode.Image && node.imageBytes.isNotEmpty() && seenBitmaps.add(node.bitmapId)) {
                    out += ExtractedCardImage.InlineBitmap(
                        bitmapId = node.bitmapId,
                        bytes = node.imageBytes,
                        label = node.contentDescription?.trim()?.takeIf { it.isNotEmpty() },
                    )
                }
                val children = when (node) {
                    is RcSceneNode.Box -> node.children
                    is RcSceneNode.Column -> node.children
                    is RcSceneNode.Row -> node.children
                    is RcSceneNode.Text, is RcSceneNode.Image, is RcSceneNode.Spacer -> emptyList()
                }
                children.forEach(::walk)
            }
            walk(scene.root)
            return out
        }

        /** Decodes raw `.rc` bytes and extracts all embedded/linked card images (#255). */
        fun extractImagesFromRcBytes(rcBytes: ByteArray): List<ExtractedCardImage> {
            if (rcBytes.isEmpty()) return emptyList()
            val scene = runCatching { RemoteComposeCardDecoder.decode(rcBytes) }.getOrNull() ?: return emptyList()
            return extractImagesFromScene(scene)
        }
    }

    /** Image reference extracted generically from a RemoteCompose card (#255). */
    sealed interface ExtractedCardImage {
        data class MxcImage(
            val mxcUri: String,
            val filename: String?,
            val mimeType: String?,
        ) : ExtractedCardImage

        data class InlineBitmap(
            val bitmapId: Int,
            val bytes: ByteArray,
            val label: String?,
        ) : ExtractedCardImage
    }

    suspend fun dispatch(
        accountId: MatrixAccountId,
        roomId: RoomId,
        eventId: EventId,
        actionName: String,
        payload: String?,
        postNotification: Boolean = true,
        onViewMore: (() -> Unit)? = null,
    ): RemoteCardActionResult {
        val result: RemoteCardActionResult = when (actionName.trim()) {
            DripfeedMatrixActions.MATRIX_REACT -> {
                val key = payload?.trim()?.takeIf { it.isNotEmpty() } ?: DripfeedMatrixActions.REACT_DISMISS
                repository.sendReaction(accountId, roomId, eventId, key).fold(
                    onSuccess = { RemoteCardActionResult.Dispatched("Sent reaction $key") },
                    onFailure = { RemoteCardActionResult.Failed("Reaction $key failed: ${it.message}") },
                )
            }

            DripfeedMatrixActions.DRIPFEED_DISMISS -> {
                repository.sendReaction(accountId, roomId, eventId, DripfeedMatrixActions.REACT_DISMISS).fold(
                    onSuccess = { RemoteCardActionResult.Dispatched("Dismissed article") },
                    onFailure = { RemoteCardActionResult.Failed("Dismiss failed: ${it.message}") },
                )
            }

            DripfeedMatrixActions.DRIPFEED_BOOKMARK -> {
                repository.sendReaction(accountId, roomId, eventId, DripfeedMatrixActions.REACT_BOOKMARK).fold(
                    onSuccess = { RemoteCardActionResult.Dispatched("Saved article") },
                    onFailure = { RemoteCardActionResult.Failed("Save failed: ${it.message}") },
                )
            }

            DripfeedMatrixActions.MATRIX_REDACT -> {
                repository.redactEvent(accountId, roomId, eventId).fold(
                    onSuccess = { RemoteCardActionResult.Dispatched("Redacted event") },
                    onFailure = { RemoteCardActionResult.Failed("Redact failed: ${it.message}") },
                )
            }

            DripfeedMatrixActions.MATRIX_RPC -> {
                val (op, args) = parseRpcPayload(payload)
                if (op == null) {
                    RemoteCardActionResult.Failed("Invalid matrix:rpc payload")
                } else {
                    repository.sendCardRpc(
                        accountId = accountId,
                        roomId = roomId,
                        op = op,
                        targetEventId = eventId,
                        args = args,
                    ).fold(
                        onSuccess = { reqId -> RemoteCardActionResult.Dispatched("Sent RPC '$op' ($reqId)") },
                        onFailure = { RemoteCardActionResult.Failed("RPC '$op' failed: ${it.message}") },
                    )
                }
            }

            DripfeedMatrixActions.MATRIX_OPEN_MXC -> {
                dispatchOpenMxc(accountId, payload)
            }

            DripfeedMatrixActions.MAP_SHOW_POI -> {
                val request = parseMapPointPayload(payload)
                if (request == null) {
                    RemoteCardActionResult.Failed("Invalid map:show_poi payload")
                } else {
                    dispatchMapPoint(request)
                }
            }

            DripfeedMatrixActions.DRIPFEED_VIEW_MORE,
            DripfeedMatrixActions.DRIPFEED_OPEN -> {
                onViewMore?.invoke()
                RemoteCardActionResult.OpenDetails(eventId = eventId, payload = payload)
            }

            else -> {
                val trimmedAction = actionName.trim()
                if (trimmedAction.startsWith("geo:", ignoreCase = true)) {
                    val request = parseMapPointPayload(trimmedAction)
                    if (request != null) {
                        dispatchMapPoint(request)
                    } else {
                        RemoteCardActionResult.Failed("Invalid geo: URI '$trimmedAction'")
                    }
                } else {
                    logger.w(TAG, "Unhandled RemoteCompose HostAction '$actionName' (payload=$payload)")
                    RemoteCardActionResult.Failed("Unknown card action '$actionName'")
                }
            }
        }

        if (postNotification) {
            when (result) {
                is RemoteCardActionResult.Dispatched -> notificationHub.postNotificationBackground(
                    Notification(Notification.NotificationImage.MESSAGE_CIRCLE, "Newsreader", result.summary)
                )
                is RemoteCardActionResult.Failed -> notificationHub.postNotificationBackground(
                    Notification(Notification.NotificationImage.ALERT_TRIANGLE, "Newsreader", result.message)
                )
                is RemoteCardActionResult.OpenDetails,
                is RemoteCardActionResult.OpenedMxcFile,
                is RemoteCardActionResult.OpenedMapPoint -> Unit
            }
        }

        return result
    }

    /**
     * Wraps images extracted from a Dripfeed/Matrix card as an [ActionSubject.ImageCollection]
     * whose items materialize lazily on demand (#255).
     */
    fun buildImageCollectionForArticle(
        article: DripfeedMatrixArticle,
        extracted: List<ExtractedCardImage>,
        cacheDir: File = File(ConfigurationStorage.e39BaseFolder, "matrix/card-image-cache"),
    ): ActionSubject.ImageCollection? {
        if (extracted.isEmpty()) return null
        val safeEvent = article.eventId.full.replace(Regex("[^a-zA-Z0-9._-]+"), "_")
        val items: List<ActionSubject.ActionFile> = extracted.mapIndexed { idx, img ->
            when (img) {
                is ExtractedCardImage.MxcImage -> {
                    val ext = img.filename
                        ?.substringAfterLast('.', "")
                        ?.replace(Regex("[^a-zA-Z0-9]+"), "")
                        ?.takeIf { it.isNotEmpty() }
                        ?: when (img.mimeType?.lowercase()) {
                            "image/png" -> "png"
                            "image/webp" -> "webp"
                            "image/gif" -> "gif"
                            else -> "jpg"
                        }
                    val safeMxc = img.mxcUri.removePrefix("mxc://").replace(Regex("[^a-zA-Z0-9._-]+"), "_")
                    val target = File(cacheDir, "$safeMxc.$ext")
                    ActionSubject.MatrixFile(
                        accountId = article.accountId,
                        mxcUri = img.mxcUri,
                        displayName = img.filename ?: "Image ${idx + 1}.$ext",
                        mimeTypeHint = img.mimeType,
                        downloadToFile = { mxc ->
                            if (target.isFile && target.length() > 0L) {
                                Result.success(target)
                            } else {
                                cacheDir.mkdirs()
                                repository.downloadMxcToFile(article.accountId, mxc, target)
                            }
                        },
                    )
                }

                is ExtractedCardImage.InlineBitmap -> {
                    val ext = ImmichPhotoGridScreen.sniffImageExtension(img.bytes)
                    val target = File(cacheDir, "${safeEvent}_bmp_${img.bitmapId}.$ext")
                    val label = img.label ?: "Image ${idx + 1}.$ext"
                    val mime = when (ext) {
                        "png" -> "image/png"
                        "webp" -> "image/webp"
                        else -> "image/jpeg"
                    }
                    object : ActionSubject.ActionFile {
                        override val displayName: String = label
                        override val mimeTypeHint: String = mime
                        override val sizeBytes: Long = img.bytes.size.toLong()
                        override suspend fun materializeToFile(): Result<File> = runCatching {
                            if (!target.isFile || target.length() != img.bytes.size.toLong()) {
                                cacheDir.mkdirs()
                                target.writeBytes(img.bytes)
                            }
                            target
                        }
                    }
                }
            }
        }
        return ActionSubject.ImageCollection(
            title = article.title.ifBlank { "Card Pictures" },
            subtitle = article.source.ifBlank { null },
            items = items,
        )
    }

    private suspend fun dispatchOpenMxc(accountId: MatrixAccountId, payload: String?): RemoteCardActionResult {
        val parsed = parseMxcPayload(payload) ?: return RemoteCardActionResult.Failed("Invalid mxc:// URI")
        val isExplicitNonPdf = parsed.filename != null || parsed.mimeType != null
        val effectiveMime = parsed.mimeType ?: if (!isExplicitNonPdf) "application/pdf" else null
        val extension = parsed.filename
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.replace(Regex("[^a-zA-Z0-9]+"), "")
            ?.takeIf { it.isNotEmpty() }
            ?: when {
                effectiveMime == "application/pdf" -> "pdf"
                effectiveMime == "image/jpeg" -> "jpg"
                effectiveMime == "image/png" -> "png"
                effectiveMime == "video/mp4" -> "mp4"
                else -> "bin"
            }

        val cacheDir = File(ConfigurationStorage.e39BaseFolder, "matrix/mxc-pdf-cache")
        val safeBase = parsed.mxcUri.removePrefix("mxc://").replace(Regex("[^a-zA-Z0-9._-]+"), "_")
        val targetFile = File(cacheDir, "$safeBase.$extension")
        val displayName = parsed.filename ?: targetFile.name

        var materialized: File? = null
        val subject = ActionSubject.MatrixFile(
            accountId = accountId,
            mxcUri = parsed.mxcUri,
            displayName = displayName,
            mimeTypeHint = effectiveMime,
            downloadToFile = { mxc ->
                val result = if (targetFile.isFile && targetFile.length() > 0L) {
                    Result.success(targetFile)
                } else {
                    repository.downloadMxcToFile(accountId, mxc, targetFile)
                }
                result.onSuccess { materialized = it }
            },
        )

        return when (
            val res = actionRouter.dispatch(
                subject = subject,
                verb = ActionVerb.VIEW,
                postNotification = false,
            )
        ) {
            ActionResult.Handled -> RemoteCardActionResult.OpenedMxcFile(materialized ?: targetFile)
            is ActionResult.Cancelled -> RemoteCardActionResult.Failed(res.reason ?: "Cancelled")
            is ActionResult.Failed -> RemoteCardActionResult.Failed(res.message)
        }
    }

    private suspend fun dispatchMapPoint(request: MapPointRequest): RemoteCardActionResult {
        val subject = request.toLocationSubject(locationSubjectFactory)
            ?: return RemoteCardActionResult.Failed("Invalid map point: missing coordinates and address")
        return when (
            val res = actionRouter.dispatch(
                subject = subject,
                verb = ActionVerb.VIEW,
                recipient = ActionRecipient.MAP,
                postNotification = false,
            )
        ) {
            ActionResult.Handled -> {
                val loc = subject.knownLocation
                val resolved = if (loc != null && !request.hasCoordinates) {
                    request.copy(lat = loc.latitude, lon = loc.longitude)
                } else {
                    request
                }
                RemoteCardActionResult.OpenedMapPoint(resolved)
            }
            is ActionResult.Cancelled -> RemoteCardActionResult.Failed(res.reason ?: "Cancelled")
            is ActionResult.Failed -> RemoteCardActionResult.Failed(res.message)
        }
    }

    /** Delegates to [Companion.parseMapPointPayload] for instance callers and tests. */
    internal fun parseMapPointPayload(payload: String?): MapPointRequest? =
        Companion.parseMapPointPayload(payload)

    internal fun parseRpcPayload(payload: String?): Pair<String?, Map<String, JsonElement>> {
        val trimmed = payload?.trim().orEmpty()
        if (trimmed.isEmpty()) return null to emptyMap()
        if (trimmed.startsWith("{")) {
            val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
                ?: return null to emptyMap()
            val op = obj["op"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val args = (obj["args"] as? JsonObject)?.toMap()
                ?: obj.filterKeys { it != "op" }
            return op to args
        }
        return trimmed to emptyMap()
    }
}
