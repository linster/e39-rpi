package ca.stefanm.ibus.gui.apps.archiver.engine

import ca.stefanm.ibus.configuration.ConfigurationStorage
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure path, format detection, Zip Slip safety, and display formatting helpers
 * for the file archiver / compressor app (#260).
 */
object ArchivePaths {

    private val COMPOUND_EXTENSIONS = listOf(
        ".tar.gz" to DetectedArchiveKind.TAR_GZ,
        ".tar.bz2" to DetectedArchiveKind.TAR_BZ2,
        ".tar.xz" to DetectedArchiveKind.TAR_XZ,
    )

    private val SINGLE_EXTENSIONS = mapOf(
        "zip" to DetectedArchiveKind.ZIP,
        "tar" to DetectedArchiveKind.TAR,
        "tgz" to DetectedArchiveKind.TAR_GZ,
        "tbz2" to DetectedArchiveKind.TAR_BZ2,
        "tbz" to DetectedArchiveKind.TAR_BZ2,
        "txz" to DetectedArchiveKind.TAR_XZ,
        "gz" to DetectedArchiveKind.GZIP_SINGLE,
        "bz2" to DetectedArchiveKind.BZIP2_SINGLE,
        "xz" to DetectedArchiveKind.XZ_SINGLE,
    )

    /** Detects supported archive kind purely from filename and optional MIME type hint (no I/O). */
    fun detectArchiveKind(fileName: String, mimeTypeHint: String? = null): DetectedArchiveKind? {
        val lowerName = fileName.trim().lowercase(Locale.ROOT)
        for ((suffix, kind) in COMPOUND_EXTENSIONS) {
            if (lowerName.endsWith(suffix) && lowerName.length > suffix.length) {
                return kind
            }
        }
        val ext = lowerName.substringAfterLast('.', missingDelimiterValue = "")
        SINGLE_EXTENSIONS[ext]?.let { return it }

        val mime = mimeTypeHint?.trim()?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim().orEmpty()
        return when (mime) {
            "application/zip", "application/x-zip-compressed" -> DetectedArchiveKind.ZIP
            "application/x-tar", "application/tar" -> DetectedArchiveKind.TAR
            "application/x-compressed-tar" -> DetectedArchiveKind.TAR_GZ
            "application/x-bzip-compressed-tar", "application/x-bzip2-compressed-tar" -> DetectedArchiveKind.TAR_BZ2
            "application/x-xz-compressed-tar" -> DetectedArchiveKind.TAR_XZ
            "application/gzip", "application/x-gzip" -> DetectedArchiveKind.GZIP_SINGLE
            "application/x-bzip2", "application/x-bzip" -> DetectedArchiveKind.BZIP2_SINGLE
            "application/x-xz" -> DetectedArchiveKind.XZ_SINGLE
            else -> null
        }
    }

    /** True when the built-in pure-JVM [ArchiveService] can inspect and extract this archive. */
    fun isSupportedForExtract(fileName: String, mimeTypeHint: String? = null): Boolean =
        detectArchiveKind(fileName, mimeTypeHint) != null

    /**
     * Detects archive kind using filename/MIME first, then falls back to inspecting
     * magic header bytes on disk (useful for cached remote files with generic extensions).
     */
    fun detectArchiveKindWithSniffing(
        file: File,
        displayName: String = file.name,
        mimeTypeHint: String? = null,
    ): DetectedArchiveKind? {
        detectArchiveKind(displayName, mimeTypeHint)?.let { return it }
        detectArchiveKind(file.name, null)?.let { return it }
        if (!file.isFile || !file.canRead() || file.length() < 4L) return null

        val header = ByteArray(512)
        val bytesRead = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)
        if (bytesRead < 4) return null

        // ZIP local file header or empty archive EOCD: PK\x03\x04 / PK\x05\x06
        if (header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
            ((header[2] == 0x03.toByte() && header[3] == 0x04.toByte()) ||
                (header[2] == 0x05.toByte() && header[3] == 0x06.toByte()))
        ) {
            return DetectedArchiveKind.ZIP
        }
        // GZIP magic: 1F 8B
        if (header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte()) {
            return DetectedArchiveKind.GZIP_SINGLE
        }
        // BZIP2 magic: 'B' 'Z' 'h'
        if (header[0] == 'B'.code.toByte() && header[1] == 'Z'.code.toByte() && header[2] == 'h'.code.toByte()) {
            return DetectedArchiveKind.BZIP2_SINGLE
        }
        // XZ magic: FD 37 7A 58 5A 00
        if (bytesRead >= 6 &&
            header[0] == 0xFD.toByte() &&
            header[1] == 0x37.toByte() &&
            header[2] == 0x7A.toByte() &&
            header[3] == 0x58.toByte() &&
            header[4] == 0x5A.toByte() &&
            header[5] == 0x00.toByte()
        ) {
            return DetectedArchiveKind.XZ_SINGLE
        }
        // POSIX TAR magic "ustar" at offset 257
        if (bytesRead >= 262 &&
            header[257] == 'u'.code.toByte() &&
            header[258] == 's'.code.toByte() &&
            header[259] == 't'.code.toByte() &&
            header[260] == 'a'.code.toByte() &&
            header[261] == 'r'.code.toByte()
        ) {
            return DetectedArchiveKind.TAR
        }
        return null
    }

    /**
     * Strips recognized archive suffixes from [fileName], preserving compound suffixes
     * (`photos.tar.gz` -> `photos`, `notes.txt.gz` -> `notes.txt`, `clip.zip` -> `clip`).
     */
    fun stripArchiveExtension(fileName: String): String {
        val trimmed = fileName.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        for ((suffix, _) in COMPOUND_EXTENSIONS) {
            if (lower.endsWith(suffix) && trimmed.length > suffix.length) {
                return trimmed.substring(0, trimmed.length - suffix.length)
            }
        }
        val dot = trimmed.lastIndexOf('.')
        if (dot > 0) {
            val ext = lower.substring(dot + 1)
            if (ext in SINGLE_EXTENSIONS) {
                return trimmed.substring(0, dot)
            }
        }
        return trimmed.ifBlank { "extracted" }
    }

    /** Default archive base name (without extension) for compressing [source]. */
    fun defaultCompressBaseName(source: File): String {
        val raw = if (source.isDirectory) {
            source.name
        } else {
            source.nameWithoutExtension.ifBlank { source.name }
        }
        return sanitizeBaseName(raw, fallback = "archive")
    }

    /** Sanitizes a user-provided archive or folder base name into a legal single filename segment. */
    fun sanitizeBaseName(raw: String, fallback: String = "archive"): String {
        val stripped = stripArchiveExtension(raw.trim())
        val clean = ConfigurationStorage.toLegalFileName(stripped, fallback = fallback)
        return clean.ifBlank { fallback }
    }

    /** Default target archive file before collision de-duplication. */
    fun defaultCompressOutputFile(
        destinationDir: File,
        baseName: String,
        format: ArchiveFormat,
    ): File {
        val cleanBase = sanitizeBaseName(baseName, fallback = "archive")
        return File(destinationDir, "$cleanBase.${format.extension}")
    }

    /**
     * Resolves the output archive file in [destinationDir] according to [collisionPolicy],
     * preserving compound extensions (`backup (1).tar.gz`).
     */
    fun resolveCompressOutputFile(
        destinationDir: File,
        baseName: String,
        format: ArchiveFormat,
        collisionPolicy: ArchiveCollisionPolicy,
    ): File {
        val cleanBase = sanitizeBaseName(baseName, fallback = "archive")
        val initial = File(destinationDir, "$cleanBase.${format.extension}")
        if (collisionPolicy == ArchiveCollisionPolicy.OVERWRITE || !initial.exists()) {
            return initial
        }
        var index = 1
        while (true) {
            val candidate = File(destinationDir, "$cleanBase ($index).${format.extension}")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    /** Temporary `.part` sibling written during atomic archive creation. */
    fun tempPartFileFor(outputFile: File): File =
        File(outputFile.parentFile, "${outputFile.name}.part")

    /** Resolves the destination directory for extraction (either [destinationDir] directly or a dedicated subfolder). */
    fun resolveExtractTargetDir(
        destinationDir: File,
        archiveDisplayName: String,
        extractIntoSubfolder: Boolean,
        collisionPolicy: ArchiveCollisionPolicy,
    ): File {
        if (!extractIntoSubfolder) {
            return destinationDir
        }
        val cleanFolder = sanitizeBaseName(stripArchiveExtension(archiveDisplayName), fallback = "extracted")
        val initial = File(destinationDir, cleanFolder)
        if (collisionPolicy != ArchiveCollisionPolicy.FIND_UNIQUE || !initial.exists()) {
            return initial
        }
        var index = 1
        while (true) {
            val candidate = File(destinationDir, "$cleanFolder ($index)")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    /**
     * Resolves a non-colliding sibling file when extracting a file with [ArchiveCollisionPolicy.FIND_UNIQUE].
     */
    fun resolveUniqueFile(target: File): File {
        if (!target.exists()) return target
        val parent = target.parentFile ?: return target
        val name = target.name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = File(parent, "$base ($index)$ext")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    /**
     * Zip Slip protection: validates [entryPath] and resolves it strictly inside [rootDir].
     * Returns `null` if [entryPath] is empty, absolute, contains `..` traversal segments,
     * contains NUL bytes, or resolves outside [rootDir]'s canonical path.
     */
    fun resolveSafeExtractionTarget(rootDir: File, entryPath: String): File? {
        if (entryPath.isBlank() || entryPath.indexOf('\u0000') >= 0) return null
        val normalized = entryPath.replace('\\', '/')
        if (normalized.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(normalized)) {
            return null
        }
        val segments = normalized.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        if (segments.any { it == ".." || it == "." }) {
            return null
        }
        val rootCanonical = rootDir.canonicalFile
        val target = File(rootCanonical, segments.joinToString(File.separator))
        val targetCanonical = target.canonicalFile
        val rootPath = rootCanonical.toPath()
        val targetPath = targetCanonical.toPath()
        if (!targetPath.startsWith(rootPath) || targetPath == rootPath) {
            return null
        }
        return targetCanonical
    }

    /** Extracts the normalized first path component of an archive entry for root-folder heuristics. */
    fun topLevelRootOf(entryPath: String): String? {
        val normalized = entryPath.replace('\\', '/').trimStart('/')
        val first = normalized.substringBefore('/').trim()
        return first.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / kb)
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / mb)
            else -> String.format(Locale.US, "%.2f GB", bytes / gb)
        }
    }

    fun formatDuration(elapsedMs: Long): String {
        val totalSeconds = (elapsedMs / 1000L).coerceAtLeast(0L)
        if (totalSeconds == 0L && elapsedMs > 0L) return "<1s"
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> "${hours}h ${minutes}m ${seconds}s"
            minutes > 0L -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    fun formatCompressionRatio(sourceBytes: Long, outputBytes: Long): String {
        val from = formatBytes(sourceBytes)
        val to = formatBytes(outputBytes)
        if (sourceBytes <= 0L) return "$from -> $to"
        val savedPct = (((sourceBytes - outputBytes).toDouble() / sourceBytes.toDouble()) * 100.0).roundToInt()
        return when {
            savedPct > 0 -> "$from -> $to (saved $savedPct%)"
            savedPct < 0 -> "$from -> $to (+${-savedPct}%)"
            else -> "$from -> $to (same size)"
        }
    }
}
