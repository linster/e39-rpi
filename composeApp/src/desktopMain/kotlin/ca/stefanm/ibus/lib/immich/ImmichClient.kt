package ca.stefanm.ibus.lib.immich

import java.io.File
import java.security.MessageDigest

/**
 * Shared Immich REST API client facade reused by Photo Booth (#232) and File Manager sync (#233).
 */
interface ImmichClient {
    val isFake: Boolean

    /** Verifies reachability and API key validity (`GET /api/server/ping` + `/api/server/about`). */
    suspend fun ping(settingsOverride: ImmichSettings? = null): Result<ImmichServerInfo>

    /**
     * Checks SHA-1 file checksums via `POST /api/assets/bulk-upload-check`.
     * Returns a map of `clientId -> existingAssetId` for files already present on the server.
     */
    suspend fun checkDuplicates(checksums: List<ImmichAssetChecksum>): Result<Map<String, String>>

    /** Uploads a single media file via multipart `POST /api/assets`. */
    suspend fun uploadAsset(
        file: File,
        deviceAssetId: String = defaultDeviceAssetId(file),
    ): Result<ImmichUploadResult>

    /** Lists Immich albums accessible to the configured API key (`GET /api/albums`). */
    suspend fun listAlbums(): Result<List<ImmichAlbumSummary>>

    /** Fetches full details & ordered assets of a single album (`GET /api/albums/{albumId}`). */
    suspend fun getAlbum(albumId: String): Result<ImmichAlbumDetail>

    /**
     * Fetches one page of assets belonging to [albumId] (`POST /api/search/metadata` with `albumIds`).
     * Supports lazy pagination of large albums without a fixed page cap (#286).
     */
    suspend fun listAlbumAssets(
        albumId: String,
        page: Int = 1,
        pageSize: Int = 100,
        order: String = "desc",
    ): Result<ImmichAssetPage>

    /** Fetches a reverse-chronological page of library assets (`POST /api/search/metadata`). */
    suspend fun listRecentAssets(page: Int = 1, pageSize: Int = 24): Result<ImmichAssetPage>

    /** Fetches encoded thumbnail or preview image bytes (`GET /api/assets/{assetId}/thumbnail`). */
    suspend fun fetchAssetThumbnail(
        assetId: String,
        size: ImmichThumbnailSize = ImmichThumbnailSize.THUMBNAIL,
    ): Result<ByteArray>

    /**
     * Resolves the best playable video stream endpoint for [assetId]:
     * 1. Probes Immich's transcoded playback stream (`GET /api/assets/{assetId}/video/playback`,
     *    requires API key scope `asset.view`).
     * 2. Falls back to the original uploaded video (`GET /api/assets/{assetId}/original`,
     *    requires API key scope `asset.download`) when no transcoded playback stream is available.
     */
    suspend fun resolveVideoStream(assetId: String): Result<ImmichResolvedVideoSource>

    /**
     * Opens an authenticated byte stream for [assetId] at [endpoint], optionally forwarding an HTTP
     * `Range` header or issuing a `HEAD` request ([headOnly] = true) so a loopback proxy can stream
     * and seek with bounded memory and zero whole-file buffering (#285).
     */
    suspend fun openVideoStream(
        assetId: String,
        endpoint: ImmichVideoEndpoint,
        rangeHeader: String? = null,
        headOnly: Boolean = false,
    ): Result<ImmichVideoStreamResponse>

    /** Finds or creates [albumName] and adds [assetIds] to it. Returns the Immich album ID. */
    suspend fun ensureAlbumAndAddAssets(albumName: String, assetIds: List<String>): Result<String>

    companion object {
        fun defaultDeviceAssetId(file: File): String =
            "${file.name}-${file.length()}-${file.lastModified()}"

        fun sha1Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-1")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
