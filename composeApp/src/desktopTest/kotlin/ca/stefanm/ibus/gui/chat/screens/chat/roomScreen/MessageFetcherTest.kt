package ca.stefanm.ibus.gui.chat.screens.chat.roomScreen

import ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat.MatrixMediaTransfer
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.javadocmd.simplelatlng.LatLng
import de.connect2x.trixnity.client.media.MediaService
import de.connect2x.trixnity.client.media.PlatformMedia
import de.connect2x.trixnity.utils.toByteArray
import de.connect2x.trixnity.client.store.TimelineEvent
import de.connect2x.trixnity.clientserverapi.model.media.FileTransferProgress
import de.connect2x.trixnity.clientserverapi.model.media.ThumbnailResizingMethod
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.ClientEvent
import de.connect2x.trixnity.core.model.events.RoomEventContent
import de.connect2x.trixnity.core.model.events.m.ReactionEventContent
import de.connect2x.trixnity.core.model.events.m.RelatesTo
import de.connect2x.trixnity.core.model.events.m.room.EncryptedFile
import de.connect2x.trixnity.core.model.events.m.room.EncryptedMessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.FileInfo
import de.connect2x.trixnity.core.model.events.m.room.ImageInfo
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.VideoInfo
import de.connect2x.trixnity.core.model.keys.MegolmMessageValue
import de.connect2x.trixnity.crypto.core.decryptAes256Ctr
import de.connect2x.trixnity.crypto.core.encryptAes256Ctr
import de.connect2x.trixnity.crypto.olm.MegolmEncryptionService
import de.connect2x.trixnity.utils.decodeUnpaddedBase64Bytes
import de.connect2x.trixnity.utils.encodeUnpaddedBase64
import io.ktor.http.ContentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.overviewproject.mime_types.MimeTypeDetector
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import javax.imageio.ImageIO
import kotlin.time.Instant

class MessageFetcherTest {

    private val roomId = RoomId("!room:example.org")
    private val sender = UserId("@alice:example.org")
    private val eventId = EventId("\$evt1")

    private fun makeTimelineEvent(
        content: Result<RoomEventContent>?,
        rawContent: de.connect2x.trixnity.core.model.events.MessageEventContent =
            EncryptedMessageEventContent.MegolmEncryptedMessageEventContent(
                ciphertext = MegolmMessageValue("abc"),
                sessionId = "sess1",
            ),
    ): TimelineEvent = TimelineEvent(
        event = ClientEvent.RoomEvent.MessageEvent(
            content = rawContent,
            id = eventId,
            sender = sender,
            roomId = roomId,
            originTimestamp = 1_700_000_000_000L,
        ),
        content = content,
        previousEventId = null,
        nextEventId = null,
        gap = null,
    )

    @Test
    fun pendingDecryptionShowsDecryptingPlaceholder() {
        val msg = timelineEventToChatMessage(makeTimelineEvent(content = null), "Alice")
        assertTrue(msg is ChatMessage.TextChat)
        val text = msg as ChatMessage.TextChat
        assertEquals("Decrypting...", text.contents)
        assertEquals("Alice", text.author.name)
        assertTrue(text.metadata.isEncrypted)
    }

    @Test
    fun missingMegolmKeyShowsActionableFailureMessage() {
        val err = TimelineEvent.TimelineEventContentError.DecryptionError(
            MegolmEncryptionService.DecryptMegolmError.MegolmKeyNotFound()
        )
        val msg = timelineEventToChatMessage(makeTimelineEvent(content = Result.failure(err)), "Alice")
        assertTrue(msg is ChatMessage.TextChat)
        val text = msg as ChatMessage.TextChat
        assertTrue(text.contents.contains("missing room key", ignoreCase = true))
        assertTrue(text.contents.contains("verify device", ignoreCase = true))
        assertTrue(text.metadata.isEncrypted)
    }

    @Test
    fun decryptionTimeoutShowsTimeoutFailureMessage() {
        val msg = timelineEventToChatMessage(
            makeTimelineEvent(content = Result.failure(TimelineEvent.TimelineEventContentError.DecryptionTimeout)),
            "Alice",
        )
        assertTrue(msg is ChatMessage.TextChat)
        val text = msg as ChatMessage.TextChat
        assertTrue(text.contents.contains("timed out", ignoreCase = true))
        assertTrue(text.metadata.isEncrypted)
    }

