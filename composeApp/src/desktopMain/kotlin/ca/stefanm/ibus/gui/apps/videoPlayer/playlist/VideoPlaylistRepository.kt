package ca.stefanm.ibus.gui.apps.videoPlayer.playlist

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscodePaths
import ca.stefanm.ibus.lib.logging.Logger
import java.io.File
import javax.inject.Inject

/**
 * Manages app-saved video playlists under `<e39BaseFolder>/video/playlists/` (`.m3u`) and constructs
 * implicit playlists from folders (#8).
 */
@ApplicationScope
class VideoPlaylistRepository internal constructor(
    val playlistsDirectory: File,
    private val logger: Logger,
) {
    @Inject constructor(logger: Logger) : this(
        playlistsDirectory = File(ConfigurationStorage.e39BaseFolder, RELATIVE_FOLDER),
        logger = logger,
    )

    companion object {
        const val TAG = "VideoPlaylistRepository"
        const val RELATIVE_FOLDER = "video/playlists"
        const val DEFAULT_EXTENSION = "m3u"

        /** Sanitizes a user-entered playlist name into a safe `.m3u` filename stem. */
        fun sanitizePlaylistFileName(name: String): String {
            val trimmed = name.trim()
                .removeSuffix(".m3u8")
                .removeSuffix(".m3u")
                .removeSuffix(".M3U8")
                .removeSuffix(".M3U")
                .trim()
            val cleaned = trimmed.replace(Regex("""[/\\:*?"<>|]"""), "_").trim()
            return cleaned.ifEmpty { "Playlist" }
        }
    }

    /** Lists all `.m3u` / `.m3u8` files in [playlistsDirectory], sorted alphabetically. */
    fun listPlaylists(): List<File> {
        if (!playlistsDirectory.isDirectory) return emptyList()
        return playlistsDirectory.listFiles { file ->
            file.isFile && MimeTools.isPlaylistFileName(file.name)
        }?.sortedBy { it.name.lowercase() } ?: emptyList()
    }

    fun loadPlaylist(file: File, skipMissingFiles: Boolean = false): VideoPlaylist =
        M3uPlaylistCodec.parseFile(file, skipMissingFiles = skipMissingFiles)

    fun savePlaylist(file: File, playlist: VideoPlaylist) {
        M3uPlaylistCodec.writeFile(file, playlist)
    }

    /**
     * Creates a new `.m3u` playlist in [playlistsDirectory], appending a numeric suffix if a file
     * with the sanitized name already exists.
     */
    fun createPlaylist(name: String, initialItems: List<File> = emptyList()): File {
        playlistsDirectory.mkdirs()
        val stem = sanitizePlaylistFileName(name)
        var candidate = File(playlistsDirectory, "$stem.$DEFAULT_EXTENSION")
        var suffix = 2
        while (candidate.exists()) {
            candidate = File(playlistsDirectory, "${stem}_$suffix.$DEFAULT_EXTENSION")
            suffix++
        }
        val playlist = VideoPlaylist(
            name = candidate.nameWithoutExtension,
            items = initialItems,
            sourceKey = runCatching { candidate.canonicalPath }.getOrElse { candidate.absolutePath },
        )
        M3uPlaylistCodec.writeFile(candidate, playlist)
        logger.d(TAG, "Created playlist ${candidate.absolutePath} with ${initialItems.size} item(s)")
        return candidate
    }

    /** Appends [videoFile] to [playlistFile] and saves it back to disk. */
    fun appendToPlaylist(playlistFile: File, videoFile: File): VideoPlaylist {
        val current = if (playlistFile.isFile) {
            M3uPlaylistCodec.parseFile(playlistFile)
        } else {
            VideoPlaylist(name = playlistFile.nameWithoutExtension, items = emptyList())
        }
        val normalizedVideo = videoFile.toPath().toAbsolutePath().normalize().toFile()
        val updated = current.copy(items = current.items + normalizedVideo)
        M3uPlaylistCodec.writeFile(playlistFile, updated)
        return updated
    }

    /** Renames [playlistFile] within its parent directory and returns the new [File], or null on failure. */
    fun renamePlaylist(playlistFile: File, newName: String): File? {
        val parent = playlistFile.parentFile ?: return null
        val ext = playlistFile.extension.ifBlank { DEFAULT_EXTENSION }
        val stem = sanitizePlaylistFileName(newName)
        val target = File(parent, "$stem.$ext")
        if (target == playlistFile) return playlistFile
        if (target.exists()) return null
        return if (playlistFile.renameTo(target)) target else null
    }

    fun deletePlaylist(playlistFile: File): Boolean =
        runCatching { playlistFile.delete() }.getOrDefault(false)

    /**
     * Scans [folder] for video files (`FileType.Movie`), sorts them according to [sortMode], and
     * deduplicates adjacent `<basename>.small.mp4` copies whose original video is also in [folder]
     * (because playback automatically prefers the shrunk copy via [VideoPlaylist.preferShrunkCopy]).
     */
    fun buildFolderPlaylist(
        folder: File,
        mimeTools: MimeTools,
        sortMode: VideoFolderSortMode = VideoFolderSortMode.NAME_ASC,
    ): VideoPlaylist {
        val allMovies = folder.listFiles { file ->
            file.isFile && mimeTools.getFileTypeForFile(file) == FileType.Movie
        }?.toList() ?: emptyList()

        val shrunkPathsOwnedByOriginals = allMovies
            .filterNot { VideoTranscodePaths.isAlreadyShrunkName(it) }
            .map { VideoTranscodePaths.defaultAdjacentOutputFile(it).absolutePath }
            .toSet()

        val deduped = allMovies.filterNot { file ->
            VideoTranscodePaths.isAlreadyShrunkName(file) && file.absolutePath in shrunkPathsOwnedByOriginals
        }

        val sorted = when (sortMode) {
            VideoFolderSortMode.NAME_ASC -> deduped.sortedBy { it.name.lowercase() }
            VideoFolderSortMode.NAME_DESC -> deduped.sortedByDescending { it.name.lowercase() }
            VideoFolderSortMode.MODIFIED_DESC -> deduped.sortedByDescending { it.lastModified() }
            VideoFolderSortMode.MODIFIED_ASC -> deduped.sortedBy { it.lastModified() }
        }

        val folderKey = runCatching { folder.canonicalPath }.getOrElse { folder.absolutePath }
        return VideoPlaylist(
            name = folder.name.ifBlank { folder.absolutePath },
            items = sorted,
            startIndex = 0,
            repeatMode = RepeatMode.OFF,
            shuffle = false,
            sourceKey = "folder:$folderKey",
            preferShrunkCopy = true,
        )
    }
}
