package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import com.javadocmd.simplelatlng.LatLng
import java.io.Closeable
import java.io.InputStream

/** Shared Immich connection & Photo Booth upload settings (#232, #233). */
data class ImmichSettings(
    val serverUrl: String = "",
    val apiKey: String = "",
    val deviceId: String = "e39-rpi-photobooth",
    val autoUploadPhotoBooth: Boolean = false,
    val defaultAlbumName: String = "",
) {
    val normalizedServerUrl: String
        get() = serverUrl.trim().trimEnd('/')

    val isConfigured: Boolean
        get() = normalizedServerUrl.isNotEmpty() && apiKey.isNotBlank()

    val maskedApiKey: String
        get() {
            val trimmed = apiKey.trim()
            return when {
                trimmed.isEmpty() -> "Not set"
                trimmed.length <= 4 -> "••••"
                else -> "••••${trimmed.takeLast(4)}"
            }
        }
}

/** Response summary from Immich server connectivity check (`GET /api/server/ping` & `/about`). */
data class ImmichServerInfo(
    val serverUrl: String,
    val version: String?,
)

/** Summary of an Immich album returned by `GET /api/albums` (#232). */
data class ImmichAlbumSummary(
    val id: String,
    val albumName: String,
    val assetCount: Int = 0,
    val albumThumbnailAssetId: String? = null,
)

enum class ImmichAssetType {
    IMAGE,
    VIDEO,
    AUDIO,
    OTHER,
    ;

    companion object {
        fun fromApi(raw: String?): ImmichAssetType = when (raw?.uppercase()) {
            "IMAGE" -> IMAGE
            "VIDEO" -> VIDEO
            "AUDIO" -> AUDIO
            else -> OTHER
        }
    }
}

/** Thumbnail resolution requested from `GET /api/assets/{id}/thumbnail?size=...`. */
enum class ImmichThumbnailSize(val queryValue: String) {
    THUMBNAIL("thumbnail"),
    PREVIEW("preview"),
}

/** Lightweight metadata for an Immich photo/video asset used in grid, album, and detail viewers. */
data class ImmichAssetSummary(
    val id: String,
    val originalFileName: String,
    val type: ImmichAssetType = ImmichAssetType.IMAGE,
    val fileCreatedAt: String? = null,
    val localDateTime: String? = null,
    val isFavorite: Boolean = false,
    val duration: String? = null,
    val city: String? = null,
    val country: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val width: Int? = null,
    val height: Int? = null,
) {
    /** Validated EXIF GPS position, or `null` when missing/invalid/Null Island `(0, 0)`. */
    val location: LatLng?
        get() {
            val lat = latitude ?: return null
            val lon = longitude ?: return null
            if (!lat.isFinite() || !lon.isFinite()) return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            if (lat == 0.0 && lon == 0.0) return null
            return LatLng(lat, lon)
        }
    /** Compact `YYYY-MM-DD` date label extracted from `localDateTime` or `fileCreatedAt`. */
    val displayDate: String?
        get() = (localDateTime ?: fileCreatedAt)
            ?.takeIf { it.length >= 10 }
            ?.substring(0, 10)

    val locationLabel: String?
        get() = listOfNotNull(
            city?.takeIf { it.isNotBlank() },
            country?.takeIf { it.isNotBlank() },
        ).joinToString(", ").ifEmpty { null }

    /**
     * Compact human-readable video duration (e.g. `"0:00:18.42000"` -> `"0:18"`,
     * `"0:01:23.00000"` -> `"1:23"`, `"1:02:05.00000"` -> `"1:02:05"`), or `null` if absent.
     */
    val formattedDuration: String?
        get() {
            val raw = duration?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val withoutFraction = raw.substringBefore('.')
            val parts = withoutFraction.split(':')
            if (parts.size == 3) {
                val hours = parts[0].toIntOrNull()
                val minutes = parts[1].toIntOrNull()
                val seconds = parts[2].toIntOrNull()
                if (hours != null && minutes != null && seconds != null) {
                    if (hours == 0 && minutes == 0 && seconds == 0) return null
                    return if (hours > 0) {
                        "%d:%02d:%02d".format(hours, minutes, seconds)
                    } else {
                        "%d:%02d".format(minutes, seconds)
                    }
                }
            } else if (parts.size == 2) {
                val minutes = parts[0].toIntOrNull()
                val seconds = parts[1].toIntOrNull()
                if (minutes != null && seconds != null) {
                    if (minutes == 0 && seconds == 0) return null
                    return "%d:%02d".format(minutes, seconds)
                }
            }
            return withoutFraction
        }
}