    @Test
    fun decryptedTextMessageRendersBody() {
        val body = RoomMessageEventContent.TextBased.Text("Hello CM0!")
        val msg = timelineEventToChatMessage(makeTimelineEvent(content = Result.success(body)), "Alice")
        assertTrue(msg is ChatMessage.TextChat)
        val text = msg as ChatMessage.TextChat
        assertEquals("Hello CM0!", text.contents)
        assertEquals("Alice", text.author.name)
        assertFalse(text.metadata.isEncrypted)
    }

    @Test
    fun reactionEventMapsToEmptyMessage() {
        val reaction = ReactionEventContent(
            relatesTo = RelatesTo.Annotation(eventId = EventId("\$other"), key = "+1")
        )
        val msg = timelineEventToChatMessage(
            makeTimelineEvent(content = Result.success(reaction), rawContent = reaction),
            "Alice",
        )
        assertTrue(msg is ChatMessage.EmptyMessage)
    }

    @Test
    fun imageVideoFileAndLocationMessagesMapToShareableChatMessages() {
        val img = RoomMessageEventContent.FileBased.Image(
            body = "e39.jpg",
            fileName = "e39.jpg",
            info = ImageInfo(mimeType = "image/jpeg", size = 12345L),
            url = "mxc://home/img1",
        )
        val imgMsg = timelineEventToChatMessage(makeTimelineEvent(Result.success(img)), "Alice")
        assertTrue(imgMsg is ChatMessage.ImageMessage)
        imgMsg as ChatMessage.ImageMessage
        assertEquals("e39.jpg", imgMsg.displayName)
        assertEquals("mxc://home/img1", imgMsg.mxcUri)
        assertEquals("image/jpeg", imgMsg.mimeType)

        val vid = RoomMessageEventContent.FileBased.Video(
            body = "drive.mp4",
            fileName = "drive.mp4",
            info = VideoInfo(mimeType = "video/mp4", size = 987654L),
            url = "mxc://home/vid1",
        )
        val vidMsg = timelineEventToChatMessage(makeTimelineEvent(Result.success(vid)), "Alice")
        assertTrue(vidMsg is ChatMessage.MediaMessage)
        vidMsg as ChatMessage.MediaMessage
        assertTrue(vidMsg.isVideo)
        assertEquals("drive.mp4", vidMsg.displayName)
        assertEquals("video/mp4", vidMsg.mimeType)
        assertEquals("mxc://home/vid1", vidMsg.mxcUri)

        val pdf = RoomMessageEventContent.FileBased.File(
            body = "manual.pdf",
            fileName = "manual.pdf",
            info = FileInfo(mimeType = "application/pdf", size = 4096L),
            url = "mxc://home/pdf1",
        )
        val pdfMsg = timelineEventToChatMessage(makeTimelineEvent(Result.success(pdf)), "Alice")
        assertTrue(pdfMsg is ChatMessage.MediaMessage)
        pdfMsg as ChatMessage.MediaMessage
        assertFalse(pdfMsg.isVideo)
        assertEquals("manual.pdf", pdfMsg.displayName)
        assertEquals("application/pdf", pdfMsg.mimeType)

        val loc = RoomMessageEventContent.Location(
            body = "Parliament Hill",
            geoUri = "geo:45.423594,-75.700929;u=10",
        )
        val locMsg = timelineEventToChatMessage(makeTimelineEvent(Result.success(loc)), "Alice")
        assertTrue(locMsg is ChatMessage.GeoLocation)
        locMsg as ChatMessage.GeoLocation
        assertEquals("Parliament Hill", locMsg.label)
        assertEquals(45.423594, locMsg.latLng.latitude, 1e-6)
        assertEquals(-75.700929, locMsg.latLng.longitude, 1e-6)

        val formatted = MatrixMediaTransfer.formatGeoUri(LatLng(45.3189, -75.9156))
        val parsed = MatrixMediaTransfer.parseGeoUriLatLng(formatted)!!
        assertEquals(45.3189, parsed.latitude, 1e-5)
        assertEquals(-75.9156, parsed.longitude, 1e-5)
        assertNull(MatrixMediaTransfer.parseGeoUriLatLng("geo:999.0,-75.0"))
    }

    @OptIn(ExperimentalResourceApi::class, kotlin.time.ExperimentalTime::class)
    @Test
    fun encryptedRoomMediaLoadsDecryptsDecodesAndCachesWithoutUsingUnencryptedGetMedia() = runBlocking {
        // Build a real 4x4 PNG image
        val pngBytes = ByteArrayOutputStream().apply {
            val img = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)
            img.setRGB(0, 0, 0xFFFF6600.toInt())
            ImageIO.write(img, "png", this)
        }.toByteArray()

