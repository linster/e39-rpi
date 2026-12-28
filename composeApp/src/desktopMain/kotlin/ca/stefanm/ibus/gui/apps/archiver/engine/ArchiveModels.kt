package ca.stefanm.ibus.gui.apps.archiver.engine

import java.io.File

/** Output formats supported when creating a new archive (#260). */
enum class ArchiveFormat(
    val id: String,
    val extension: String,
    val displayName: String,
) {
    ZIP(
        id = "zip",
        extension = "zip",
        displayName = "ZIP (.zip)",
    ),
    TAR_GZ(
        id = "tar.gz",
        extension = "tar.gz",
        displayName = "TAR.GZ (.tar.gz)",
    ),
    TAR_BZ2(
        id = "tar.bz2",
        extension = "tar.bz2",
        displayName = "TAR.BZ2 (.tar.bz2)",
    ),
    TAR_XZ(
        id = "tar.xz",
        extension = "tar.xz",
        displayName = "TAR.XZ (.tar.xz)",
    ),
    TAR(
        id = "tar",
        extension = "tar",
        displayName = "TAR (.tar, no compression)",
    );

    fun next(): ArchiveFormat {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

/** Archive & single-file compression kinds supported for inspection and extraction (#260). */
enum class DetectedArchiveKind(
    val displayName: String,
    val isSingleFileStream: Boolean = false,
) {
    ZIP("ZIP Archive"),
    TAR("TAR Archive"),
    TAR_GZ("Gzipped TAR (.tar.gz)"),
    TAR_BZ2("Bzip2 TAR (.tar.bz2)"),
    TAR_XZ("XZ TAR (.tar.xz)"),
    GZIP_SINGLE("Gzip File (.gz)", isSingleFileStream = true),
    BZIP2_SINGLE("Bzip2 File (.bz2)", isSingleFileStream = true),
    XZ_SINGLE("XZ File (.xz)", isSingleFileStream = true),
}

/** How to resolve collisions when an output archive or extracted file already exists. */
enum class ArchiveCollisionPolicy(val displayName: String) {
    FIND_UNIQUE("Keep both"),
    OVERWRITE("Overwrite"),
    SKIP("Skip existing");

    fun nextForCompress(): ArchiveCollisionPolicy = when (this) {
        FIND_UNIQUE -> OVERWRITE
        OVERWRITE, SKIP -> FIND_UNIQUE
    }

    fun nextForExtract(): ArchiveCollisionPolicy = when (this) {
        FIND_UNIQUE -> OVERWRITE
        OVERWRITE -> SKIP
        SKIP -> FIND_UNIQUE
    }
}

/** Metadata for a single entry inside an archive. */
data class ArchiveEntryInfo(
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val compressedSizeBytes: Long? = null,
    val lastModifiedMs: Long? = null,
)

/** Summary returned by [ArchiveService.inspect]. */
data class ArchiveInspection(
    val archiveFile: File,
    val kind: DetectedArchiveKind,
    val archiveSizeBytes: Long,
    val entries: List<ArchiveEntryInfo>,
    val fileCount: Int,
    val directoryCount: Int,
    val totalUncompressedBytes: Long,
    val topLevelRoots: Set<String>,
    val unsafeEntryPaths: List<String>,
) {
    val totalEntryCount: Int
        get() = fileCount + directoryCount

    /** True when the archive has multiple top-level items (or loose files), so a dedicated subfolder avoids clutter. */
    val recommendsDedicatedSubfolder: Boolean
        get() = !kind.isSingleFileStream && (topLevelRoots.size > 1 || (topLevelRoots.size == 1 && entries.none { it.isDirectory && it.path.trimEnd('/') == topLevelRoots.single() }))
}

/** Summary of a local file or directory scanned prior to compression. */
data class SourceScanResult(
    val source: File,
    val isDirectory: Boolean,
    val fileCount: Int,
    val directoryCount: Int,
    val totalBytes: Long,
)

/** Live progress emitted during compression or extraction. */
data class ArchiveProgress(
    val completedEntries: Int,
    val totalEntries: Int,
    val processedBytes: Long,
    val totalBytes: Long,
    val currentEntryName: String,
) {
    val fraction: Float?
        get() = when {
            totalBytes > 0L -> (processedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            totalEntries > 0 -> (completedEntries.toDouble() / totalEntries.toDouble()).toFloat().coerceIn(0f, 1f)
            else -> null
        }

    val percent: Int?
        get() = fraction?.let { (it * 100f).toInt().coerceIn(0, 100) }
}

/** Lifecycle events emitted by [ArchiveService.compress] and [ArchiveService.extract]. */
sealed interface ArchiveOperationEvent {
    data class Progress(val progress: ArchiveProgress) : ArchiveOperationEvent
    data class Completed(
        val outputTarget: File,
        val entriesProcessed: Int,
        val outputBytes: Long,
        val elapsedMs: Long,
    ) : ArchiveOperationEvent

    data class Failed(
        val message: String,
        val cause: Throwable? = null,
    ) : ArchiveOperationEvent
}

/** Preflight validation outcome before starting compression or extraction. */
sealed interface ArchivePreflightResult {
    data class Ready(
        val outputTarget: File,
        val defaultTargetAlreadyExists: Boolean,
    ) : ArchivePreflightResult

    data class Failed(val message: String) : ArchivePreflightResult
}
