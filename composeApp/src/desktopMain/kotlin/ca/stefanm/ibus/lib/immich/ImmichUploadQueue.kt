package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject

/**
 * Persistent offline-resilient upload queue for Photo Booth captures (#232).
 *
 * Keeps captured photos safely on disk and persists failed/offline entries to
 * `<configDir>/immich-pending.json` so they can be retried once Wi-Fi / home LAN returns.
 */
@ApplicationScope
class ImmichUploadQueue internal constructor(
    private val immichClient: ImmichClient,
    private val settingsRepository: ImmichSettingsRepository,
    private val queueFile: File,
    private val logger: Logger,
) {
    @Inject
    constructor(
        immichClient: ImmichClient,
        settingsRepository: ImmichSettingsRepository,
        logger: Logger,
    ) : this(
        immichClient = immichClient,
        settingsRepository = settingsRepository,
        queueFile = File(ConfigurationStorage.e39BaseFolder, "immich-pending.json"),
        logger = logger,
    )

    companion object {
        const val TAG = "ImmichUploadQueue"
        private val json = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }
    }

    private val mutex = Mutex()
    private val _pending = MutableStateFlow<List<ImmichPendingEntry>>(loadFromDisk())
    val pending: StateFlow<List<ImmichPendingEntry>> = _pending.asStateFlow()

    /**
     * Uploads [files] immediately (deduplicating via SHA-1 `bulk-upload-check` first and assigning
     * to [albumName] or `defaultAlbumName` if set). Any retryable network failures are persisted
     * into `immich-pending.json` for later retry.
     */
    suspend fun uploadNowOrEnqueue(
        files: List<File>,
        albumName: String? = settingsRepository.settings.value.defaultAlbumName.takeIf { it.isNotBlank() },
    ): ImmichBatchUploadSummary = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existingFiles = files.filter { it.isFile }
            if (existingFiles.isEmpty()) {
                return@withLock ImmichBatchUploadSummary(failed = files.size, errors = listOf("Photo file missing"))
            }
            if (!settingsRepository.settings.value.isConfigured) {
                return@withLock ImmichBatchUploadSummary(
                    failed = existingFiles.size,
                    errors = listOf("Immich server URL and API key not configured"),
                )
            }

            val result = processBatchLocked(
                entries = existingFiles.map {
                    ImmichPendingEntry(
                        filePath = it.absolutePath,
                        albumName = albumName?.trim()?.takeIf { n -> n.isNotEmpty() },
                        addedAtEpochMs = System.currentTimeMillis(),
                    )
                },
                requeueOnRetryableError = true,
            )
            result
        }
    }

    /** Retries all queued offline entries from `immich-pending.json`. */
    suspend fun retryPendingUploads(): ImmichBatchUploadSummary = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _pending.value
            if (current.isEmpty()) return@withLock ImmichBatchUploadSummary()
            if (!settingsRepository.settings.value.isConfigured) {
                return@withLock ImmichBatchUploadSummary(
                    failed = current.size,
                    errors = listOf("Immich server URL and API key not configured"),
                )
            }

            // Drop entries whose local file was deleted on disk.
            val liveEntries = current.filter { File(it.filePath).isFile }
            if (liveEntries.size != current.size) {
                saveLocked(liveEntries)
            }
            if (liveEntries.isEmpty()) return@withLock ImmichBatchUploadSummary()

            processBatchLocked(entries = liveEntries, requeueOnRetryableError = true)
        }
    }

    private suspend fun processBatchLocked(
        entries: List<ImmichPendingEntry>,
        requeueOnRetryableError: Boolean,
    ): ImmichBatchUploadSummary {
        // 1. Pre-check SHA-1 duplicates in one batch call.
        val checksumEntries = entries.mapNotNull { entry ->
            val file = File(entry.filePath)
            if (!file.isFile) null else entry to ImmichAssetChecksum(
                id = entry.filePath,
                checksum = ImmichClient.sha1Hex(file),
            )
        }
        val dupCheckResult = immichClient.checkDuplicates(checksumEntries.map { it.second })

        val duplicateAssetIdsByPath: Map<String, String> = dupCheckResult.fold(
            onSuccess = { it },
            onFailure = { err ->
                val retryable = (err as? ImmichApiException)?.retryable == true
                if (retryable && requeueOnRetryableError) {
                    enqueueEntriesLocked(entries)
                    logger.w(TAG, "Immich unreachable during duplicate check; queued ${entries.size} file(s)")
                    return ImmichBatchUploadSummary(
                        queuedForRetry = entries.size,
                        errors = listOf(err.message ?: "Immich unreachable"),
                    )
                }
                if (!retryable) {
                    return ImmichBatchUploadSummary(
                        failed = entries.size,
                        errors = listOf(err.message ?: "Immich error"),
                    )
                }
                emptyMap()
            },
        )

        var uploaded = 0
        var duplicates = 0
        var queued = 0
        var failed = 0
        val errors = mutableListOf<String>()
        val succeededPaths = mutableSetOf<String>()
        val retryEntries = mutableListOf<ImmichPendingEntry>()
        val assetsByAlbum = linkedMapOf<String, MutableList<String>>()

        for (entry in entries) {
            val file = File(entry.filePath)
            if (!file.isFile) {
                succeededPaths.add(entry.filePath)
                continue
            }

            val existingAssetId = duplicateAssetIdsByPath[entry.filePath]
            if (existingAssetId != null) {
                duplicates++
                succeededPaths.add(entry.filePath)
                entry.albumName?.takeIf { it.isNotBlank() }?.let { alb ->
                    assetsByAlbum.getOrPut(alb) { mutableListOf() }.add(existingAssetId)
                }
                continue
            }

            immichClient.uploadAsset(file).fold(
                onSuccess = { uploadRes ->
                    if (uploadRes.status == ImmichUploadStatus.DUPLICATE) {
                        duplicates++
                    } else {
                        uploaded++
                    }
                    succeededPaths.add(entry.filePath)
                    entry.albumName?.takeIf { it.isNotBlank() }?.let { alb ->
                        assetsByAlbum.getOrPut(alb) { mutableListOf() }.add(uploadRes.assetId)
                    }
                },
                onFailure = { err ->
                    val retryable = (err as? ImmichApiException)?.retryable == true
                    if (retryable && requeueOnRetryableError) {
                        queued++
                        retryEntries.add(entry)
                    } else {
                        failed++
                    }
                    errors.add(err.message ?: "Upload failed for ${file.name}")
                },
            )
        }

        // Best-effort attach uploaded/duplicate assets to requested albums.
        for ((albumName, assetIds) in assetsByAlbum) {
            immichClient.ensureAlbumAndAddAssets(albumName, assetIds).onFailure { err ->
                logger.w(TAG, "Failed adding ${assetIds.size} asset(s) to Immich album '$albumName': ${err.message}")
            }
        }

        // Update persisted pending queue: remove completed paths, append any retryable failures.
        val updatedQueue = _pending.value
            .filterNot { it.filePath in succeededPaths }
            .toMutableList()
        for (retry in retryEntries) {
            if (updatedQueue.none { it.filePath == retry.filePath }) {
                updatedQueue.add(retry)
            }
        }
        saveLocked(updatedQueue)

        return ImmichBatchUploadSummary(
            uploaded = uploaded,
            duplicates = duplicates,
            queuedForRetry = queued,
            failed = failed,
            errors = errors,
        )
    }

    private fun enqueueEntriesLocked(entries: List<ImmichPendingEntry>) {
        val next = _pending.value.toMutableList()
        for (entry in entries) {
            if (next.none { it.filePath == entry.filePath }) {
                next.add(entry)
            }
        }
        saveLocked(next)
    }

    private fun loadFromDisk(): List<ImmichPendingEntry> {
        if (!queueFile.isFile) return emptyList()
        return runCatching {
            val arr = json.parseToJsonElement(queueFile.readText()).jsonArray
            arr.mapNotNull { elem ->
                val obj = elem.jsonObject
                val path = obj["filePath"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                ImmichPendingEntry(
                    filePath = path,
                    albumName = obj["albumName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                    addedAtEpochMs = obj["addedAtEpochMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            }
        }.getOrElse {
            logger.w(TAG, "Could not parse ${queueFile.absolutePath}; starting with empty queue: ${it.message}")
            emptyList()
        }
    }

    private fun saveLocked(entries: List<ImmichPendingEntry>) {
        _pending.value = entries
        runCatching {
            queueFile.parentFile?.mkdirs()
            val payload = buildJsonArray {
                entries.forEach { entry ->
                    add(buildJsonObject {
                        put("filePath", entry.filePath)
                        entry.albumName?.let { put("albumName", it) }
                        put("addedAtEpochMs", entry.addedAtEpochMs)
                    })
                }
            }.toString()
            val tmp = File(queueFile.parentFile, ".${queueFile.name}.part")
            tmp.writeText(payload)
            try {
                Files.move(
                    tmp.toPath(),
                    queueFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), queueFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }.onFailure {
            logger.e(TAG, "Failed persisting Immich pending queue: ${it.message}", it)
        }
    }
}
