package ca.stefanm.ibus.lib.immich

import com.javadocmd.simplelatlng.LatLng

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