/** Which Immich API video endpoint backs a resolved video stream (#285). */
enum class ImmichVideoEndpoint(val apiPathSuffix: String) {
    /** Transcoded playback stream (`GET /api/assets/{id}/video/playback`, requires `asset.view`). */
    PLAYBACK("video/playback"),
    /** Original uploaded video file (`GET /api/assets/{id}/original`, requires `asset.download`). */
    ORIGINAL("original"),
}

/**
 * Resolved upstream Immich video stream metadata returned by [ImmichClient.resolveVideoStream]
 * after probing `/video/playback` with automatic fallback to `/original` (#285).
 */
data class ImmichResolvedVideoSource(
    val assetId: String,
    val endpoint: ImmichVideoEndpoint,
    val contentType: String = "video/mp4",
    val contentLength: Long? = null,
    val acceptsRanges: Boolean = true,
)

/**
 * One open HTTP byte-stream response (full 200 or partial 206) returned by
 * [ImmichClient.openVideoStream]. Owned and closed by the caller (e.g. [ImmichVideoLoopbackProxy]).
 */
data class ImmichVideoStreamResponse(
    val statusCode: Int,
    val contentType: String,
    val contentLength: Long?,
    val contentRange: String?,
    val acceptRanges: String?,
    val body: InputStream?,
) : Closeable {
    override fun close() {
        runCatching { body?.close() }
    }
}

/**
 * Machine-type-aware memory & streaming buffer profile for Immich media playback (#285).
 *
 * On constrained 512 MB devices (`MachineType.CARDPUTER_ZERO`), uses smaller HTTP copy buffers,
 * fewer concurrent proxy worker threads, tighter decoded thumbnail/preview LRU limits, and trims
 * cached preview bitmaps before launching GStreamer video playback to avoid OOM pressure.
 */
data class ImmichVideoBufferProfile(
    /** Fixed copy buffer size (bytes) per active loopback proxy stream. */
    val streamCopyBufferBytes: Int,
    /** Max concurrent upstream HTTP requests handled by the loopback proxy. */
    val maxConcurrentProxyStreams: Int,
    /** Max decoded grid thumbnails kept in [ImmichThumbnailCache]. */
    val maxCachedThumbnails: Int,
    /** Max decoded full-size previews kept in [ImmichThumbnailCache]. */
    val maxCachedPreviews: Int,
    /** Evict decoded preview bitmaps from RAM before opening GStreamer video playback. */
    val trimPreviewCacheOnVideoLaunch: Boolean,
    /** Max pixel edge for decoded grid thumbnails (`0` = native server size). */
    val maxThumbnailDecodePx: Int = 0,
    /** Max pixel edge for decoded previews (`0` = native server size). */
    val maxPreviewDecodePx: Int = 0,
) {
    companion object {
        const val MIN_STREAM_BUFFER_KB = 4
        const val MAX_STREAM_BUFFER_KB = 512
        const val LOW_MEM_STREAM_BUFFER_KB = 16
        const val STANDARD_STREAM_BUFFER_KB = 64

        const val MIN_CONCURRENT_STREAMS = 1
        const val MAX_CONCURRENT_STREAMS = 8
        const val LOW_MEM_CONCURRENT_STREAMS = 2
        const val STANDARD_CONCURRENT_STREAMS = 4

        const val LOW_MEM_MAX_THUMBNAILS = 24
        const val STANDARD_MAX_THUMBNAILS = 72

        const val LOW_MEM_MAX_PREVIEWS = 2
        const val STANDARD_MAX_PREVIEWS = 10

        const val LOW_MEM_MAX_THUMBNAIL_DECODE_PX = 160
        const val LOW_MEM_MAX_PREVIEW_DECODE_PX = 480

        fun forMachineType(
            machineType: MachineType,
            videoStreamBufferKbOverride: Int = 0,
            maxConcurrentStreamsOverride: Int = 0,
            maxCachedThumbnailsOverride: Int = 0,
            maxCachedPreviewsOverride: Int = 0,
        ): ImmichVideoBufferProfile {
            val lowMem = machineType.isLowMemoryDevice
            val defaultBufKb = if (lowMem) LOW_MEM_STREAM_BUFFER_KB else STANDARD_STREAM_BUFFER_KB
            val bufKb = if (videoStreamBufferKbOverride > 0) {
                videoStreamBufferKbOverride.coerceIn(MIN_STREAM_BUFFER_KB, MAX_STREAM_BUFFER_KB)
            } else {
                defaultBufKb
            }

            val defaultStreams = if (lowMem) LOW_MEM_CONCURRENT_STREAMS else STANDARD_CONCURRENT_STREAMS
            val streams = if (maxConcurrentStreamsOverride > 0) {
                maxConcurrentStreamsOverride.coerceIn(MIN_CONCURRENT_STREAMS, MAX_CONCURRENT_STREAMS)
            } else {
                defaultStreams
            }

            val defaultThumbs = if (lowMem) LOW_MEM_MAX_THUMBNAILS else STANDARD_MAX_THUMBNAILS
            val thumbs = if (maxCachedThumbnailsOverride > 0) {
                maxCachedThumbnailsOverride.coerceIn(4, 256)
            } else {
                defaultThumbs
            }

            val defaultPreviews = if (lowMem) LOW_MEM_MAX_PREVIEWS else STANDARD_MAX_PREVIEWS
            val previews = if (maxCachedPreviewsOverride > 0) {
                maxCachedPreviewsOverride.coerceIn(1, 32)
            } else {
                defaultPreviews
            }

            return ImmichVideoBufferProfile(
                streamCopyBufferBytes = bufKb * 1024,
                maxConcurrentProxyStreams = streams,
                maxCachedThumbnails = thumbs,
                maxCachedPreviews = previews,
                trimPreviewCacheOnVideoLaunch = lowMem,
                maxThumbnailDecodePx = if (lowMem) LOW_MEM_MAX_THUMBNAIL_DECODE_PX else 0,
                maxPreviewDecodePx = if (lowMem) LOW_MEM_MAX_PREVIEW_DECODE_PX else 0,
            )
        }
    }
}

