package ca.stefanm.ibus.gui.apps.gallery.impl

import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import io.github.irgaly.kfswatch.KfsDirectoryWatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.random.Random

/**
 * Pure, crash-proof recursive media scanner & playlist cursor for automatic photo-frame /
 * screensaver slideshows (#200). Handles missing, unmounted, empty, or dynamically changing
 * NAS folders without throwing.
 */
object SlideshowMediaScanner {

    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts")

    data class ScanResult(
        val items: List<SlideshowMediaItem>,
        val existingFolderCount: Int,
        val missingFolders: List<String>,
    ) {
        val isEmpty: Boolean get() = items.isEmpty()
    }

    fun classifyFile(file: File): FileType? {
        if (!file.isFile || file.isHidden || file.name.startsWith(".")) return null
        val ext = file.extension.lowercase()
        return when (ext) {
            in IMAGE_EXTENSIONS -> FileType.Picture
            in VIDEO_EXTENSIONS -> FileType.Movie
            else -> null
        }
    }

    /**
     * Scans [rootFolders] cleanly (recursively if [recursive] is true), filtering by [mediaFilter]
     * and sorting by [sortMode]. Non-existent, unmounted, or unreadable directories are recorded
     * in [ScanResult.missingFolders] instead of failing.
     */
    fun scan(
        rootFolders: List<String>,
        recursive: Boolean,
        mediaFilter: SlideshowMediaFilter,
        sortMode: SlideshowSortMode,
        dateTakenProvider: ((File) -> Long)? = null,
        random: Random = Random.Default,
    ): ScanResult {
        val existing = mutableListOf<File>()
        val missing = mutableListOf<String>()
        for (raw in rootFolders) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val dir = File(trimmed)
            if (dir.isDirectory && dir.canRead()) {
                existing.add(dir)
            } else {
                missing.add(trimmed)
            }
        }

        val discovered = linkedMapOf<String, SlideshowMediaItem>()
        for (root in existing) {
            collectFromDirectory(
                dir = root,
                recursive = recursive,
                mediaFilter = mediaFilter,
                out = discovered,
                visitedCanonical = mutableSetOf(),
                maxDepth = 16,
            )
        }

