package ca.stefanm.ibus.gui.apps.actionRouter.actions

import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools

/**
 * Classifies an [ActionSubject.ActionFile] into [FileType] without downloading remote files.
 *
 * Uses [MimeTools] directly for local [ActionSubject.FileManagerFile]s, and falls back to
 * `mimeTypeHint` + filename extension for remote subjects ([ActionSubject.MatrixFile],
 * [ActionSubject.ImmichAssetFile]).
 */
object ActionFileTypes {

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "heif", "heic", "tif", "tiff")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "mov", "avi", "webm", "m4v", "flv", "wmv", "mpeg", "mpg", "ts")
    private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "ogg", "opus", "wav", "m4a", "aac", "wma")
    private val ARCHIVE_EXTENSIONS = setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar")

    fun resolve(subject: ActionSubject.ActionFile, mimeTools: MimeTools): FileType {
        if (subject is ActionSubject.FileManagerFile && subject.file.isFile) {
            val detected = mimeTools.getFileTypeForFile(subject.file)
            if (detected != FileType.Unknown && detected != FileType.Other) {
                return detected
            }
        }
        return fromHintOrName(subject.mimeTypeHint, subject.displayName)
    }

    fun fromHintOrName(mimeTypeHint: String?, displayName: String): FileType {
        val mime = mimeTypeHint?.trim()?.lowercase().orEmpty()
        when {
            MimeTools.isPlaylistMimeType(mime) -> return FileType.Playlist
            mime == "application/pdf" -> return FileType.PDF
            mime.startsWith("image/") -> return FileType.Picture
            mime.startsWith("video/") -> return FileType.Movie
            mime.startsWith("audio/") -> return FileType.Audio
            mime == "application/zip" ||
                mime == "application/x-tar" ||
                mime == "application/gzip" ||
                mime == "application/x-bzip2" ||
                mime == "application/x-xz" ||
                mime == "application/x-7z-compressed" -> return FileType.Archive
            mime.startsWith("text/") -> return FileType.TextFile
        }

        if (MimeTools.isPlaylistFileName(displayName)) {
            return FileType.Playlist
        }
        val ext = displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return when (ext) {
            "pdf" -> FileType.PDF
            in IMAGE_EXTENSIONS -> FileType.Picture
            in VIDEO_EXTENSIONS -> FileType.Movie
            in AUDIO_EXTENSIONS -> FileType.Audio
            in ARCHIVE_EXTENSIONS -> FileType.Archive
            "txt", "md", "log", "json", "conf" -> FileType.TextFile
            else -> FileType.Unknown
        }
    }
}
