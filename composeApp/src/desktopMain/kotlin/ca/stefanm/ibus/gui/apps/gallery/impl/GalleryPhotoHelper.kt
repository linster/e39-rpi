package ca.stefanm.ibus.gui.apps.gallery.impl

import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO

/**
 * Pure helpers for `ImageViewerScreen` (#150, #159): memory-safe Coil decode bounds
 * (capped at 1080p for 512 MB RAM / 192 MB JVM heap) and lightweight header-only
 * image dimension/size formatting.
 *
 * Folder traversal and timed slideshows belong to `SlideshowService`, not here.
 */
object GalleryPhotoHelper {

    const val MAX_DECODE_WIDTH_PX = 1920
    const val MAX_DECODE_HEIGHT_PX = 1080

    /** Memory-safe Coil target decode dimensions bounded to the active viewport (capped at 1920×1080). */
    fun targetDecodeSizePx(metrics: DisplayMetrics): Pair<Int, Int> {
        val width = metrics.targetWidthPx.coerceIn(160, MAX_DECODE_WIDTH_PX)
        val height = metrics.targetHeightPx.coerceIn(120, MAX_DECODE_HEIGHT_PX)
        return width to height
    }

    /** Read image pixel dimensions from file header without decoding the full bitmap, or `null`. */
    fun readImageDimensions(file: File): Pair<Int, Int>? = runCatching {
        ImageIO.createImageInputStream(file)?.use { stream ->
            val readers = ImageIO.getImageReaders(stream)
            if (readers.hasNext()) {
                val reader = readers.next()
                try {
                    reader.input = stream
                    reader.getWidth(0) to reader.getHeight(0)
                } finally {
                    reader.dispose()
                }
            } else {
                null
            }
        }
    }.getOrNull()

    /** Compact photo caption for the optional info bar (e.g. `"vacation.jpg · 1920×1080 · 420 KB"`). */
    fun formatPhotoInfo(file: File, dimensions: Pair<Int, Int>? = null): String {
        val parts = mutableListOf(file.name)
        dimensions?.let { (width, height) -> parts += "${width}×${height}" }
        val bytes = runCatching { file.length() }.getOrDefault(0L)
        if (bytes > 0L) {
            parts += formatSize(bytes)
        }
        return parts.joinToString(" · ")
    }

    internal fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${(bytes + 512L) / 1024L} KB"
        else -> "$bytes B"
    }
}
