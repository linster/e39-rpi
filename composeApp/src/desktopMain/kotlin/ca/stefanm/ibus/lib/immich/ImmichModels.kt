package ca.stefanm.ibus.lib.immich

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
