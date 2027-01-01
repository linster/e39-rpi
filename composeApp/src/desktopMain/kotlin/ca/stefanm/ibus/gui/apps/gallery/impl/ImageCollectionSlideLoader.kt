package ca.stefanm.ibus.gui.apps.gallery.impl

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * On-demand, coalescing slide loader, lazy page fetcher, and next-slide prefetcher for an
 * [ActionSubject.ImageCollection] played in [ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen]
 * (#255, #286).
 *
 * Avoids downloading an entire remote collection (e.g. a large Immich album or full library)
 * before showing slide 1, lazily fetches additional pages on demand as playback approaches the
 * end of loaded items, keeps in-memory slide file references bounded with an LRU cache, skips
 * unreadable items gracefully, and prefetches the upcoming slide (and next page) in the background.
 */
class ImageCollectionSlideLoader(
    val collection: ActionSubject.ImageCollection,
    private val maxCachedFileRefs: Int = DEFAULT_MAX_CACHED_FILE_REFS,
) {
    companion object {
        const val DEFAULT_MAX_CACHED_FILE_REFS = 64
        private const val MAX_CONSECUTIVE_EMPTY_PAGES = 50
    }

    data class LoadedSlide(
        val index: Int,
        val total: Int,
        val item: ActionSubject.ActionFile,
        val media: SlideshowMediaItem,
        val isTotalApproximate: Boolean = false,
    ) {
        val counterText: String
            get() = if (isTotalApproximate) "${index + 1} / $total+" else "${index + 1} / $total"
        val displayName: String get() = item.displayName.ifBlank { media.file.name }
    }

    private val itemsLock = Any()
    private val loadedItems = mutableListOf<ActionSubject.ActionFile>().apply { addAll(collection.items) }
    private val pageMutex = Mutex()

    @Volatile
    private var hasMorePages: Boolean = collection.loadNextPage != null

    @Volatile
    private var totalCountHint: Int? = collection.totalCountHint

    private val cacheLock = Any()
    private val cached = object : LinkedHashMap<Int, File>(maxCachedFileRefs.coerceAtLeast(1), 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, File>?): Boolean =
            size > maxCachedFileRefs.coerceAtLeast(1)
    }
    private val inflight = ConcurrentHashMap<Int, CompletableDeferred<Result<File>>>()

    val size: Int get() = synchronized(itemsLock) { loadedItems.size }

    val hasMore: Boolean get() = hasMorePages

    /** Exact total once all pages are loaded, or the best-known total hint while paging. */
    val displayTotal: Int?
        get() {
            val loaded = size
            return if (!hasMorePages) {
                loaded
            } else {
                totalCountHint?.let { maxOf(it, loaded) }
            }
        }

    fun normalizeIndex(index: Int): Int {
        val n = size
        if (n <= 0) return 0
        return ((index % n) + n) % n
    }

    /**
     * Target index for stepping forward from [currentIndex]. When more pages remain to be fetched,
     * avoids wrapping prematurely so [resolveFirstAvailable] can lazily load the next page.
     */
    fun nextTargetIndex(currentIndex: Int): Int =
        if (hasMorePages) currentIndex + 1 else normalizeIndex(currentIndex + 1)

    /** Target index for stepping backward from [currentIndex]. */
    fun previousTargetIndex(currentIndex: Int): Int =
        normalizeIndex(currentIndex - 1)

    fun getCachedFile(index: Int): File? {
        val n = size
        if (n <= 0) return null
        val norm = normalizeIndex(index)
        val file = synchronized(cacheLock) { cached[norm] }
        return if (file != null && file.isFile && file.canRead()) {
            file
        } else {
            if (file != null) {
                synchronized(cacheLock) {
                    if (cached[norm] == file) cached.remove(norm)
                }
            }
            null
        }
    }

    /**
     * Lazily fetches additional pages via [ActionSubject.ImageCollection.loadNextPage] until
     * [targetIndex] is available in [loadedItems] or no more pages remain.
     */
    private suspend fun ensureIndexLoaded(targetIndex: Int): Boolean {
        if (targetIndex < size) return true
        val loader = collection.loadNextPage ?: run {
            hasMorePages = false
            return targetIndex < size
        }
        if (!hasMorePages) return targetIndex < size

        return pageMutex.withLock {
            var consecutiveEmptyPages = 0
            while (targetIndex >= size && hasMorePages) {
                val result = try {
                    withContext(Dispatchers.IO) { loader() }
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                val ok = result.fold(
                    onSuccess = { page ->
                        if (page.items.isNotEmpty()) {
                            synchronized(itemsLock) {
                                loadedItems.addAll(page.items)
                            }
                            consecutiveEmptyPages = 0
                        } else {
                            consecutiveEmptyPages += 1
                        }
                        page.totalCountHint?.let { hint ->
                            totalCountHint = maxOf(totalCountHint ?: 0, hint)
                        }
                        hasMorePages = page.hasMore && consecutiveEmptyPages < MAX_CONSECUTIVE_EMPTY_PAGES
                        true
                    },
                    onFailure = {
                        // Stop advancing on API/network error so playback can keep looping
                        // over already-loaded slides instead of spinning forever.
                        hasMorePages = false
                        false
                    },
                )
                if (!ok) break
            }
            targetIndex < size
        }
    }

    /** Materializes (or returns cached) [LoadedSlide] at [index], lazily fetching pages and coalescing concurrent calls. */
    suspend fun loadAt(index: Int): Result<LoadedSlide> {
        if (index >= size && hasMorePages) {
            ensureIndexLoaded(index)
        }
        if (size <= 0) return Result.failure(IllegalStateException("Image collection is empty"))
        val norm = normalizeIndex(index)
        val item = synchronized(itemsLock) { loadedItems[norm] }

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

        result.onSuccess { file ->
            synchronized(cacheLock) {
                cached[norm] = file
            }
        }
        fresh.complete(result)
        return result.map { file -> toLoadedSlide(norm, item, file) }
    }

    /**
     * Resolves the first loadable slide starting at [startIndex], stepping by [step] (`+1` or `-1`)
     * so a single corrupt or offline asset skips cleanly instead of stalling playback, and lazily
     * loading subsequent pages when stepping forward past the currently loaded items.
     */
    suspend fun resolveFirstAvailable(startIndex: Int, step: Int = 1): LoadedSlide? {
        if (size == 0 && hasMorePages) {
            ensureIndexLoaded(0)
        }
        if (size <= 0) return null

        if (step >= 0) {
            val effectiveStart = when {
                startIndex < 0 -> normalizeIndex(startIndex)
                startIndex >= size -> {
                    ensureIndexLoaded(startIndex)
                    if (startIndex < size) startIndex else normalizeIndex(startIndex)
                }
                else -> startIndex
            }

            var candidate = effectiveStart
            while (true) {
                if (candidate >= size) {
                    if (!hasMorePages) break
                    ensureIndexLoaded(candidate)
                    if (candidate >= size) break
                }
                val loaded = loadAt(candidate).getOrNull()
                if (loaded != null) return loaded
                candidate += 1
            }

            val wrapLimit = effectiveStart.coerceAtMost(size)
            for (wrapCandidate in 0 until wrapLimit) {
                val loaded = loadAt(wrapCandidate).getOrNull()
                if (loaded != null) return loaded
            }
            return null
        } else {
            val n = size
            for (offset in 0 until n) {
                val candidate = normalizeIndex(startIndex - offset)
                val loaded = loadAt(candidate).getOrNull()
                if (loaded != null) return loaded
            }
            return null
        }
    }

    /**
     * Triggers a best-effort background prefetch for [index] (including fetching the next page
     * when [index] crosses the current page boundary) if not already cached or in flight.
     */
    fun prefetch(scope: CoroutineScope, index: Int) {
        if (size <= 1 && !hasMorePages) return
        if (index >= 0 && index < size) {
            if (getCachedFile(index) != null || inflight.containsKey(index)) return
        }
        scope.launch(Dispatchers.IO) {
            loadAt(index)
        }
    }

    private fun toLoadedSlide(index: Int, item: ActionSubject.ActionFile, file: File): LoadedSlide {
        val type = SlideshowMediaScanner.classifyFile(file) ?: FileType.Picture
        val loadedCount = size
        val exactOrHint = displayTotal
        val total = exactOrHint ?: loadedCount
        val approx = exactOrHint == null && hasMorePages
        return LoadedSlide(
            index = index,
            total = total,
            item = item,
            media = SlideshowMediaItem(file = file, type = type),
            isTotalApproximate = approx,
        )
    }
}
