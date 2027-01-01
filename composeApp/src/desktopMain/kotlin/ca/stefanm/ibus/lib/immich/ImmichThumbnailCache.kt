package ca.stefanm.ibus.lib.immich

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Bounded in-memory LRU cache for decoded Immich thumbnails & preview bitmaps.
 *
 * Uses Skia (`org.jetbrains.skia.Image.makeFromEncoded`) so Immich's native WebP, JPEG, and PNG
 * responses all decode cleanly on JVM Desktop without extra ImageIO plugins. Concurrent requests
 * for the same `(assetId, size)` coalesce onto a single network call.
 *
 * Capacities and maximum decoded pixel dimensions scale down automatically on low-memory devices
 * (`MachineType.CARDPUTER_ZERO`, 512 MB) via [ImmichVideoBufferProfile] so decoded Skia bitmaps
 * leave ample native RAM for GStreamer video playback (#285).
 */
@ApplicationScope
class ImmichThumbnailCache internal constructor(
    private val immichClient: ImmichClient,
    private val logger: Logger,
    val maxThumbnails: Int = ImmichVideoBufferProfile.STANDARD_MAX_THUMBNAILS,
    val maxPreviews: Int = ImmichVideoBufferProfile.STANDARD_MAX_PREVIEWS,
    val maxThumbnailDecodePx: Int = 0,
    val maxPreviewDecodePx: Int = 0,
) {
    @Inject
    constructor(
        immichClient: ImmichClient,
        bufferProfile: ImmichVideoBufferProfile,
        logger: Logger,
    ) : this(
        immichClient = immichClient,
        logger = logger,
        maxThumbnails = bufferProfile.maxCachedThumbnails,
        maxPreviews = bufferProfile.maxCachedPreviews,
        maxThumbnailDecodePx = bufferProfile.maxThumbnailDecodePx,
        maxPreviewDecodePx = bufferProfile.maxPreviewDecodePx,
    )

    companion object {
        const val TAG = "ImmichThumbnailCache"

        /**
         * Decodes encoded image bytes into an [ImageBitmap], downscaling on the fly when
         * [maxDimPx] > 0 and either dimension exceeds [maxDimPx] so 512 MB devices never pin
         * multi-megabyte full-resolution previews in native Skia RAM (#285).
         */
        internal fun decodeBoundedBitmap(bytes: ByteArray, maxDimPx: Int): ImageBitmap {
            SkiaImage.makeFromEncoded(bytes).use { decoded ->
                val srcW = decoded.width
                val srcH = decoded.height
                if (maxDimPx <= 0 || (srcW <= maxDimPx && srcH <= maxDimPx) || srcW <= 0 || srcH <= 0) {
                    return decoded.toComposeImageBitmap()
                }
                val scale = maxDimPx.toFloat() / maxOf(srcW, srcH).toFloat()
                val dstW = (srcW * scale).toInt().coerceAtLeast(1)
                val dstH = (srcH * scale).toInt().coerceAtLeast(1)
                val target = Bitmap()
                target.allocPixels(ImageInfo.makeN32Premul(dstW, dstH))
                Canvas(target).use { canvas ->
                    canvas.drawImageRect(
                        decoded,
                        Rect.makeWH(srcW.toFloat(), srcH.toFloat()),
                        Rect.makeWH(dstW.toFloat(), dstH.toFloat()),
                        SamplingMode.LINEAR,
                        null,
                        true,
                    )
                }
                target.setImmutable()
                return target.asComposeImageBitmap()
            }
        }
    }

    private data class CacheKey(val assetId: String, val size: ImmichThumbnailSize)

    private val lock = Any()
    private val thumbnailLru = object : LinkedHashMap<String, ImageBitmap>(maxThumbnails.coerceAtLeast(1), 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > maxThumbnails.coerceAtLeast(1)
    }
    private val previewLru = object : LinkedHashMap<String, ImageBitmap>(maxPreviews.coerceAtLeast(1), 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > maxPreviews.coerceAtLeast(1)
    }
    private val inflight = ConcurrentHashMap<CacheKey, CompletableDeferred<ImageBitmap?>>()

    fun getCached(assetId: String, size: ImmichThumbnailSize): ImageBitmap? = synchronized(lock) {
        when (size) {
            ImmichThumbnailSize.THUMBNAIL -> thumbnailLru[assetId]
            ImmichThumbnailSize.PREVIEW -> previewLru[assetId]
        }
    }

    /** Releases full-size decoded preview bitmaps while keeping lightweight grid thumbnails (#285). */
    fun trimPreviews() {
        synchronized(lock) {
            previewLru.clear()
        }
    }

    fun clear() {
        synchronized(lock) {
            thumbnailLru.clear()
            previewLru.clear()
        }
    }

    suspend fun getOrLoad(
        assetId: String,
        size: ImmichThumbnailSize = ImmichThumbnailSize.THUMBNAIL,
    ): ImageBitmap? {
        getCached(assetId, size)?.let { return it }

        val key = CacheKey(assetId, size)
        val newDeferred = CompletableDeferred<ImageBitmap?>()
        val existing = inflight.putIfAbsent(key, newDeferred)
        if (existing != null) {
            return existing.await()
        }

        val maxDimPx = when (size) {
            ImmichThumbnailSize.THUMBNAIL -> maxThumbnailDecodePx
            ImmichThumbnailSize.PREVIEW -> maxPreviewDecodePx
        }

        val loaded: ImageBitmap? = try {
            immichClient.fetchAssetThumbnail(assetId, size).fold(
                onSuccess = { bytes ->
                    withContext(Dispatchers.Default) {
                        runCatching {
                            decodeBoundedBitmap(bytes, maxDimPx)
                        }.onFailure { err ->
                            logger.w(TAG, "Failed decoding Immich $size for $assetId: ${err.message}")
                        }.getOrNull()
                    }
                },
                onFailure = { err ->
                    logger.w(TAG, "Failed fetching Immich $size for $assetId: ${err.message}")
                    null
                },
            )
        } finally {
            inflight.remove(key, newDeferred)
        }

        if (loaded != null) {
            synchronized(lock) {
                when (size) {
                    ImmichThumbnailSize.THUMBNAIL -> thumbnailLru[assetId] = loaded
                    ImmichThumbnailSize.PREVIEW -> previewLru[assetId] = loaded
                }
            }
        }
        newDeferred.complete(loaded)
        return loaded
    }
}