/** One page of assets returned by `POST /api/search/metadata`. */
data class ImmichAssetPage(
    val assets: List<ImmichAssetSummary>,
    val page: Int,
    val nextPage: Int? = null,
    val total: Int? = null,
)

/** Full album metadata and asset list returned by `GET /api/albums/{id}`. */
data class ImmichAlbumDetail(
    val id: String,
    val albumName: String,
    val description: String = "",
    val assetCount: Int = 0,
    val albumThumbnailAssetId: String? = null,
    val assets: List<ImmichAssetSummary> = emptyList(),
    /** Album sort order (`"asc"` or `"desc"`) reported by Immich, used when paging album assets. */
    val order: String = "desc",
    /** Non-null when [assets] is a prefix of a large album and more pages exist via `listAlbumAssets`. */
    val nextAssetsPage: Int? = null,
    /** Page size used when fetching [assets] via `POST /api/search/metadata`, so subsequent pages align. */
    val assetsPageSize: Int = 100,
)

/** File checksum descriptor for Immich `POST /api/assets/bulk-upload-check`. */
data class ImmichAssetChecksum(
    val id: String,
    val checksum: String,
)

enum class ImmichUploadStatus {
    CREATED,
    DUPLICATE,
}

data class ImmichUploadResult(
    val assetId: String,
    val status: ImmichUploadStatus,
)

/** Typed Immich HTTP / network error so callers can distinguish auth errors from offline retries. */
class ImmichApiException(
    message: String,
    val statusCode: Int? = null,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)

/** On-disk representation of a queued offline Immich upload (`immich-pending.json`). */
data class ImmichPendingEntry(
    val filePath: String,
    val albumName: String? = null,
    val addedAtEpochMs: Long = 0L,
)

/** Summary returned by [ImmichUploadQueue] after an upload or retry pass. */
data class ImmichBatchUploadSummary(
    val uploaded: Int = 0,
    val duplicates: Int = 0,
    val queuedForRetry: Int = 0,
    val failed: Int = 0,
    val errors: List<String> = emptyList(),
) {
    fun toStatusMessage(): String = when {
        uploaded > 0 && duplicates == 0 && queuedForRetry == 0 && failed == 0 ->
            if (uploaded == 1) "Uploaded 1 photo to Immich" else "Uploaded $uploaded photos to Immich"
        uploaded == 0 && duplicates > 0 && queuedForRetry == 0 && failed == 0 ->
            if (duplicates == 1) "Already backed up in Immich" else "$duplicates photos already in Immich"
        queuedForRetry > 0 && failed == 0 ->
            "Queued $queuedForRetry photo(s) for Immich upload (server unreachable)"
        failed > 0 ->
            errors.firstOrNull() ?: "Immich upload failed ($failed)"
        else ->
            buildList {
                if (uploaded > 0) add("Uploaded $uploaded")
                if (duplicates > 0) add("Skipped $duplicates dup")
                if (queuedForRetry > 0) add("Queued $queuedForRetry")
                if (failed > 0) add("Failed $failed")
            }.joinToString(" · ").ifEmpty { "No pending Immich uploads" }
    }
}
