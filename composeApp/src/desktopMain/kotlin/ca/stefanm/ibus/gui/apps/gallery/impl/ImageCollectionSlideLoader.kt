package ca.stefanm.ibus.gui.apps.gallery.impl

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * On-demand, coalescing slide loader and next-slide prefetcher for an
 * [ActionSubject.ImageCollection] played in [ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen]
 * (#255).
 *
 * Avoids downloading an entire remote collection (e.g. a large Immich album) before showing
 * slide 1, caches materialized local files for the session, skips unreadable items gracefully,
 * and prefetches the upcoming slide in the background.
 */
class ImageCollectionSlideLoader(
    val collection: ActionSubject.ImageCollection,
) {
    data class LoadedSlide(
        val index: Int,
        val total: Int,
        val item: ActionSubject.ActionFile,
        val media: SlideshowMediaItem,
    ) {
        val counterText: String get() = "${index + 1} / $total"
        val displayName: String get() = item.displayName.ifBlank { media.file.name }
    }

    val size: Int get() = collection.items.size

    private val cached = ConcurrentHashMap<Int, File>()
    private val inflight = ConcurrentHashMap<Int, CompletableDeferred<Result<File>>>()

    fun normalizeIndex(index: Int): Int {
        val n = size
        if (n <= 0) return 0
        return ((index % n) + n) % n
    }

    fun getCachedFile(index: Int): File? {
        val norm = normalizeIndex(index)
        val file = cached[norm]
        return if (file != null && file.isFile && file.canRead()) {
            file
        } else {
            if (file != null) cached.remove(norm, file)
            null
        }
    }

    /** Materializes (or returns cached) [LoadedSlide] at [index], coalescing concurrent calls. */
    suspend fun loadAt(index: Int): Result<LoadedSlide> {
        if (size <= 0) return Result.failure(IllegalStateException("Image collection is empty"))
        val norm = normalizeIndex(index)
        val item = collection.items[norm]

        getCachedFile(norm)?.let { file ->
            return Result.success(toLoadedSlide(norm, item, file))
        }

        val fresh = CompletableDeferred<Result<File>>()
        val existing = inflight.putIfAbsent(norm, fresh)
        if (existing != null) {
            return existing.await().map { file -> toLoadedSlide(norm, item, file) }
        }

        val result = try {
            withContext(Dispatchers.IO) {
                item.materializeToFile().mapCatching { file ->
                    if (!file.isFile || !file.canRead()) {
                        error("Materialized file is not readable: ${file.path}")
                    }
                    file
                }
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            inflight.remove(norm, fresh)
        }

        result.onSuccess { file -> cached[norm] = file }
        fresh.complete(result)
        return result.map { file -> toLoadedSlide(norm, item, file) }
    }

    /**
     * Resolves the first loadable slide starting at [startIndex], stepping by [step] (`+1` or `-1`)
     * so a single corrupt or offline asset skips cleanly instead of stalling playback.
     */
    suspend fun resolveFirstAvailable(startIndex: Int, step: Int = 1): LoadedSlide? {
        val n = size
        if (n <= 0) return null
        val dir = if (step >= 0) 1 else -1
        for (offset in 0 until n) {
            val candidate = normalizeIndex(startIndex + offset * dir)
            val loaded = loadAt(candidate).getOrNull()
            if (loaded != null) return loaded
        }
        return null
    }

    /** Triggers a best-effort background prefetch for [index] if not already cached or in flight. */
    fun prefetch(scope: CoroutineScope, index: Int) {
        if (size <= 1) return
        val norm = normalizeIndex(index)
        if (getCachedFile(norm) != null || inflight.containsKey(norm)) return
        scope.launch(Dispatchers.IO) {
            loadAt(norm)
        }
    }

    private fun toLoadedSlide(index: Int, item: ActionSubject.ActionFile, file: File): LoadedSlide {
        val type = SlideshowMediaScanner.classifyFile(file) ?: FileType.Picture
        return LoadedSlide(
            index = index,
            total = size,
            item = item,
            media = SlideshowMediaItem(file = file, type = type),
        )
    }
}