        // Encrypt with Matrix AES-256-CTR + SHA-256 hash just like Trixnity does in E2EE rooms
        val keyBytes = ByteArray(32) { (it + 1).toByte() }
        val ivBytes = ByteArray(16) { if (it < 8) (it + 10).toByte() else 0 }
        val chunkedPlaintext: Flow<ByteArray> = flow {
            var offset = 0
            while (offset < pngBytes.size) {
                val end = (offset + 17).coerceAtMost(pngBytes.size)
                emit(pngBytes.copyOfRange(offset, end))
                offset = end
            }
        }
        val cipherOut = ByteArrayOutputStream()
        chunkedPlaintext.encryptAes256Ctr(keyBytes, ivBytes).collect { cipherOut.write(it) }
        val ciphertext = cipherOut.toByteArray()
        val sha256 = MessageDigest.getInstance("SHA-256").digest(ciphertext).encodeUnpaddedBase64()
        val keyUrlSafe = keyBytes.encodeUnpaddedBase64().replace('+', '-').replace('/', '_')
        val mxcUrl = "mxc://home.example/encrypted-img-1"

        val encryptedFile = EncryptedFile(
            url = mxcUrl,
            key = EncryptedFile.JWK(key = keyUrlSafe),
            initialisationVector = ivBytes.encodeUnpaddedBase64(),
            hashes = mapOf("sha256" to sha256),
        )

        // 1. Verify timelineEventToChatMessage maps encrypted Image / Video / File with isEncrypted = true
        val encryptedImageEvent = RoomMessageEventContent.FileBased.Image(
            body = "secret.png",
            fileName = "secret.png",
            info = ImageInfo(mimeType = "image/png", size = 10L), // intentionally smaller than real size
            url = null,
            file = encryptedFile,
        )
        val mapped = timelineEventToChatMessage(makeTimelineEvent(Result.success(encryptedImageEvent)), "Alice")
        assertTrue(mapped is ChatMessage.ImageMessage)
        mapped as ChatMessage.ImageMessage
        assertTrue(mapped.metadata.isEncrypted)
        assertEquals(encryptedFile, mapped.image)
        assertNull(mapped.url)
        assertEquals(mxcUrl, mapped.mxcUri)

        // 2. Serve chunked ciphertext through a PlatformMedia implementing real AES-256-CTR decryption
        fun wrapPlatformMedia(delegate: Flow<ByteArray>): PlatformMedia = object : PlatformMedia, Flow<ByteArray> by delegate {
            override fun transformByteArrayFlow(transformer: (Flow<ByteArray>) -> Flow<ByteArray>): PlatformMedia =
                wrapPlatformMedia(transformer(delegate))

            override suspend fun toByteArray(
                coroutineScope: CoroutineScope?,
                expectedSize: Long?,
                maxSize: Long?,
            ): ByteArray? = if (maxSize != null) delegate.toByteArray(maxSize) else delegate.toByteArray()

            override suspend fun getTemporaryFile(): Result<PlatformMedia.TemporaryFile> =
                Result.failure(UnsupportedOperationException("unused in test"))
        }