        val sorted = sortItems(discovered.values.toList(), sortMode, dateTakenProvider, random)
        return ScanResult(
            items = sorted,
            existingFolderCount = existing.size,
            missingFolders = missing,
        )
    }

    private fun collectFromDirectory(
        dir: File,
        recursive: Boolean,
        mediaFilter: SlideshowMediaFilter,
        out: MutableMap<String, SlideshowMediaItem>,
        visitedCanonical: MutableSet<String>,
        maxDepth: Int,
    ) {
        if (maxDepth < 0) return
        val canonical = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
        if (!visitedCanonical.add(canonical)) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) {
                if (recursive && child.canRead()) {
                    collectFromDirectory(child, true, mediaFilter, out, visitedCanonical, maxDepth - 1)
                }
            } else {
                val type = classifyFile(child) ?: continue
                val include = when (mediaFilter) {
                    SlideshowMediaFilter.IMAGES_ONLY -> type == FileType.Picture
                    SlideshowMediaFilter.IMAGES_AND_VIDEO -> type == FileType.Picture || type == FileType.Movie
                }
                if (include) {
                    out.putIfAbsent(child.absolutePath, SlideshowMediaItem(child, type))
                }
            }
        }
    }

    internal fun sortItems(
        items: List<SlideshowMediaItem>,
        sortMode: SlideshowSortMode,
        dateTakenProvider: ((File) -> Long)? = null,
        random: Random = Random.Default,
    ): List<SlideshowMediaItem> = when (sortMode) {
        SlideshowSortMode.NO_SORT -> items
        SlideshowSortMode.SHUFFLE -> items.shuffled(random)
        SlideshowSortMode.ALPHABETIC -> items.sortedBy { it.file.name.lowercase() }
        SlideshowSortMode.ALPHABETIC_INV -> items.sortedByDescending { it.file.name.lowercase() }
        SlideshowSortMode.MODIFIED_DATE -> items.sortedBy { runCatching { it.file.lastModified() }.getOrDefault(0L) }
        SlideshowSortMode.MODIFIED_DATE_INV -> items.sortedByDescending { runCatching { it.file.lastModified() }.getOrDefault(0L) }
        SlideshowSortMode.DATE_TAKEN -> items.sortedBy { item ->
            dateTakenProvider?.invoke(item.file) ?: runCatching { item.file.lastModified() }.getOrDefault(0L)
        }
        SlideshowSortMode.DATE_TAKEN_INV -> items.sortedByDescending { item ->
            dateTakenProvider?.invoke(item.file) ?: runCatching { item.file.lastModified() }.getOrDefault(0L)
        }
    }

    /**
     * Emits an immediate [ScanResult], then re-emits whenever `KfsDirectoryWatcher` sees a
     * filesystem change in any existing root folder OR on the periodic [AutoSlideshowSettings.rescanIntervalSeconds]
     * timer (picking up newly mounted / unmounted NAS folders seamlessly).
     */
    fun watchAndScanFlow(
        settings: AutoSlideshowSettings,
        dateTakenProvider: ((File) -> Long)? = null,
    ): Flow<ScanResult> = callbackFlow {
        val watchedPaths = mutableSetOf<String>()
        val watcher = runCatching { KfsDirectoryWatcher(this) }.getOrNull()

        suspend fun syncWatcherTargets() {
            if (watcher == null) return
            val existingDirs = settings.rootFolders
                .map { File(it) }
                .filter { it.isDirectory && it.canRead() }
                .map { it.absolutePath }
                .toSet()

            val toAdd = existingDirs - watchedPaths
            val toRemove = watchedPaths - existingDirs
            for (p in toAdd) {
                runCatching { watcher.add(p); watchedPaths.add(p) }
            }
            for (p in toRemove) {
                runCatching { watcher.remove(p); watchedPaths.remove(p) }
            }
        }

        suspend fun emitScan() {
            syncWatcherTargets()
            val result = scan(
                rootFolders = settings.rootFolders,
                recursive = settings.recursive,
                mediaFilter = settings.mediaFilter,
                sortMode = settings.sortMode,
                dateTakenProvider = dateTakenProvider,
            )
            trySend(result)
        }

        emitScan()

        // Watch filesystem events (debounced slightly to coalesce batch NAS syncs)
        val watcherJob = if (watcher != null) {
            launch {
                runCatching {
                    watcher.onEventFlow.collect {
                        delay(500L)
                        emitScan()
                    }
                }
            }
        } else null

        // Periodic fallback rescan for newly mounted / unmounted NAS subdirectories
        val rescanMs = settings.rescanIntervalSeconds.coerceAtLeast(AutoSlideshowSettings.MIN_RESCAN_SECONDS) * 1000L
        val timerJob = launch {
            while (isActive) {
                delay(rescanMs)
                emitScan()
            }
        }

        awaitClose {
            watcherJob?.cancel()
            timerJob.cancel()
            if (watcher != null) {
                runCatching { watchedPaths.toList().forEach { p -> launch { runCatching { watcher.remove(p) } } } }
            }
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Pure looping playlist cursor that merges dynamic folder rescans without restarting the current
 * slide and gracefully skips files that disappeared from disk (#200).
 */
class SlideshowPlaylistCursor(
    private val fileExists: (File) -> Boolean = { it.isFile && it.canRead() },
) {
    private var items: List<SlideshowMediaItem> = emptyList()
    private var currentIndex: Int = 0

    val size: Int get() = items.size
    val index: Int get() = currentIndex
    val isEmpty: Boolean get() = items.isEmpty()

    fun current(): SlideshowMediaItem? {
        if (items.isEmpty()) return null
        val start = currentIndex.coerceIn(0, items.lastIndex)
        for (offset in items.indices) {
            val idx = (start + offset) % items.size
            if (fileExists(items[idx].file)) {
                currentIndex = idx
                return items[idx]
            }
        }
        return null
    }

    /**
     * Merges a freshly scanned playlist while preserving the currently displayed file's position
     * if it still exists (so background NAS rescans never jar the viewer).
     */
    fun updateItems(newItems: List<SlideshowMediaItem>) {
        val prevPath = items.getOrNull(currentIndex)?.file?.absolutePath
        items = newItems
        if (items.isEmpty()) {
            currentIndex = 0
            return
        }
        val preserved = prevPath?.let { p -> items.indexOfFirst { it.file.absolutePath == p } } ?: -1
        currentIndex = if (preserved >= 0) preserved else currentIndex.coerceIn(0, items.lastIndex)
    }

    /** Advances forward (wrapping around) to the next readable file, or null if none remain. */
    fun next(): SlideshowMediaItem? {
        if (items.isEmpty()) return null
        for (step in 1..items.size) {
            val idx = (currentIndex + step) % items.size
            if (fileExists(items[idx].file)) {
                currentIndex = idx
                return items[idx]
            }
        }
        return null
    }

    /** Moves backward (wrapping around) to the previous readable file, or null if none remain. */
    fun previous(): SlideshowMediaItem? {
        if (items.isEmpty()) return null
        for (step in 1..items.size) {
            val idx = (currentIndex - step + items.size) % items.size
            if (fileExists(items[idx].file)) {
                currentIndex = idx
                return items[idx]
            }
        }
        return null
    }
}
