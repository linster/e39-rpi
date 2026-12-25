package ca.stefanm.ibus.lib.immich

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Bounded in-memory LRU cache for decoded Immich thumbnails & preview bitmaps.
 *
 * Uses Skia (`org.jetbrains.skia.Image.makeFromEncoded`) so Immich's native WebP, JPEG, and PNG
 * responses all decode cleanly on JVM Desktop without extra ImageIO plugins. Concurrent requests
 * for the same `(assetId, size)` coalesce onto a single network call.
 */
@ApplicationScope
class ImmichThumbnailCache @Inject constructor(
    private val immichClient: ImmichClient,
    private val logger: Logger,
) {
    companion object {
        const val TAG = "ImmichThumbnailCache"
        private const val MAX_THUMBNAILS = 72
        private const val MAX_PREVIEWS = 10
    }

    private data class CacheKey(val assetId: String, val size: ImmichThumbnailSize)

    private val lock = Any()
    private val thumbnailLru = object : LinkedHashMap<String, ImageBitmap>(MAX_THUMBNAILS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > MAX_THUMBNAILS
    }
    private val previewLru = object : LinkedHashMap<String, ImageBitmap>(MAX_PREVIEWS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > MAX_PREVIEWS
    }
    private val inflight = ConcurrentHashMap<CacheKey, CompletableDeferred<ImageBitmap?>>()

    fun getCached(assetId: String, size: ImmichThumbnailSize): ImageBitmap? = synchronized(lock) {
        when (size) {
            ImmichThumbnailSize.THUMBNAIL -> thumbnailLru[assetId]
            ImmichThumbnailSize.PREVIEW -> previewLru[assetId]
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

        val loaded: ImageBitmap? = try {
            immichClient.fetchAssetThumbnail(assetId, size).fold(
                onSuccess = { bytes ->
                    withContext(Dispatchers.Default) {
                        runCatching {
                            SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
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
