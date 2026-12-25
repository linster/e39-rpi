package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.di.ApplicationScope
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/**
 * In-memory simulated [ImmichClient] for unit tests and headless `uitest` (#232, #233).
 * Tracks uploaded SHA-1 checksums and album assignments, and lets tests simulate offline/401 states.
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

    private data class FakeAlbum(
        val id: String,
        val name: String,
        val assetIds: MutableSet<String> = linkedSetOf(),
    )

    private val idCounter = AtomicInteger(0)
    private val checksumToAssetId = ConcurrentHashMap<String, String>()
    private val albumsByName = ConcurrentHashMap<String, FakeAlbum>()
    val uploadedFiles: MutableList<File> = mutableListOf()

    fun reset() {
        simulatedReachable = true
        simulatedAuthValid = true
        checksumToAssetId.clear()
        albumsByName.clear()
        uploadedFiles.clear()
        idCounter.set(0)
    }

    fun albumAssetIds(albumName: String): Set<String> =
        albumsByName[albumName.lowercase()]?.assetIds?.toSet().orEmpty()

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
            ImmichUploadResult(assetId = newId, status = ImmichUploadStatus.CREATED)
        }
    }

    override suspend fun listAlbums(): Result<List<ImmichAlbumSummary>> =
        runCatching {
            checkConnection()
            albumsByName.values.map { album ->
                ImmichAlbumSummary(
                    id = album.id,
                    albumName = album.name,
                    assetCount = album.assetIds.size,
                    albumThumbnailAssetId = album.assetIds.firstOrNull(),
                )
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
}
