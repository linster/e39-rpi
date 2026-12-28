package ca.stefanm.ibus.gui.generalSettings

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.immich.ImmichThumbnailCache
import java.io.File
import java.nio.file.Files
import java.util.Locale
import javax.inject.Inject

/**
 * Inspects and clears ephemeral app caches rooted at [ConfigurationStorage.e39CacheFolder]
 * (`{immich, matrix, mail}`) (#255).
 */
@ApplicationScope
class AppCacheManager @Inject constructor(
    private val immichThumbnailCache: ImmichThumbnailCache,
) {
    enum class CacheBucket(
        val id: String,
        val label: String,
        val subdir: String,
    ) {
        IMMICH("immich", "Immich Cache", "immich"),
        MATRIX("matrix", "Matrix & Newsreader Cache", "matrix"),
        MAIL("mail", "Mail Attachments Cache", "mail"),
        CALENDAR("calendar", "Calendar Attachments Cache", "calendar"),
    }

    data class CacheBucketStats(
        val bucket: CacheBucket,
        val directory: File,
        val fileCount: Int,
        val totalBytes: Long,
    )

    data class ClearResult(
        val filesDeleted: Int,
        val bytesFreed: Long,
    )

    fun bucketDir(
        bucket: CacheBucket,
        cacheRoot: File = ConfigurationStorage.e39CacheFolder,
    ): File = File(cacheRoot, bucket.subdir)

    fun inspectBucket(
        bucket: CacheBucket,
        cacheRoot: File = ConfigurationStorage.e39CacheFolder,
    ): CacheBucketStats {
        val dir = bucketDir(bucket, cacheRoot)
        if (!dir.exists() || !dir.isDirectory || Files.isSymbolicLink(dir.toPath())) {
            return CacheBucketStats(bucket, dir, fileCount = 0, totalBytes = 0L)
        }
        var count = 0
        var bytes = 0L
        walkSafe(dir) { file ->
            if (file.isFile) {
                count += 1
                bytes += file.length().coerceAtLeast(0L)
            }
        }
        return CacheBucketStats(bucket, dir, fileCount = count, totalBytes = bytes)
    }

    fun inspectAll(
        cacheRoot: File = ConfigurationStorage.e39CacheFolder,
    ): List<CacheBucketStats> = CacheBucket.entries.map { inspectBucket(it, cacheRoot) }

    fun clearBucket(
        bucket: CacheBucket,
        cacheRoot: File = ConfigurationStorage.e39CacheFolder,
    ): ClearResult {
        if (bucket == CacheBucket.IMMICH) {
            immichThumbnailCache.clear()
        }
        val dir = bucketDir(bucket, cacheRoot)
        if (!dir.exists() || !dir.isDirectory || Files.isSymbolicLink(dir.toPath())) {
            return ClearResult(filesDeleted = 0, bytesFreed = 0L)
        }
        val deleted = deleteChildrenSafe(dir)
        return deleted
    }

    fun clearAll(
        cacheRoot: File = ConfigurationStorage.e39CacheFolder,
    ): ClearResult {
        var totalFiles = 0
        var totalBytes = 0L
        for (bucket in CacheBucket.entries) {
            val res = clearBucket(bucket, cacheRoot)
            totalFiles += res.filesDeleted
            totalBytes += res.bytesFreed
        }
        return ClearResult(filesDeleted = totalFiles, bytesFreed = totalBytes)
    }

    private fun walkSafe(root: File, onFile: (File) -> Unit) {
        val children = root.listFiles() ?: return
        for (child in children) {
            if (Files.isSymbolicLink(child.toPath())) continue
            if (child.isDirectory) {
                walkSafe(child, onFile)
            } else if (child.isFile) {
                onFile(child)
            }
        }
    }

    private fun deleteChildrenSafe(dir: File): ClearResult {
        var filesDeleted = 0
        var bytesFreed = 0L
        val children = dir.listFiles() ?: return ClearResult(0, 0L)
        for (child in children) {
            if (Files.isSymbolicLink(child.toPath())) {
                child.delete()
                continue
            }
            if (child.isDirectory) {
                val sub = deleteChildrenSafe(child)
                filesDeleted += sub.filesDeleted
                bytesFreed += sub.bytesFreed
                child.delete()
            } else if (child.isFile) {
                val len = child.length().coerceAtLeast(0L)
                if (child.delete()) {
                    filesDeleted += 1
                    bytesFreed += len
                }
            }
        }
        return ClearResult(filesDeleted = filesDeleted, bytesFreed = bytesFreed)
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            val b = bytes.coerceAtLeast(0L)
            return when {
                b < 1024L -> "$b B"
                b < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", b / 1024.0)
                b < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0))
                else -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
            }
        }
    }
}
