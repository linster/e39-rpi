package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject

/**
 * Live [ImmichClient] backed by JDK `java.net.http.HttpClient` talking to the Immich v2 REST API
 * (`x-api-key` auth, SHA-1 `bulk-upload-check`, multipart `POST /api/assets`, and album assignment)
 * (#232, #233).
 */
@ApplicationScope
class HttpImmichClient @Inject constructor(
    private val settingsRepository: ImmichSettingsRepository,
    private val logger: Logger,
) : ImmichClient {

    companion object {
        const val TAG = "HttpImmichClient"
        const val ALBUM_SEARCH_PAGE_SIZE = 100
        const val DEFAULT_ALBUM_INITIAL_MAX_PAGES = 5
        private val json = Json { ignoreUnknownKeys = true }
        private val ISO_INSTANT_FMT = DateTimeFormatter.ISO_INSTANT
        private val CONNECT_TIMEOUT = Duration.ofSeconds(10)
        private val REQUEST_TIMEOUT = Duration.ofSeconds(60)
        private val STREAM_HEADER_TIMEOUT = Duration.ofSeconds(30)

        /**
         * Parses total entity length from an HTTP `Content-Range` header
         * (e.g. `"bytes 0-0/123456"` -> `123456L`; unknown total `"bytes 0-0/unknown"` -> `null`).
         */
        internal fun parseTotalLengthFromContentRange(contentRange: String?): Long? {
            val slash = contentRange?.lastIndexOf('/') ?: return null
            if (slash < 0 || slash + 1 >= contentRange.length) return null
            return contentRange.substring(slash + 1).trim().toLongOrNull()?.takeIf { it >= 0L }
        }

        /**
         * Pure multipart/form-data builder for Immich `POST /api/assets`, exposed as `internal`
         * so unit tests can verify every field & binary boundary directly.
         */
        internal fun buildMultipartUploadBody(
            boundary: String,
            file: File,
            deviceAssetId: String,
            deviceId: String,
            fileCreatedAt: Instant = Instant.ofEpochMilli(file.lastModified()),
            fileModifiedAt: Instant = Instant.ofEpochMilli(file.lastModified()),
        ): ByteArray {
            val out = ByteArrayOutputStream()
            val crlf = "\r\n"

            fun writeTextPart(name: String, value: String) {
                out.write("--$boundary$crlf".toByteArray(StandardCharsets.UTF_8))
                out.write(
                    "Content-Disposition: form-data; name=\"$name\"$crlf$crlf"
                        .toByteArray(StandardCharsets.UTF_8)
                )
                out.write(value.toByteArray(StandardCharsets.UTF_8))
                out.write(crlf.toByteArray(StandardCharsets.UTF_8))
            }

            writeTextPart("deviceAssetId", deviceAssetId)
            writeTextPart("deviceId", deviceId)
            writeTextPart("fileCreatedAt", ISO_INSTANT_FMT.format(fileCreatedAt.atOffset(ZoneOffset.UTC)))
            writeTextPart("fileModifiedAt", ISO_INSTANT_FMT.format(fileModifiedAt.atOffset(ZoneOffset.UTC)))
            writeTextPart("isFavorite", "false")

            val safeFilename = file.name.replace("\"", "_")
            val contentType = detectContentType(file)
            out.write("--$boundary$crlf".toByteArray(StandardCharsets.UTF_8))
            out.write(
                "Content-Disposition: form-data; name=\"assetData\"; filename=\"$safeFilename\"$crlf"
                    .toByteArray(StandardCharsets.UTF_8)
            )
            out.write("Content-Type: $contentType$crlf$crlf".toByteArray(StandardCharsets.UTF_8))
            out.write(file.readBytes())
            out.write(crlf.toByteArray(StandardCharsets.UTF_8))
            out.write("--$boundary--$crlf".toByteArray(StandardCharsets.UTF_8))
            return out.toByteArray()
        }

        internal fun detectContentType(file: File): String = when (file.extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "dng" -> "image/x-adobe-dng"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            else -> runCatching { Files.probeContentType(file.toPath()) }.getOrNull() ?: "application/octet-stream"
        }
    }

    override val isFake: Boolean = false

    // Use HTTP/1.1 explicitly: JDK HttpClient defaults to HTTP/2 and sends `Upgrade: h2c`
    // on plain http:// URLs, which Node.js/Express (Immich :2283) rejects by closing the socket
    // with 0 bytes ("HTTP/1.1 header parser received no bytes").
    private val http: HttpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(CONNECT_TIMEOUT)
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private fun requireConfigured(override: ImmichSettings? = null): ImmichSettings {
        val s = override ?: settingsRepository.settings.value
        if (s.normalizedServerUrl.isEmpty()) {
            throw ImmichApiException("Immich Server URL is not configured", retryable = false)
        }
        if (s.apiKey.isBlank()) {
            throw ImmichApiException("Immich API key is not configured", retryable = false)
        }
        return s
    }

    private fun requestBuilder(settings: ImmichSettings, apiPath: String): HttpRequest.Builder {
        val uri = try {
            URI.create("${settings.normalizedServerUrl}$apiPath")
        } catch (e: IllegalArgumentException) {
            throw ImmichApiException("Invalid Immich URL: ${settings.normalizedServerUrl}", retryable = false, cause = e)
        }
        return HttpRequest.newBuilder(uri)
            .timeout(REQUEST_TIMEOUT)
            .header("x-api-key", settings.apiKey)
            .header("Accept", "application/json")
    }

    private fun send(request: HttpRequest): HttpResponse<String> {
        val response = try {
            http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: IOException) {
            throw ImmichApiException(
                "Immich server unreachable: ${e.message ?: e::class.simpleName}",
                retryable = true,
                cause = e,
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ImmichApiException("Immich request interrupted", retryable = true, cause = e)
        }

        when (response.statusCode()) {
            in 200..299 -> return response
            401, 403 -> throw ImmichApiException(
                "Immich rejected API key (HTTP ${response.statusCode()})",
                statusCode = response.statusCode(),
                retryable = false,
            )
            in 500..599 -> throw ImmichApiException(
                "Immich server error (HTTP ${response.statusCode()})",
                statusCode = response.statusCode(),
                retryable = true,
            )
            else -> throw ImmichApiException(
                "Immich API error HTTP ${response.statusCode()}: ${response.body().take(180)}",
                statusCode = response.statusCode(),
                retryable = false,
            )
        }
    }

    private fun sendBytes(request: HttpRequest): HttpResponse<ByteArray> {
        val response = try {
            http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        } catch (e: IOException) {
            throw ImmichApiException(
                "Immich server unreachable: ${e.message ?: e::class.simpleName}",
                retryable = true,
                cause = e,
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ImmichApiException("Immich request interrupted", retryable = true, cause = e)
        }

        when (response.statusCode()) {
            in 200..299 -> return response
            401, 403 -> throw ImmichApiException(
                "Immich rejected API key (HTTP ${response.statusCode()})",
                statusCode = response.statusCode(),
                retryable = false,
            )
            in 500..599 -> throw ImmichApiException(
                "Immich server error (HTTP ${response.statusCode()})",
                statusCode = response.statusCode(),
                retryable = true,
            )
            else -> throw ImmichApiException(
                "Immich API error HTTP ${response.statusCode()}",
                statusCode = response.statusCode(),
                retryable = false,
            )
        }
    }

    private fun parseAssetSummary(obj: JsonObject): ImmichAssetSummary? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val exif = runCatching { obj["exifInfo"]?.jsonObject }.getOrNull()
        return ImmichAssetSummary(
            id = id,
            originalFileName = obj["originalFileName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: id,
            type = ImmichAssetType.fromApi(obj["type"]?.jsonPrimitive?.contentOrNull),
            fileCreatedAt = obj["fileCreatedAt"]?.jsonPrimitive?.contentOrNull,
            localDateTime = obj["localDateTime"]?.jsonPrimitive?.contentOrNull,
            isFavorite = obj["isFavorite"]?.jsonPrimitive?.booleanOrNull ?: false,
            duration = obj["duration"]?.jsonPrimitive?.contentOrNull?.takeIf { it != "0:00:00.00000" && it.isNotBlank() },
            city = exif?.get("city")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            country = exif?.get("country")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            latitude = exif?.get("latitude")?.jsonPrimitive?.doubleOrNull,
            longitude = exif?.get("longitude")?.jsonPrimitive?.doubleOrNull,
            width = exif?.get("exifImageWidth")?.jsonPrimitive?.intOrNull,
            height = exif?.get("exifImageHeight")?.jsonPrimitive?.intOrNull,
        )
    }

    override suspend fun ping(settingsOverride: ImmichSettings?): Result<ImmichServerInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = requireConfigured(settingsOverride)
                // Verify server is up via /api/server/ping
                val pingResp = send(requestBuilder(settings, "/api/server/ping").GET().build())
                val pingObj = runCatching { json.parseToJsonElement(pingResp.body()).jsonObject }.getOrNull()
                val res = pingObj?.get("res")?.jsonPrimitive?.contentOrNull
                if (res != "pong") {
                    throw ImmichApiException("Unexpected ping response from Immich", retryable = true)
                }

                // Verify API key is accepted via an authenticated endpoint (/api/server/about).
                val aboutResp = send(requestBuilder(settings, "/api/server/about").GET().build())
                val aboutObj = runCatching { json.parseToJsonElement(aboutResp.body()).jsonObject }.getOrNull()
                val version = aboutObj?.get("version")?.jsonPrimitive?.contentOrNull
                ImmichServerInfo(serverUrl = settings.normalizedServerUrl, version = version)
            }
        }

    override suspend fun checkDuplicates(checksums: List<ImmichAssetChecksum>): Result<Map<String, String>> =
        withContext(Dispatchers.IO) {
            if (checksums.isEmpty()) return@withContext Result.success(emptyMap())
            runCatching {
                val settings = requireConfigured()
                val payload = buildJsonObject {
                    put("assets", buildJsonArray {
                        checksums.forEach { entry ->
                            add(buildJsonObject {
                                put("id", entry.id)
                                put("checksum", entry.checksum)
                            })
                        }
                    })
                }.toString()

                val req = requestBuilder(settings, "/api/assets/bulk-upload-check")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build()
                val resp = send(req)
                val root = json.parseToJsonElement(resp.body()).jsonObject
                val results = root["results"]?.jsonArray.orEmpty()
                buildMap {
                    for (elem in results) {
                        val obj = elem.jsonObject
                        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
                        val action = obj["action"]?.jsonPrimitive?.contentOrNull
                        val reason = obj["reason"]?.jsonPrimitive?.contentOrNull
                        val assetId = obj["assetId"]?.jsonPrimitive?.contentOrNull
                        if (action == "reject" && reason == "duplicate" && !assetId.isNullOrBlank()) {
                            put(id, assetId)
                        }
                    }
                }
            }
        }

    override suspend fun uploadAsset(
        file: File,
        deviceAssetId: String,
    ): Result<ImmichUploadResult> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = requireConfigured()
            if (!file.isFile) {
                throw ImmichApiException("File not found: ${file.absolutePath}", retryable = false)
            }
            val boundary = "----E39Immich${UUID.randomUUID().toString().replace("-", "")}"
            val bodyBytes = buildMultipartUploadBody(
                boundary = boundary,
                file = file,
                deviceAssetId = deviceAssetId,
                deviceId = settings.deviceId.ifBlank { "e39-rpi-photobooth" },
            )
            val req = requestBuilder(settings, "/api/assets")
                .header("Content-Type", "multipart/form-data; boundary=$boundary")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bodyBytes))
                .build()
            val resp = send(req)
            val obj = json.parseToJsonElement(resp.body()).jsonObject
            val assetId = obj["id"]?.jsonPrimitive?.contentOrNull
                ?: throw ImmichApiException("Immich upload response missing asset id", retryable = false)
            val statusStr = obj["status"]?.jsonPrimitive?.contentOrNull?.lowercase()
            val status = if (statusStr == "duplicate") ImmichUploadStatus.DUPLICATE else ImmichUploadStatus.CREATED
            logger.i(TAG, "Immich upload ${file.name} -> $assetId ($status)")
            ImmichUploadResult(assetId = assetId, status = status)
        }
    }

    override suspend fun listAlbums(): Result<List<ImmichAlbumSummary>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = requireConfigured()
                fetchAlbums(settings)
            }
        }

    override suspend fun getAlbum(albumId: String): Result<ImmichAlbumDetail> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = requireConfigured()
                val resp = send(requestBuilder(settings, "/api/albums/$albumId").GET().build())
                val obj = json.parseToJsonElement(resp.body()).jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: albumId
                val name = obj["albumName"]?.jsonPrimitive?.contentOrNull ?: ""
                val description = obj["description"]?.jsonPrimitive?.contentOrNull ?: ""
                val thumbId = obj["albumThumbnailAssetId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val order = obj["order"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it == "asc" || it == "desc" } ?: "desc"
                var assets = obj["assets"]?.jsonArray.orEmpty().mapNotNull { elem ->
                    runCatching { parseAssetSummary(elem.jsonObject) }.getOrNull()
                }
                val assetCount = obj["assetCount"]?.jsonPrimitive?.intOrNull ?: assets.size
                var nextAssetsPage: Int? = null
                // Immich v3 removed the inline `assets` array from GET /api/albums/:id;
                // fetch initial album assets via POST /api/search/metadata with `albumIds`,
                // preserving `nextAssetsPage` so callers (e.g. slideshows) can lazily page the rest (#286).
                if (assets.isEmpty() && assetCount > 0) {
                    val searchRes = fetchAlbumAssetsViaSearch(
                        settings = settings,
                        albumId = id,
                        order = order,
                        pageSize = ALBUM_SEARCH_PAGE_SIZE,
                        maxPages = DEFAULT_ALBUM_INITIAL_MAX_PAGES,
                    )
                    assets = searchRes.assets
                    nextAssetsPage = searchRes.nextPage
                }
                ImmichAlbumDetail(
                    id = id,
                    albumName = name,
                    description = description,
                    assetCount = maxOf(assetCount, assets.size),
                    albumThumbnailAssetId = thumbId ?: assets.firstOrNull()?.id,
                    assets = assets,
                    order = order,
                    nextAssetsPage = nextAssetsPage,
                    assetsPageSize = ALBUM_SEARCH_PAGE_SIZE,
                )
            }
        }

    private data class AlbumSearchResult(
        val assets: List<ImmichAssetSummary>,
        val nextPage: Int?,
    )

    private fun fetchAlbumAssetsViaSearch(
        settings: ImmichSettings,
        albumId: String,
        order: String,
        pageSize: Int = ALBUM_SEARCH_PAGE_SIZE,
        maxPages: Int = DEFAULT_ALBUM_INITIAL_MAX_PAGES,
    ): AlbumSearchResult {
        val collected = mutableListOf<ImmichAssetSummary>()
        var page = 1
        var pagesFetched = 0
        var pendingNextPage: Int? = null
        while (pagesFetched < maxPages) {
            val res = fetchMetadataSearchPage(
                settings = settings,
                page = page,
                pageSize = pageSize,
                order = order,
                albumId = albumId,
            )
            collected += res.assets
            pagesFetched++
            val nextPage = res.nextPage
            if (nextPage == null || nextPage <= page || res.assets.isEmpty()) {
                pendingNextPage = null
                break
            }
            pendingNextPage = nextPage
            page = nextPage
        }
        return AlbumSearchResult(assets = collected, nextPage = pendingNextPage)
    }

    private fun fetchMetadataSearchPage(
        settings: ImmichSettings,
        page: Int,
        pageSize: Int,
        order: String,
        albumId: String? = null,
    ): ImmichAssetPage {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val safeOrder = if (order == "asc" || order == "desc") order else "desc"
        val payload = buildJsonObject {
            if (albumId != null) {
                put("albumIds", buildJsonArray { add(albumId) })
            }
            put("page", safePage)
            put("size", safeSize)
            put("order", safeOrder)
            put("withExif", true)
        }.toString()
        val req = requestBuilder(settings, "/api/search/metadata")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
            .build()
        val resp = send(req)
        val root = json.parseToJsonElement(resp.body()).jsonObject
        val assetsObj = root["assets"]?.jsonObject ?: root
        val items = assetsObj["items"]?.jsonArray.orEmpty().mapNotNull { elem ->
            runCatching { parseAssetSummary(elem.jsonObject) }.getOrNull()
        }
        val nextPage = assetsObj["nextPage"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val total = assetsObj["total"]?.jsonPrimitive?.intOrNull
        return ImmichAssetPage(
            assets = items,
            page = safePage,
            nextPage = nextPage,
            total = total,
        )
    }

    override suspend fun listAlbumAssets(
        albumId: String,
        page: Int,
        pageSize: Int,
        order: String,
    ): Result<ImmichAssetPage> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = requireConfigured()
            fetchMetadataSearchPage(
                settings = settings,
                page = page,
                pageSize = pageSize,
                order = order,
                albumId = albumId,
            )
        }
    }

    override suspend fun listRecentAssets(page: Int, pageSize: Int): Result<ImmichAssetPage> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = requireConfigured()
                fetchMetadataSearchPage(
                    settings = settings,
                    page = page,
                    pageSize = pageSize,
                    order = "desc",
                    albumId = null,
                )
            }
        }

    override suspend fun fetchAssetThumbnail(
        assetId: String,
        size: ImmichThumbnailSize,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = requireConfigured()
            val req = requestBuilder(settings, "/api/assets/$assetId/thumbnail?size=${size.queryValue}")
                .header("Accept", "image/*")
                .GET()
                .build()
            sendBytes(req).body()
        }
    }

    private fun buildVideoRequest(
        settings: ImmichSettings,
        assetId: String,
        endpoint: ImmichVideoEndpoint,
        rangeHeader: String?,
        headOnly: Boolean,
    ): HttpRequest {
        val uri = try {
            URI.create("${settings.normalizedServerUrl}/api/assets/$assetId/${endpoint.apiPathSuffix}")
        } catch (e: IllegalArgumentException) {
            throw ImmichApiException("Invalid Immich URL: ${settings.normalizedServerUrl}", retryable = false, cause = e)
        }
        val builder = HttpRequest.newBuilder(uri)
            .timeout(STREAM_HEADER_TIMEOUT)
            .header("x-api-key", settings.apiKey)
            .header("Accept", "video/*, */*")
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        return if (headOnly) {
            builder.method("HEAD", HttpRequest.BodyPublishers.noBody()).build()
        } else {
            builder.GET().build()
        }
    }

    private sealed interface VideoProbeOutcome {
        data class Ready(val source: ImmichResolvedVideoSource) : VideoProbeOutcome
        data class FallbackEligible(val statusCode: Int) : VideoProbeOutcome
    }

    private fun probeVideoEndpoint(
        settings: ImmichSettings,
        assetId: String,
        endpoint: ImmichVideoEndpoint,
    ): VideoProbeOutcome {
        val req = buildVideoRequest(
            settings = settings,
            assetId = assetId,
            endpoint = endpoint,
            rangeHeader = "bytes=0-0",
            headOnly = false,
        )
        val resp = try {
            http.send(req, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: IOException) {
            throw ImmichApiException(
                "Immich server unreachable: ${e.message ?: e::class.simpleName}",
                retryable = true,
                cause = e,
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ImmichApiException("Immich request interrupted", retryable = true, cause = e)
        }

        val status = resp.statusCode()
        val headers = resp.headers()
        runCatching { resp.body().close() }

        return when (status) {
            206 -> {
                val contentRange = headers.firstValue("content-range").orElse(null)
                val totalLength = parseTotalLengthFromContentRange(contentRange)
                val contentType = headers.firstValue("content-type").orElse("video/mp4")
                VideoProbeOutcome.Ready(
                    ImmichResolvedVideoSource(
                        assetId = assetId,
                        endpoint = endpoint,
                        contentType = contentType,
                        contentLength = totalLength,
                        acceptsRanges = true,
                    )
                )
            }
            200 -> {
                val contentLength = headers.firstValueAsLong("content-length")
                    .let { if (it.isPresent && it.asLong >= 0L) it.asLong else null }
                val acceptsRanges = headers.firstValue("accept-ranges").orElse("")
                    .equals("bytes", ignoreCase = true)
                val contentType = headers.firstValue("content-type").orElse("video/mp4")
                VideoProbeOutcome.Ready(
                    ImmichResolvedVideoSource(
                        assetId = assetId,
                        endpoint = endpoint,
                        contentType = contentType,
                        contentLength = contentLength,
                        acceptsRanges = acceptsRanges,
                    )
                )
            }
            416 -> {
                // Retry once via HEAD without Range in case server rejected bytes=0-0.
                val headReq = buildVideoRequest(settings, assetId, endpoint, rangeHeader = null, headOnly = true)
                val headResp = try {
                    http.send(headReq, HttpResponse.BodyHandlers.discarding())
                } catch (e: IOException) {
                    throw ImmichApiException(
                        "Immich server unreachable: ${e.message ?: e::class.simpleName}",
                        retryable = true,
                        cause = e,
                    )
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw ImmichApiException("Immich request interrupted", retryable = true, cause = e)
                }
                if (headResp.statusCode() in 200..299) {
                    val h = headResp.headers()
                    val len = h.firstValueAsLong("content-length")
                        .let { if (it.isPresent && it.asLong >= 0L) it.asLong else null }
                    val ct = h.firstValue("content-type").orElse("video/mp4")
                    val ranges = h.firstValue("accept-ranges").orElse("").equals("bytes", ignoreCase = true)
                    VideoProbeOutcome.Ready(
                        ImmichResolvedVideoSource(assetId, endpoint, ct, len, ranges)
                    )
                } else {
                    VideoProbeOutcome.FallbackEligible(headResp.statusCode())
                }
            }
            401 -> throw ImmichApiException(
                "Immich rejected API key (HTTP 401)",
                statusCode = 401,
                retryable = false,
            )
            400, 403, 404, 415, 501 -> VideoProbeOutcome.FallbackEligible(status)
            in 500..599 -> throw ImmichApiException(
                "Immich server error (HTTP $status)",
                statusCode = status,
                retryable = true,
            )
            else -> throw ImmichApiException(
                "Immich video error HTTP $status",
                statusCode = status,
                retryable = false,
            )
        }
    }

    override suspend fun resolveVideoStream(assetId: String): Result<ImmichResolvedVideoSource> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = requireConfigured()
                when (val playback = probeVideoEndpoint(settings, assetId, ImmichVideoEndpoint.PLAYBACK)) {
                    is VideoProbeOutcome.Ready -> playback.source
                    is VideoProbeOutcome.FallbackEligible -> {
                        logger.d(
                            TAG,
                            "Immich /video/playback returned HTTP ${playback.statusCode} for $assetId; falling back to /original"
                        )
                        when (val original = probeVideoEndpoint(settings, assetId, ImmichVideoEndpoint.ORIGINAL)) {
                            is VideoProbeOutcome.Ready -> original.source
                            is VideoProbeOutcome.FallbackEligible -> {
                                val msg = when (original.statusCode) {
                                    403 -> if (playback.statusCode == 403) {
                                        "Immich rejected video playback (HTTP 403): API key requires 'asset.view' (and 'asset.download' for original video fallback)"
                                    } else {
                                        "Immich rejected original video fallback (HTTP 403): API key requires 'asset.download' scope in addition to 'asset.view'"
                                    }
                                    404 -> "Video stream not found on Immich server (HTTP 404)"
                                    else -> "Immich video unavailable (HTTP ${original.statusCode})"
                                }
                                throw ImmichApiException(msg, statusCode = original.statusCode, retryable = false)
                            }
                        }
                    }
                }
            }
        }

    override suspend fun openVideoStream(
        assetId: String,
        endpoint: ImmichVideoEndpoint,
        rangeHeader: String?,
        headOnly: Boolean,
    ): Result<ImmichVideoStreamResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = requireConfigured()
            val req = buildVideoRequest(
                settings = settings,
                assetId = assetId,
                endpoint = endpoint,
                rangeHeader = rangeHeader,
                headOnly = headOnly,
            )
            if (headOnly) {
                val resp = try {
                    http.send(req, HttpResponse.BodyHandlers.discarding())
                } catch (e: IOException) {
                    throw ImmichApiException(
                        "Immich server unreachable: ${e.message ?: e::class.simpleName}",
                        retryable = true,
                        cause = e,
                    )
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw ImmichApiException("Immich request interrupted", retryable = true, cause = e)
                }
                val code = resp.statusCode()
                if (code !in setOf(200, 206, 416)) {
                    throw mapVideoStatusException(code, endpoint)
                }
                val h = resp.headers()
                ImmichVideoStreamResponse(
                    statusCode = code,
                    contentType = h.firstValue("content-type").orElse("video/mp4"),
                    contentLength = h.firstValueAsLong("content-length")
                        .let { if (it.isPresent && it.asLong >= 0L) it.asLong else null },
                    contentRange = h.firstValue("content-range").orElse(null),
                    acceptRanges = h.firstValue("accept-ranges").orElse(null),
                    body = null,
                )
            } else {
                val resp = try {
                    http.send(req, HttpResponse.BodyHandlers.ofInputStream())
                } catch (e: IOException) {
                    throw ImmichApiException(
                        "Immich server unreachable: ${e.message ?: e::class.simpleName}",
                        retryable = true,
                        cause = e,
                    )
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw ImmichApiException("Immich request interrupted", retryable = true, cause = e)
                }
                val code = resp.statusCode()
                if (code !in setOf(200, 206, 416)) {
                    runCatching { resp.body().close() }
                    throw mapVideoStatusException(code, endpoint)
                }
                val h = resp.headers()
                ImmichVideoStreamResponse(
                    statusCode = code,
                    contentType = h.firstValue("content-type").orElse("video/mp4"),
                    contentLength = h.firstValueAsLong("content-length")
                        .let { if (it.isPresent && it.asLong >= 0L) it.asLong else null },
                    contentRange = h.firstValue("content-range").orElse(null),
                    acceptRanges = h.firstValue("accept-ranges").orElse(null),
                    body = resp.body(),
                )
            }
        }
    }

    private fun mapVideoStatusException(statusCode: Int, endpoint: ImmichVideoEndpoint): ImmichApiException =
        when (statusCode) {
            401 -> ImmichApiException("Immich rejected API key (HTTP 401)", statusCode = 401, retryable = false)
            403 -> ImmichApiException(
                if (endpoint == ImmichVideoEndpoint.ORIGINAL) {
                    "Immich rejected original video download (HTTP 403): API key requires 'asset.download' scope"
                } else {
                    "Immich rejected video stream (HTTP 403): API key requires 'asset.view' scope"
                },
                statusCode = 403,
                retryable = false,
            )
            in 500..599 -> ImmichApiException(
                "Immich server error (HTTP $statusCode)",
                statusCode = statusCode,
                retryable = true,
            )
            else -> ImmichApiException(
                "Immich video API error HTTP $statusCode",
                statusCode = statusCode,
                retryable = false,
            )
        }

    private fun fetchAlbums(settings: ImmichSettings): List<ImmichAlbumSummary> {
        val listResp = send(requestBuilder(settings, "/api/albums").GET().build())
        val albums = json.parseToJsonElement(listResp.body()).jsonArray
        return albums.mapNotNull { elem ->
            val obj = elem.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = obj["albumName"]?.jsonPrimitive?.contentOrNull ?: ""
            val assetCount = obj["assetCount"]?.jsonPrimitive?.intOrNull ?: 0
            val thumbId = obj["albumThumbnailAssetId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ImmichAlbumSummary(
                id = id,
                albumName = name,
                assetCount = assetCount,
                albumThumbnailAssetId = thumbId,
            )
        }
    }

    override suspend fun ensureAlbumAndAddAssets(albumName: String, assetIds: List<String>): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = requireConfigured()
                val trimmedName = albumName.trim()
                if (trimmedName.isEmpty()) {
                    throw ImmichApiException("Album name is empty", retryable = false)
                }

                // 1. Look up existing album by name.
                var albumId = fetchAlbums(settings)
                    .firstOrNull { it.albumName.equals(trimmedName, ignoreCase = true) }
                    ?.id

                // 2. Create album if missing.
                if (albumId == null) {
                    val createBody = buildJsonObject {
                        put("albumName", trimmedName)
                    }.toString()
                    val createResp = send(
                        requestBuilder(settings, "/api/albums")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(createBody, StandardCharsets.UTF_8))
                            .build()
                    )
                    albumId = json.parseToJsonElement(createResp.body()).jsonObject["id"]?.jsonPrimitive?.contentOrNull
                        ?: throw ImmichApiException("Immich album creation missing id", retryable = false)
                }

                // 3. Add assets to album.
                if (assetIds.isNotEmpty()) {
                    val addBody = buildJsonObject {
                        put("ids", buildJsonArray {
                            assetIds.distinct().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                        })
                    }.toString()
                    send(
                        requestBuilder(settings, "/api/albums/$albumId/assets")
                            .header("Content-Type", "application/json")
                            .PUT(HttpRequest.BodyPublishers.ofString(addBody, StandardCharsets.UTF_8))
                            .build()
                    )
                }

                albumId
            }
        }
}
