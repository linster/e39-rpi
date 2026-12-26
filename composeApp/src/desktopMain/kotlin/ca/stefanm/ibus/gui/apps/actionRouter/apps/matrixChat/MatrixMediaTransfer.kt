package ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.chat.service.MatrixAccountFormatting
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.lib.logging.Logger
import com.javadocmd.simplelatlng.LatLng
import de.connect2x.trixnity.client.flattenValues
import de.connect2x.trixnity.client.media
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.client.room.message.audio
import de.connect2x.trixnity.client.room.message.file
import de.connect2x.trixnity.client.room.message.image
import de.connect2x.trixnity.client.room.message.video
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.m.room.EncryptedFile
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import io.ktor.http.ContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import javax.inject.Inject

/**
 * Shared Matrix room listing, media upload/download, and `m.location` transfer helpers
 * used by [MatrixSendFileActionHandler], [MatrixSendLocationActionHandler], and `ChatRoomScreen`.
 */
class MatrixMediaTransfer @Inject constructor(
    private val matrixService: MatrixService,
    private val mimeTools: MimeTools,
    private val logger: Logger,
) {
    companion object {
        private const val TAG = "MatrixMediaTransfer"
        private const val UPLOAD_CHUNK_BYTES = 64 * 1024
        private const val DEFAULT_MAX_DOWNLOAD_BYTES = 128L * 1024 * 1024

        /** Parses an RFC 5870 `geo:<lat>,<lon>[;params][?query]` URI into [LatLng], or null if invalid. */
        fun parseGeoUriLatLng(geoUri: String?): LatLng? {
            val trimmed = geoUri?.trim().orEmpty()
            if (!trimmed.startsWith("geo:", ignoreCase = true)) return null
            val body = trimmed.substring(4).substringBefore('?').substringBefore(';')
            val parts = body.split(',')
            if (parts.size < 2) return null
            val lat = parts[0].trim().toDoubleOrNull() ?: return null
            val lon = parts[1].trim().toDoubleOrNull() ?: return null
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                return null
            }
            return LatLng(lat, lon)
        }

        fun formatGeoUri(location: LatLng): String =
            "geo:%.6f,%.6f".format(location.latitude, location.longitude)
    }

    data class MatrixRoomOption(
        val accountId: MatrixAccountId,
        val roomId: RoomId,
        val displayLabel: String,
        val roomName: String,
        val lastTimestampMs: Long,
    )

    fun hasLoggedInAccount(): Boolean = matrixService.hasAnyLoggedInAccount()

    /** Lists joined rooms across all logged-in Matrix accounts, most recently active first. */
    suspend fun listRooms(): List<MatrixRoomOption> = withContext(Dispatchers.IO) {
        val loggedInAccounts = matrixService.accounts.value.filter { it.isLoggedIn }
        val clients = matrixService.getLoggedInClients()
        val multiAccount = loggedInAccounts.size > 1
        val options = mutableListOf<MatrixRoomOption>()

        for (account in loggedInAccounts) {
            val client = clients[account.id] ?: continue
            val rooms = runCatching { client.room.getAll().flattenValues().first() }.getOrElse { err ->
                logger.w(TAG, "Failed to list rooms for ${account.id}: ${err.message}")
                emptyList()
            }
            for (room in rooms) {
                val explicit = room.name?.explicitName?.takeIf { it.isNotBlank() }
                val heroes = room.name?.heroes.orEmpty()
                val roomName = explicit
                    ?: heroes.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.full }
                    ?: room.roomId.full
                val label = MatrixAccountFormatting.formatRoomRowLabel(
                    roomName = roomName,
                    serverBadge = account.serverBadge,
                    multiAccount = multiAccount,
                )
                options += MatrixRoomOption(
                    accountId = account.id,
                    roomId = room.roomId,
                    displayLabel = label,
                    roomName = roomName,
                    lastTimestampMs = room.lastRelevantEventTimestamp?.toEpochMilliseconds() ?: Long.MIN_VALUE,
                )
            }
        }

        options.sortedWith(
            compareByDescending<MatrixRoomOption> { it.lastTimestampMs }
                .thenBy { it.displayLabel.lowercase() }
        )
    }

    /**
     * Uploads and sends [file] into ([accountId], [roomId]) as `m.image`, `m.video`, `m.audio`,
     * or `m.file` depending on its detected [FileType]. Works for both E2EE and unencrypted rooms.
     */
    suspend fun sendFileToRoom(
        accountId: MatrixAccountId,
        roomId: RoomId,
        file: File,
        displayName: String = file.name,
        mimeTypeHint: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(file.isFile && file.canRead()) { "File not readable: ${file.path}" }
            val client = matrixService.getMatrixClient(accountId)
                ?: error("Matrix account '$accountId' is not logged in")

            val fileType = resolveFileType(file, displayName, mimeTypeHint)
            val contentType = resolveContentType(file, displayName, mimeTypeHint, fileType)
            val size = file.length()
            val bodyName = displayName.ifBlank { file.name }

            val txnId = client.room.sendMessage(roomId) {
                when (fileType) {
                    FileType.Picture -> image(
                        body = bodyName,
                        image = fileChunkFlow(file),
                        fileName = bodyName,
                        type = contentType,
                        size = size,
                    )
                    FileType.Movie -> video(
                        body = bodyName,
                        video = fileChunkFlow(file),
                        fileName = bodyName,
                        type = contentType,
                        size = size,
                    )
                    FileType.Audio -> audio(
                        body = bodyName,
                        audio = fileChunkFlow(file),
                        fileName = bodyName,
                        type = contentType,
                        size = size,
                    )
                    else -> file(
                        body = bodyName,
                        file = fileChunkFlow(file),
                        fileName = bodyName,
                        type = contentType,
                        size = size,
                    )
                }
            }
            txnId
        }.onFailure { err ->
            logger.w(TAG, "sendFileToRoom(${file.name} -> $roomId) failed: ${err.message}")
        }
    }

    /** Sends a standard Matrix `m.location` (`geo:lat,lon`) message into ([accountId], [roomId]). */
    suspend fun sendLocationToRoom(
        accountId: MatrixAccountId,
        roomId: RoomId,
        subject: ActionSubject.LocationSubject,
        location: LatLng,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val client = matrixService.getMatrixClient(accountId)
                ?: error("Matrix account '$accountId' is not logged in")

            val geoUri = formatGeoUri(location)
            val body = buildString {
                append(subject.displayName)
                subject.subtitle?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" — ").append(it) }
                subject.address?.trim()?.takeIf {
                    it.isNotEmpty() && !it.equals(subject.displayName.trim(), ignoreCase = true)
                }?.let { append(" (").append(it).append(")") }
                append(" [").append("%.5f, %.5f".format(location.latitude, location.longitude)).append("]")
            }
            client.room.sendMessage(roomId) {
                content(
                    RoomMessageEventContent.Location(
                        body = body,
                        geoUri = geoUri,
                    )
                )
            }
        }.onFailure { err ->
            logger.w(TAG, "sendLocationToRoom(${subject.displayName} -> $roomId) failed: ${err.message}")
        }
    }

    /**
     * Downloads an encrypted or unencrypted Matrix media attachment to the local chat media cache,
     * returning the cached file directly if already present.
     */
    suspend fun downloadMediaToCache(
        accountId: MatrixAccountId,
        eventId: EventId,
        displayName: String,
        encryptedFile: EncryptedFile?,
        mxcUrl: String?,
        mimeTypeHint: String? = null,
        maxSize: Long? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val client = matrixService.getMatrixClient(accountId)
                ?: error("Matrix account '$accountId' is not logged in")

            val cacheDir = File(ConfigurationStorage.e39BaseFolder, "matrix/chat-media-cache")
            val safeEvent = eventId.full.replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            val safeName = sanitizeFilename(displayName, mimeTypeHint)
            val targetFile = File(cacheDir, "${safeEvent}_$safeName")
            if (targetFile.isFile && targetFile.length() > 0L) {
                return@runCatching targetFile
            }

            val effectiveMax = (maxSize?.takeIf { it > 0L } ?: DEFAULT_MAX_DOWNLOAD_BYTES)
                .coerceAtLeast(DEFAULT_MAX_DOWNLOAD_BYTES)

            val mediaFlow: Flow<ByteArray> = when {
                encryptedFile != null -> client.media.getEncryptedMedia(
                    encryptedFile = encryptedFile,
                    maxSize = effectiveMax,
                    onProgress = null,
                ).getOrThrow()
                !mxcUrl.isNullOrBlank() -> client.media.getMedia(
                    uri = mxcUrl,
                    onProgress = null,
                    maxSize = effectiveMax,
                ).getOrThrow()
                else -> error("Media attachment has no URL or encrypted file info")
            }

            cacheDir.mkdirs()
            val tmp = File(cacheDir, "${targetFile.name}.tmp")
            try {
                FileOutputStream(tmp).use { out ->
                    mediaFlow.collect { chunk -> out.write(chunk) }
                }
                check(tmp.length() > 0L) { "Downloaded media was empty" }
                if (!tmp.renameTo(targetFile)) {
                    tmp.copyTo(targetFile, overwrite = true)
                    tmp.delete()
                }
                targetFile
            } catch (e: Throwable) {
                tmp.delete()
                throw e
            }
        }.onFailure { err ->
            logger.w(TAG, "downloadMediaToCache(${eventId.full}) failed: ${err.message}")
        }
    }

    private fun resolveFileType(file: File, displayName: String, mimeTypeHint: String?): FileType {
        val detected = mimeTools.getFileTypeForFile(file)
        if (detected != FileType.Unknown && detected != FileType.Other) {
            return detected
        }
        return ActionFileTypes.fromHintOrName(mimeTypeHint, displayName)
    }

    private fun resolveContentType(
        file: File,
        displayName: String,
        mimeTypeHint: String?,
        fileType: FileType,
    ): ContentType {
        val rawMime = mimeTypeHint?.takeIf { it.isNotBlank() }
            ?: runCatching { Files.probeContentType(file.toPath()) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: fallbackMimeFor(displayName, fileType)
        return runCatching { ContentType.parse(rawMime) }.getOrDefault(ContentType.Application.OctetStream)
    }

    private fun fallbackMimeFor(displayName: String, fileType: FileType): String {
        val ext = displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "pdf" -> "application/pdf"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            else -> when (fileType) {
                FileType.Picture -> "image/jpeg"
                FileType.Movie -> "video/mp4"
                FileType.Audio -> "audio/mpeg"
                FileType.PDF -> "application/pdf"
                FileType.TextFile -> "text/plain"
                else -> "application/octet-stream"
            }
        }
    }

    private fun sanitizeFilename(displayName: String, mimeTypeHint: String?): String {
        val cleaned = displayName.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .trim('_')
            .ifEmpty { "attachment" }
        if (cleaned.contains('.')) return cleaned
        val ext = when (mimeTypeHint?.lowercase()?.substringBefore(';')?.trim()) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "video/mp4" -> "mp4"
            "video/x-matroska" -> "mkv"
            "video/quicktime" -> "mov"
            "video/webm" -> "webm"
            "application/pdf" -> "pdf"
            "audio/mpeg" -> "mp3"
            "audio/ogg" -> "ogg"
            else -> "bin"
        }
        return "$cleaned.$ext"
    }

    private fun fileChunkFlow(file: File): Flow<ByteArray> = flow {
        file.inputStream().use { input ->
            val buf = ByteArray(UPLOAD_CHUNK_BYTES)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                emit(if (read == buf.size) buf.copyOf() else buf.copyOf(read))
            }
        }
    }.flowOn(Dispatchers.IO)
}
