package ca.stefanm.ibus.gui.apps.videoPlayer.playlist

import java.io.File
import java.net.URI
import java.nio.charset.StandardCharsets

/**
 * Parser and serializer for standard `.m3u` / `.m3u8` video playlists (#8).
 *
 * Relative entries are resolved against the `.m3u` file's parent directory so USB playlists
 * remain portable across desktop and Raspberry Pi mount points.
 */
object M3uPlaylistCodec {

    private const val EXTM3U_HEADER = "#EXTM3U"
    private const val EXTINF_PREFIX = "#EXTINF:"

    /**
     * Parses an `.m3u` / `.m3u8` file on disk.
     *
     * @param skipMissingFiles when true, entries whose resolved path does not exist on disk are omitted.
     */
    fun parseFile(
        file: File,
        skipMissingFiles: Boolean = false,
    ): VideoPlaylist {
        val content = file.readText(StandardCharsets.UTF_8)
        val playlistName = file.nameWithoutExtension.ifBlank { file.name }
        val canonicalKey = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        return parse(
            content = content,
            baseDirectory = file.parentFile,
            playlistName = playlistName,
            sourceKey = canonicalKey,
            skipMissingFiles = skipMissingFiles,
        )
    }

    /**
     * Parses raw `.m3u` / `.m3u8` text into a [VideoPlaylist].
     */
    fun parse(
        content: String,
        baseDirectory: File?,
        playlistName: String,
        sourceKey: String? = null,
        skipMissingFiles: Boolean = false,
    ): VideoPlaylist {
        val cleaned = content.removePrefix("\uFEFF")
        val items = mutableListOf<File>()
        val titles = linkedMapOf<File, String>()
        var pendingTitle: String? = null

        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#")) {
                if (line.startsWith(EXTINF_PREFIX, ignoreCase = true)) {
                    val commaIdx = line.indexOf(',')
                    if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                        val parsedTitle = line.substring(commaIdx + 1).trim()
                        if (parsedTitle.isNotEmpty()) {
                            pendingTitle = parsedTitle
                        }
                    }
                }
                continue
            }

            val resolved = resolveEntry(line, baseDirectory)
            if (resolved == null) {
                pendingTitle = null
                continue
            }

            if (skipMissingFiles && !resolved.isFile) {
                pendingTitle = null
                continue
            }

            items.add(resolved)
            pendingTitle?.let { titles[resolved] = it }
            pendingTitle = null
        }

        return VideoPlaylist(
            name = playlistName,
            items = items,
            startIndex = 0,
            repeatMode = RepeatMode.OFF,
            shuffle = false,
            sourceKey = sourceKey,
            itemTitles = titles,
            preferShrunkCopy = true,
        )
    }

    /**
     * Serializes [playlist] to UTF-8 `#EXTM3U` text.
     *
     * When [baseDirectory] is provided and an entry resides under [baseDirectory], writes a
     * forward-slash relative path for USB portability; otherwise writes the normalized absolute path.
     */
    fun format(
        playlist: VideoPlaylist,
        baseDirectory: File? = null,
    ): String = buildString {
        appendLine(EXTM3U_HEADER)
        val normalizedBase = baseDirectory?.toPath()?.toAbsolutePath()?.normalize()
        for (item in playlist.items) {
            val title = playlist.itemTitles[item]?.takeIf { it.isNotBlank() }
            if (title != null) {
                append(EXTINF_PREFIX)
                append("-1,")
                appendLine(title.replace('\r', ' ').replace('\n', ' '))
            }
            val itemPath = item.toPath().toAbsolutePath().normalize()
            val entryText = if (normalizedBase != null && itemPath.startsWith(normalizedBase)) {
                normalizedBase.relativize(itemPath).toString().replace(File.separatorChar, '/')
            } else {
                itemPath.toString()
            }
            appendLine(entryText)
        }
    }

    /** Writes [playlist] to [file], creating parent directories if needed. */
    fun writeFile(file: File, playlist: VideoPlaylist) {
        file.parentFile?.mkdirs()
        file.writeText(format(playlist, baseDirectory = file.parentFile), StandardCharsets.UTF_8)
    }

    private fun resolveEntry(entry: String, baseDirectory: File?): File? {
        val lower = entry.lowercase()
        // Ignore remote stream URLs; VideoPlayerScreen plays local files via PlatformFile.
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("rtsp://")) {
            return null
        }

        val rawFile = if (lower.startsWith("file:")) {
            runCatching { File(URI(entry)) }.getOrNull() ?: return null
        } else {
            // Support Windows-style backslashes in USB playlists exported on Windows.
            val normalizedPath = if (File.separatorChar == '/') entry.replace('\\', '/') else entry
            val candidate = File(normalizedPath)
            if (candidate.isAbsolute || baseDirectory == null) {
                candidate
            } else {
                File(baseDirectory, normalizedPath)
            }
        }

        return rawFile.toPath().toAbsolutePath().normalize().toFile()
    }
}