        val tmpDir = Files.createTempDirectory("matrix-encrypted-cache").toFile()
        try {
        val ciphertextFlow: Flow<ByteArray> = flow {
            var offset = 0
            while (offset < ciphertext.size) {
                val end = (offset + 19).coerceAtMost(ciphertext.size)
                emit(ciphertext.copyOfRange(offset, end))
                offset = end
            }
        }
        var unencryptedCalls = 0
        var encryptedCalls = 0
        var lastMaxSize: Long? = null
        val mediaService = object : MediaService {
            override suspend fun getMedia(
                uri: String,
                maxSize: Long?,
                expectedSize: Long?,
                onProgress: ((FileTransferProgress) -> Unit)?,
                saveToCache: Boolean,
            ): Result<PlatformMedia> {
                unencryptedCalls++
                return Result.failure(AssertionError("Unencrypted getMedia must not be called for encrypted rooms"))
            }

            override suspend fun getEncryptedMedia(
                encryptedFile: EncryptedFile,
                maxSize: Long?,
                expectedSize: Long?,
                onProgress: ((FileTransferProgress) -> Unit)?,
                saveToCache: Boolean,
            ): Result<PlatformMedia> = runCatching {
                encryptedCalls++
                lastMaxSize = maxSize
                val expectedHash = requireNotNull(encryptedFile.hashes["sha256"])
                val actualHash = MessageDigest.getInstance("SHA-256").digest(ciphertext).encodeUnpaddedBase64()
                check(actualHash == expectedHash) { "SHA-256 mismatch" }
                val key = encryptedFile.key.key.replace('-', '+').replace('_', '/').decodeUnpaddedBase64Bytes()
                val iv = encryptedFile.initialisationVector.decodeUnpaddedBase64Bytes()
                wrapPlatformMedia(ciphertextFlow).transformByteArrayFlow { it.decryptAes256Ctr(key, iv) }
            }

            override suspend fun getThumbnail(
                uri: String,
                width: Long,
                height: Long,
                maxSize: Long?,
                expectedSize: Long?,
                method: ThumbnailResizingMethod,
                animated: Boolean,
                onProgress: ((FileTransferProgress) -> Unit)?,
                saveToCache: Boolean,
            ): Result<PlatformMedia> = error("unused")

            override suspend fun prepareUploadMedia(content: Flow<ByteArray>, contentType: ContentType?): String = error("unused")
            override suspend fun prepareUploadEncryptedMedia(content: Flow<ByteArray>): EncryptedFile = error("unused")
            override suspend fun uploadMedia(
                cacheUri: String,
                onProgress: ((FileTransferProgress) -> Unit)?,
                keepMediaInCache: Boolean,
            ): Result<String> = error("unused")
            override suspend fun removeCachedMedia(uri: String) = Unit
        }

        val decryptedBytes = loadChatImageBytes(mediaService, mapped, SilentLogger)
        assertNotNull(decryptedBytes)
        assertArrayEquals(pngBytes, decryptedBytes)
        assertEquals(1, encryptedCalls)
        assertEquals(0, unencryptedCalls)
        assertTrue((lastMaxSize ?: 0L) >= 64L * 1024 * 1024)
        val decodedBitmap = decryptedBytes!!.decodeToImageBitmap()
        assertEquals(4, decodedBitmap.width)
        assertEquals(4, decodedBitmap.height)

        // 3. Guard: an encrypted message missing EncryptedFile must NOT fall back to unencrypted getMedia
        val brokenEncrypted = ChatMessage.ImageMessage(
            text = "broken",
            image = null,
            imageFileSize = 100L,
            author = MessageAuthor("Alice", sender),
            metadata = MessageMetadata(Instant.fromEpochMilliseconds(1_700_000_000_000L), eventId, isEncrypted = true),
            url = mxcUrl,
        )
        assertNull(loadChatImageBytes(mediaService, brokenEncrypted, SilentLogger))
        assertEquals(0, unencryptedCalls)

        // 4. Verify MatrixMediaTransfer.downloadMediaToCacheDir decrypts encrypted files into SHA-256 cache path
            val mimeTools = MimeTools(SilentLogger, MimeTypeDetector())
            val matrixService = MatrixService(SilentLogger, NotificationHub(), tmpDir)
            val transfer = MatrixMediaTransfer(matrixService, mimeTools, SilentLogger)

            assertEquals("image/png", mimeTools.getMimeTypeForFileName("secret.png"))
            assertEquals("pdf", mimeTools.getFileExtensionForMimeType("application/pdf; charset=utf-8"))
            assertEquals("png", transfer.resolveCacheExtension("../../weird name", "image/png"))

            val cacheDir = tmpDir.resolve("cache")
            val cachedFile = transfer.downloadMediaToCacheDir(
                mediaService = mediaService,
                cacheDir = cacheDir,
                eventId = eventId,
                displayName = "../../secret.png",
                encryptedFile = encryptedFile,
                mxcUrl = null,
                mimeTypeHint = "image/png",
                maxSize = 10L,
            ).getOrThrow()

            assertEquals(cacheDir.canonicalFile, cachedFile.canonicalFile.parentFile)
            assertTrue(cachedFile.name.endsWith(".png"))
            assertEquals("${MatrixMediaTransfer.sha256Hex(eventId.full)}.png", cachedFile.name)
            assertArrayEquals(pngBytes, cachedFile.readBytes())
            assertEquals(2, encryptedCalls)
            assertEquals(0, unencryptedCalls)

            // Second call returns cached file directly without calling MediaService again
            val secondHit = transfer.downloadMediaToCacheDir(
                mediaService = mediaService,
                cacheDir = cacheDir,
                eventId = eventId,
                displayName = "../../secret.png",
                encryptedFile = encryptedFile,
                mxcUrl = null,
                mimeTypeHint = "image/png",
                maxSize = 10L,
            ).getOrThrow()
            assertEquals(cachedFile, secondHit)
            assertEquals(2, encryptedCalls)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
