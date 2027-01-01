package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.di.ApplicationScope
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import javax.inject.Inject

/**
 * In-memory simulated [ImmichClient] for unit tests and headless `uitest` (#232, #233).
 * Tracks uploaded SHA-1 checksums, library assets, and albums, and lets tests simulate offline/401
 * states as well as browse a pre-seeded demo photo & album library.
 */
@ApplicationScope
class FakeImmichClient @Inject constructor(
    private val settingsRepository: ImmichSettingsRepository,
) : ImmichClient {

    override val isFake: Boolean = true

    @Volatile
    var simulatedReachable: Boolean = true

    @Volatile
    var simulatedAuthValid: Boolean = true

    @Volatile
    var simulatedVersion: String = "v1.129.0-fake"

    @Volatile
    var simulatedPlaybackEndpointAvailable: Boolean = true

    @Volatile
    var simulatedOriginalForbidden: Boolean = false

    private data class FakeAlbum(
        val id: String,
        val name: String,
        val description: String = "",
        val assetIds: MutableSet<String> = linkedSetOf(),
    )

    private val idCounter = AtomicInteger(0)
    private val checksumToAssetId = ConcurrentHashMap<String, String>()
    private val albumsByName = ConcurrentHashMap<String, FakeAlbum>()
    private val assetsById = ConcurrentHashMap<String, ImmichAssetSummary>()
    private val assetOrder = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val renderedThumbnails = ConcurrentHashMap<Pair<String, ImmichThumbnailSize>, ByteArray>()
    private val customVideosById = ConcurrentHashMap<String, ByteArray>()
    private val bundledDemoVideoBytes: ByteArray by lazy {
        javaClass.getResourceAsStream("/immich/demo-video.mp4")?.use { it.readBytes() }
            ?: ByteArray(0)
    }
    val uploadedFiles: MutableList<File> = mutableListOf()

    @Volatile
    private var demoSeeded: Boolean = false

    fun reset() {
        simulatedReachable = true
        simulatedAuthValid = true
        simulatedPlaybackEndpointAvailable = true
        simulatedOriginalForbidden = false
        checksumToAssetId.clear()
        albumsByName.clear()
        assetsById.clear()
        assetOrder.clear()
        renderedThumbnails.clear()
        customVideosById.clear()
        uploadedFiles.clear()
        idCounter.set(0)
        demoSeeded = false
    }

    /** Test helper to register synthetic video payload bytes for a given [assetId]. */
    fun registerVideoBytes(assetId: String, bytes: ByteArray) {
        customVideosById[assetId] = bytes
    }

    /**
     * Populates a deterministic demo library (8 synthetic photos across 3 albums) for `useFakeData`
     * HMI previews and headless `uitest`. Idempotent.
     */
    fun ensureDemoLibrarySeeded() {
        if (demoSeeded || assetsById.isNotEmpty()) return
        demoSeeded = true

        val demoAssets = listOf(
            ImmichAssetSummary(
                id = "demo-asset-1",
                originalFileName = "E39_Banff_Overlook.jpg",
                type = ImmichAssetType.IMAGE,
                fileCreatedAt = "2026-08-14T18:22:00Z",
                localDateTime = "2026-08-14T12:22:00",
                isFavorite = true,
                city = "Banff",
                country = "Canada",
                latitude = 51.1784,
                longitude = -115.5708,
                width = 4032,
                height = 3024,
            ),
            ImmichAssetSummary(
                id = "demo-asset-2",
                originalFileName = "Icefields_Parkway.jpg",
                type = ImmichAssetType.IMAGE,
                fileCreatedAt = "2026-08-14T16:05:00Z",
                localDateTime = "2026-08-14T10:05:00",
                city = "Jasper",
                country = "Canada",
                latitude = 52.8737,
                longitude = -118.0814,
                width = 4032,
                height = 3024,
            ),
            ImmichAssetSummary(
                id = "demo-asset-3",
                originalFileName = "Moraine_Lake_Dawn.jpg",
                type = ImmichAssetType.IMAGE,
                fileCreatedAt = "2026-08-13T12:40:00Z",
                localDateTime = "2026-08-13T06:40:00",
                isFavorite = true,
                city = "Lake Louise",
                country = "Canada",
                latitude = 51.3217,
                longitude = -116.1860,
                width = 4032,
                height = 3024,
            ),
            ImmichAssetSummary(
                id = "demo-asset-4",
                originalFileName = "Tunnel_Pass_Clip.mp4",
                type = ImmichAssetType.VIDEO,
                fileCreatedAt = "2026-08-12T20:10:00Z",
                localDateTime = "2026-08-12T14:10:00",
                duration = "0:00:18",
                city = "Golden",
                country = "Canada",
                latitude = 51.2980,
                longitude = -116.9631,
                width = 1920,
                height = 1080,
            ),
            ImmichAssetSummary(
                id = "demo-asset-5",
                originalFileName = "E39_Vanos_Rebuild.jpg",
                type = ImmichAssetType.IMAGE,
                fileCreatedAt = "2026-07-02T19:15:00Z",
                localDateTime = "2026-07-02T15:15:00",
                city = "Waterloo",
                country = "Canada",
                latitude = 43.4643,
                longitude = -80.5204,
                width = 3024,
                height = 4032,
            ),
            ImmichAssetSummary(
                id = "demo-asset-6",
                originalFileName = "Cooling_Refresh.jpg",
                type = ImmichAssetType.IMAGE,
                fileCreatedAt = "2026-06-28T21:00:00Z",
                localDateTime = "2026-06-28T17:00:00",
                city = "Waterloo",
                country = "Canada",
                latitude = 43.4643,
                longitude = -80.5204,
                width = 4032,
                height = 3024,
            ),
            ImmichAssetSummary(
                id = "demo-asset-7",
                originalFileName = "Booth_Sunset_01.jpg",
                type = ImmichAssetType.IMAGE,
                fileCreatedAt = "2026-12-20T22:30:00Z",
                localDateTime = "2026-12-20T17:30:00",
                isFavorite = true,
                city = "Toronto",
                country = "Canada",
                latitude = 43.6532,
                longitude = -79.3832,
                width = 1280,
                height = 720,
            ),
            ImmichAssetSummary(
                id = "demo-asset-8",
                originalFileName = "Booth_Garage_02.jpg",
                type = ImmichAssetType.IMAGE,
                fileCreatedAt = "2026-12-19T23:05:00Z",
                localDateTime = "2026-12-19T18:05:00",
                city = "Toronto",
                country = "Canada",
                width = 1280,
                height = 720,
            ),
        )

        demoAssets.forEach { asset ->
            assetsById[asset.id] = asset
            assetOrder.add(asset.id)
        }

        val demoAlbums = listOf(
            FakeAlbum(
                id = "demo-album-roadtrip",
                name = "Road Trip — Banff",
                description = "Summer mountain drive in the E39",
                assetIds = linkedSetOf("demo-asset-1", "demo-asset-2", "demo-asset-3", "demo-asset-4"),
            ),
            FakeAlbum(
                id = "demo-album-e39",
                name = "E39 Maintenance",
                description = "Garage notes and parts",
                assetIds = linkedSetOf("demo-asset-5", "demo-asset-6"),
            ),
            FakeAlbum(
                id = "demo-album-booth",
                name = "Cardputer Booth",
                description = "Captured from Cardputer Photo Booth",
                assetIds = linkedSetOf("demo-asset-7", "demo-asset-8"),
            ),
        )
        demoAlbums.forEach { album ->
            albumsByName[album.name.lowercase()] = album
        }
    }

    fun albumAssetIds(albumName: String): Set<String> =
        albumsByName[albumName.lowercase()]?.assetIds?.toSet().orEmpty()

    /** Test helper to add synthetic library assets (and optionally assign them to an album). */
    fun addAssets(
        assets: List<ImmichAssetSummary>,
        albumId: String? = null,
        albumName: String? = null,
    ) {
        assets.forEach { asset ->
            if (assetsById.putIfAbsent(asset.id, asset) == null) {
                assetOrder.add(asset.id)
            }
        }
        if (albumName != null) {
            val key = albumName.lowercase()
            val album = albumsByName.computeIfAbsent(key) {
                FakeAlbum(id = albumId ?: "fake-album-${idCounter.incrementAndGet()}", name = albumName)
            }
            album.assetIds.addAll(assets.map { it.id })
        }
    }

    private fun checkConnection(override: ImmichSettings? = null): ImmichSettings {
        val s = override ?: settingsRepository.settings.value
        if (!s.isConfigured) {
            throw ImmichApiException("Immich is not configured", retryable = false)
        }
        if (!simulatedReachable) {
            throw ImmichApiException("Immich server unreachable (simulated offline)", retryable = true)
        }
        if (!simulatedAuthValid) {
            throw ImmichApiException("Immich rejected API key (HTTP 401)", statusCode = 401, retryable = false)
        }
        return s
    }

    override suspend fun ping(settingsOverride: ImmichSettings?): Result<ImmichServerInfo> = runCatching {
        val s = checkConnection(settingsOverride)
        ImmichServerInfo(serverUrl = s.normalizedServerUrl, version = simulatedVersion)
    }

    override suspend fun checkDuplicates(checksums: List<ImmichAssetChecksum>): Result<Map<String, String>> =
        runCatching {
            checkConnection()
            buildMap {
                checksums.forEach { entry ->
                    checksumToAssetId[entry.checksum]?.let { existingId ->
                        put(entry.id, existingId)
                    }
                }
            }
        }

    override suspend fun uploadAsset(
        file: File,
        deviceAssetId: String,
    ): Result<ImmichUploadResult> = runCatching {
        checkConnection()
        if (!file.isFile) {
            throw ImmichApiException("File not found: ${file.absolutePath}", retryable = false)
        }
        val sha1 = ImmichClient.sha1Hex(file)
        val existing = checksumToAssetId[sha1]
        if (existing != null) {
            ImmichUploadResult(assetId = existing, status = ImmichUploadStatus.DUPLICATE)
        } else {
            val newId = "fake-asset-${idCounter.incrementAndGet()}"
            checksumToAssetId[sha1] = newId
            uploadedFiles.add(file)
            val nowIso = Instant.ofEpochMilli(file.lastModified()).toString()
            assetsById[newId] = ImmichAssetSummary(
                id = newId,
                originalFileName = file.name,
                type = if (file.extension.lowercase() in setOf("mp4", "mov", "mkv", "m4v")) {
                    ImmichAssetType.VIDEO
                } else {
                    ImmichAssetType.IMAGE
                },
                fileCreatedAt = nowIso,
                localDateTime = nowIso,
            )
            assetOrder.add(0, newId)
            ImmichUploadResult(assetId = newId, status = ImmichUploadStatus.CREATED)
        }
    }

    override suspend fun listAlbums(): Result<List<ImmichAlbumSummary>> =
        runCatching {
            checkConnection()
            albumsByName.values
                .sortedBy { it.name.lowercase() }
                .map { album ->
                    ImmichAlbumSummary(
                        id = album.id,
                        albumName = album.name,
                        assetCount = album.assetIds.size,
                        albumThumbnailAssetId = album.assetIds.firstOrNull(),
                    )
                }
        }

    override suspend fun getAlbum(albumId: String): Result<ImmichAlbumDetail> =
        runCatching {
            checkConnection()
            val album = albumsByName.values.firstOrNull { it.id == albumId }
                ?: throw ImmichApiException("Album not found: $albumId", statusCode = 404, retryable = false)
            val resolvedAssets = album.assetIds.mapNotNull { id ->
                assetsById[id] ?: ImmichAssetSummary(id = id, originalFileName = "$id.jpg")
            }
            ImmichAlbumDetail(
                id = album.id,
                albumName = album.name,
                description = album.description,
                assetCount = resolvedAssets.size,
                albumThumbnailAssetId = resolvedAssets.firstOrNull()?.id,
                assets = resolvedAssets,
            )
        }

    override suspend fun listAlbumAssets(
        albumId: String,
        page: Int,
        pageSize: Int,
        order: String,
    ): Result<ImmichAssetPage> = runCatching {
        checkConnection()
        val album = albumsByName.values.firstOrNull { it.id == albumId }
            ?: throw ImmichApiException("Album not found: $albumId", statusCode = 404, retryable = false)
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val allAssets = album.assetIds.map { id ->
            assetsById[id] ?: ImmichAssetSummary(id = id, originalFileName = "$id.jpg")
        }
        val start = (safePage - 1) * safeSize
        val slice = if (start >= allAssets.size) {
            emptyList()
        } else {
            allAssets.subList(start, minOf(start + safeSize, allAssets.size))
        }
        val nextPage = if (start + safeSize < allAssets.size) safePage + 1 else null
        ImmichAssetPage(
            assets = slice,
            page = safePage,
            nextPage = nextPage,
            total = allAssets.size,
        )
    }

    override suspend fun listRecentAssets(page: Int, pageSize: Int): Result<ImmichAssetPage> =
        runCatching {
            checkConnection()
            val safePage = page.coerceAtLeast(1)
            val safeSize = pageSize.coerceIn(1, 100)
            val snapshot = synchronized(assetOrder) { assetOrder.toList() }
            val start = (safePage - 1) * safeSize
            val slice = if (start >= snapshot.size) {
                emptyList()
            } else {
                snapshot.subList(start, minOf(start + safeSize, snapshot.size))
                    .mapNotNull { assetsById[it] }
            }
            val nextPage = if (start + safeSize < snapshot.size) safePage + 1 else null
            ImmichAssetPage(
                assets = slice,
                page = safePage,
                nextPage = nextPage,
                total = snapshot.size,
            )
        }

    override suspend fun fetchAssetThumbnail(
        assetId: String,
        size: ImmichThumbnailSize,
    ): Result<ByteArray> = runCatching {
        checkConnection()
        renderedThumbnails.computeIfAbsent(assetId to size) {
            renderSyntheticScenePng(assetId = assetId, size = size)
        }
    }

    private fun videoBytesFor(assetId: String): ByteArray {
        customVideosById[assetId]?.let { return it }
        val asset = assetsById[assetId]
        if (asset != null && asset.type == ImmichAssetType.VIDEO && bundledDemoVideoBytes.isNotEmpty()) {
            return bundledDemoVideoBytes
        }
        if (bundledDemoVideoBytes.isNotEmpty() && assetId.startsWith("demo-")) {
            return bundledDemoVideoBytes
        }
        throw ImmichApiException("Video not found: $assetId", statusCode = 404, retryable = false)
    }

    override suspend fun resolveVideoStream(assetId: String): Result<ImmichResolvedVideoSource> = runCatching {
        checkConnection()
        val bytes = videoBytesFor(assetId)
        val endpoint = if (simulatedPlaybackEndpointAvailable) {
            ImmichVideoEndpoint.PLAYBACK
        } else {
            if (simulatedOriginalForbidden) {
                throw ImmichApiException(
                    "Immich rejected original video fallback (HTTP 403): API key requires 'asset.download' scope in addition to 'asset.view'",
                    statusCode = 403,
                    retryable = false,
                )
            }
            ImmichVideoEndpoint.ORIGINAL
        }
        ImmichResolvedVideoSource(
            assetId = assetId,
            endpoint = endpoint,
            contentType = "video/mp4",
            contentLength = bytes.size.toLong(),
            acceptsRanges = true,
        )
    }

    override suspend fun openVideoStream(
        assetId: String,
        endpoint: ImmichVideoEndpoint,
        rangeHeader: String?,
        headOnly: Boolean,
    ): Result<ImmichVideoStreamResponse> = runCatching {
        checkConnection()
        if (endpoint == ImmichVideoEndpoint.PLAYBACK && !simulatedPlaybackEndpointAvailable) {
            throw ImmichApiException("Playback stream unavailable (HTTP 404)", statusCode = 404, retryable = false)
        }
        if (endpoint == ImmichVideoEndpoint.ORIGINAL && simulatedOriginalForbidden) {
            throw ImmichApiException(
                "Immich rejected original video download (HTTP 403): API key requires 'asset.download' scope",
                statusCode = 403,
                retryable = false,
            )
        }
        val bytes = videoBytesFor(assetId)
        val total = bytes.size.toLong()
        if (rangeHeader.isNullOrBlank()) {
            return@runCatching ImmichVideoStreamResponse(
                statusCode = 200,
                contentType = "video/mp4",
                contentLength = total,
                contentRange = null,
                acceptRanges = "bytes",
                body = if (headOnly) null else java.io.ByteArrayInputStream(bytes),
            )
        }
        val parsed = parseSingleByteRange(rangeHeader, total)
            ?: return@runCatching ImmichVideoStreamResponse(
                statusCode = 416,
                contentType = "video/mp4",
                contentLength = 0L,
                contentRange = "bytes */$total",
                acceptRanges = "bytes",
                body = null,
            )
        val (start, end) = parsed
        val sliceLen = (end - start + 1L).toInt()
        ImmichVideoStreamResponse(
            statusCode = 206,
            contentType = "video/mp4",
            contentLength = sliceLen.toLong(),
            contentRange = "bytes $start-$end/$total",
            acceptRanges = "bytes",
            body = if (headOnly) null else java.io.ByteArrayInputStream(bytes, start.toInt(), sliceLen),
        )
    }

    private fun parseSingleByteRange(header: String, totalLength: Long): Pair<Long, Long>? {
        if (totalLength <= 0L) return null
        val trimmed = header.trim()
        if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
        val spec = trimmed.substring(6).substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val startPart = spec.substring(0, dash).trim()
        val endPart = spec.substring(dash + 1).trim()
        return if (startPart.isEmpty()) {
            val suffix = endPart.toLongOrNull()?.takeIf { it > 0L } ?: return null
            val start = (totalLength - suffix).coerceAtLeast(0L)
            start to (totalLength - 1L)
        } else {
            val start = startPart.toLongOrNull()?.takeIf { it >= 0L } ?: return null
            if (start >= totalLength) return null
            val end = if (endPart.isEmpty()) {
                totalLength - 1L
            } else {
                val parsedEnd = endPart.toLongOrNull() ?: return null
                parsedEnd.coerceAtMost(totalLength - 1L)
            }
            if (end < start) return null
            start to end
        }
    }

    override suspend fun ensureAlbumAndAddAssets(albumName: String, assetIds: List<String>): Result<String> =
        runCatching {
            checkConnection()
            val trimmed = albumName.trim()
            val key = trimmed.lowercase()
            val album = albumsByName.computeIfAbsent(key) {
                FakeAlbum(id = "fake-album-${idCounter.incrementAndGet()}", name = trimmed)
            }
            album.assetIds.addAll(assetIds)
            album.id
        }

    private fun renderSyntheticScenePng(assetId: String, size: ImmichThumbnailSize): ByteArray {
        val (w, h) = when (size) {
            ImmichThumbnailSize.THUMBNAIL -> 160 to 120
            ImmichThumbnailSize.PREVIEW -> 480 to 320
        }
        val hash = assetId.hashCode()
        val palettes = listOf(
            Triple(Color(0x16, 0x3D, 0x6B), Color(0x4E, 0x9A, 0xD4), Color(0xF5, 0xB8, 0x41)),
            Triple(Color(0x1D, 0x2F, 0x4F), Color(0x74, 0x5C, 0x97), Color(0xF0, 0x8A, 0x5D)),
            Triple(Color(0x0F, 0x4C, 0x5C), Color(0x5F, 0xA8, 0xD3), Color(0xEE, 0xE2, 0xDF)),
            Triple(Color(0x2B, 0x2D, 0x42), Color(0x8D, 0x99, 0xAE), Color(0xEF, 0x23, 0x3C)),
            Triple(Color(0x1B, 0x43, 0x32), Color(0x52, 0xB7, 0x88), Color(0xD8, 0xF3, 0xDC)),
            Triple(Color(0x3D, 0x1E, 0x6D), Color(0x88, 0x74, 0xA3), Color(0xF6, 0xC6, 0x67)),
            Triple(Color(0x4A, 0x1C, 0x40), Color(0xC8, 0x4B, 0x31), Color(0xEC, 0xDB, 0xBA)),
            Triple(Color(0x10, 0x2A, 0x43), Color(0x33, 0x65, 0x8A), Color(0x86, 0xBB, 0xD8)),
        )
        val (skyTop, skyBot, accent) = palettes[(hash and 0x7FFFFFFF) % palettes.size]

        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            // Sky gradient
            g.paint = GradientPaint(0f, 0f, skyTop, 0f, h * 0.72f, skyBot)
            g.fillRect(0, 0, w, h)

            // Sun / moon disc
            val sunX = (w * (0.2f + ((hash and 0xFF) % 60) / 100f)).toInt()
            val sunY = (h * 0.28f).toInt()
            val sunR = (minOf(w, h) * 0.12f).toInt().coerceAtLeast(8)
            g.color = accent
            g.fillOval(sunX - sunR, sunY - sunR, sunR * 2, sunR * 2)

            // Distant mountain ridge
            val peak1 = (w * (0.25f + ((hash ushr 4) and 0xF) / 40f)).toInt()
            val peak2 = (w * (0.68f - ((hash ushr 8) and 0xF) / 50f)).toInt()
            g.color = Color(
                (skyTop.red * 0.65f).toInt(),
                (skyTop.green * 0.65f).toInt(),
                (skyTop.blue * 0.65f).toInt(),
            )
            g.fillPolygon(
                intArrayOf(0, peak1, (w * 0.55f).toInt(), peak2, w, w, 0),
                intArrayOf((h * 0.72f).toInt(), (h * 0.36f).toInt(), (h * 0.62f).toInt(), (h * 0.42f).toInt(), (h * 0.68f).toInt(), h, h),
                7,
            )

            // Foreground road / reflection band
            g.color = Color(0x14, 0x1A, 0x24)
            g.fillRect(0, (h * 0.74f).toInt(), w, h)
            g.color = accent
            g.fillRect((w * 0.48f).toInt(), (h * 0.80f).toInt(), (w * 0.04f).toInt().coerceAtLeast(3), (h * 0.12f).toInt())
        } finally {
            g.dispose()
        }

        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }
}
