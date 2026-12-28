package ca.stefanm.ibus.gui.apps.videoPlayer.playlist

import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscodePaths
import java.io.File
import kotlin.random.Random

/** Playlist repeat behavior for [VideoPlaylist]. */
enum class RepeatMode(val shortLabel: String, val displayLabel: String) {
    OFF("➡ ", "Off"),
    ALL("🔁 ", "Repeat All"),
    ONE("🔂 ", "Repeat One");

    fun next(isMultiItem: Boolean): RepeatMode = if (isMultiItem) {
        when (this) {
            OFF -> ALL
            ALL -> ONE
            ONE -> OFF
        }
    } else {
        when (this) {
            OFF -> ONE
            ALL, ONE -> OFF
        }
    }
}

/** Sort order when constructing an implicit playlist from a folder of videos. */
enum class VideoFolderSortMode(val displayName: String) {
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    MODIFIED_DESC("Newest First"),
    MODIFIED_ASC("Oldest First"),
}

/**
 * Unified immutable playlist model fed by `.m3u`/`.m3u8` files, folders, app-managed playlists,
 * and single-file video launches (#8).
 */
data class VideoPlaylist(
    val name: String,
    val items: List<File>,
    val startIndex: Int = 0,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffle: Boolean = false,
    /** Stable key (e.g. canonical `.m3u` or folder path) used for resume-position persistence. */
    val sourceKey: String? = null,
    /** Optional `#EXTINF` display titles keyed by item [File]. */
    val itemTitles: Map<File, String> = emptyMap(),
    /**
     * When true, playback automatically prefers an existing readable adjacent
     * `<basename>.small.mp4` copy without showing a modal prompt between tracks.
     */
    val preferShrunkCopy: Boolean = true,
) {
    val isMultiItem: Boolean get() = items.size > 1

    fun titleFor(index: Int): String {
        val file = items.getOrNull(index) ?: return ""
        return itemTitles[file]?.takeIf { it.isNotBlank() } ?: file.name
    }

    fun clampedStartIndex(): Int =
        if (items.isEmpty()) 0 else startIndex.coerceIn(0, items.lastIndex)

    companion object {
        fun singleFile(
            file: File,
            loop: Boolean = false,
        ): VideoPlaylist = VideoPlaylist(
            name = file.name,
            items = listOf(file),
            startIndex = 0,
            repeatMode = if (loop) RepeatMode.ONE else RepeatMode.OFF,
            shuffle = false,
            sourceKey = null,
            preferShrunkCopy = false,
        )
    }
}

/** Pure playback-order and track-transition logic for [VideoPlaylist]. */
object VideoPlaylistNavigator {

    /** Pressing Previous after this threshold restarts the current video instead of skipping back. */
    const val PREV_RESTART_THRESHOLD_MS = 3_000.0

    /**
     * Builds the ordered list of track indices (`0 until size`).
     * When [shuffle] is true, [currentIndex] is placed first so toggling shuffle mid-playback
     * never unexpectedly jumps away from the currently playing track.
     */
    fun buildPlayOrder(
        size: Int,
        currentIndex: Int = 0,
        shuffle: Boolean = false,
        random: Random = Random.Default,
    ): List<Int> {
        if (size <= 0) return emptyList()
        if (!shuffle || size == 1) return (0 until size).toList()
        val safeCurrent = currentIndex.coerceIn(0, size - 1)
        val remaining = (0 until size).filter { it != safeCurrent }.shuffled(random)
        return listOf(safeCurrent) + remaining
    }

    /**
     * Computes the next track index after [currentIndex], or `null` if playback should stop.
     *
     * When [manualSkip] is true, [RepeatMode.ONE] still advances to the next track so the user
     * can manually skip out of a looped clip; when false (natural playback end), [RepeatMode.ONE]
     * stays on [currentIndex].
     */
    fun nextIndex(
        currentIndex: Int,
        size: Int,
        repeatMode: RepeatMode,
        playOrder: List<Int>,
        manualSkip: Boolean,
    ): Int? {
        if (size <= 0) return null
        if (!manualSkip && repeatMode == RepeatMode.ONE) {
            return currentIndex.coerceIn(0, size - 1)
        }
        val order = effectiveOrder(size, playOrder)
        val pos = order.indexOf(currentIndex)
        if (pos < 0) return order.firstOrNull()
        val nextPos = pos + 1
        return when {
            nextPos < order.size -> order[nextPos]
            repeatMode == RepeatMode.ALL -> order.first()
            else -> null
        }
    }

    /**
     * Computes the action for Previous Track:
     * - If [currentTimeMs] > [PREV_RESTART_THRESHOLD_MS], returns [PrevAction.RestartCurrent].
     * - Otherwise returns [PrevAction.GoToIndex] for the previous track (wrapping on [RepeatMode.ALL]),
     *   or [PrevAction.RestartCurrent] if already at the beginning with repeat off.
     */
    fun prevAction(
        currentIndex: Int,
        size: Int,
        repeatMode: RepeatMode,
        playOrder: List<Int>,
        currentTimeMs: Double,
    ): PrevAction {
        if (size <= 0) return PrevAction.RestartCurrent
        if (currentTimeMs > PREV_RESTART_THRESHOLD_MS) {
            return PrevAction.RestartCurrent
        }
        val order = effectiveOrder(size, playOrder)
        val pos = order.indexOf(currentIndex)
        if (pos < 0) return PrevAction.RestartCurrent
        val prevPos = pos - 1
        return when {
            prevPos >= 0 -> PrevAction.GoToIndex(order[prevPos])
            repeatMode == RepeatMode.ALL && order.size > 1 -> PrevAction.GoToIndex(order.last())
            else -> PrevAction.RestartCurrent
        }
    }

    sealed interface PrevAction {
        data object RestartCurrent : PrevAction
        data class GoToIndex(val index: Int) : PrevAction
    }

    /**
     * Resolves the file to actually hand to ComposeMediaPlayer.
     * When [preferShrunkCopy] is true and an adjacent readable non-empty `<basename>.small.mp4`
     * exists, returns that copy without prompting.
     */
    fun resolvePlayableFile(file: File, preferShrunkCopy: Boolean): File {
        if (!preferShrunkCopy || VideoTranscodePaths.isAlreadyShrunkName(file)) {
            return file
        }
        val shrunk = VideoTranscodePaths.defaultAdjacentOutputFile(file)
        return if (shrunk.isFile && shrunk.canRead() && shrunk.length() > 0L) {
            shrunk
        } else {
            file
        }
    }

    /**
     * Formats the VideoPlayerScreen header line for a playlist item.
     */
    fun formatHeader(playlist: VideoPlaylist, currentIndex: Int, shuffle: Boolean): String {
        val title = playlist.titleFor(currentIndex)
        if (!playlist.isMultiItem) return title
        val shuffleTag = if (shuffle) " [🔀]" else ""
        return "[${currentIndex + 1}/${playlist.items.size}]$shuffleTag $title"
    }

    /**
     * Parses ComposeMediaPlayer `durationText` (`"mm:ss"` or `"hh:mm:ss"`) into milliseconds,
     * returning `null` if unavailable or zero.
     */
    fun parseDurationTextMs(durationText: String): Long? {
        val parts = durationText.trim().split(':').mapNotNull { it.toLongOrNull() }
        val totalSeconds = when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> return null
        }
        return if (totalSeconds > 0L) totalSeconds * 1000L else null
    }

    private fun effectiveOrder(size: Int, playOrder: List<Int>): List<Int> =
        if (playOrder.size == size) playOrder else (0 until size).toList()
}
