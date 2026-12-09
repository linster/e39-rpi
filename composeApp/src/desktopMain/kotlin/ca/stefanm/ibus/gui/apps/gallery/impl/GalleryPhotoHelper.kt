package ca.stefanm.ibus.gui.apps.gallery.impl

import ca.stefanm.ibus.gui.menu.display.DisplayMetrics

/**
 * Memory-safe Coil decode bounds for `ImageViewerScreen` (#150), capped at 1080p
 * so high-resolution camera photos do not OOM on CardputerZero's 512 MB RAM / 192 MB JVM heap.
 */
object GalleryPhotoHelper {

    const val MAX_DECODE_WIDTH_PX = 1920
    const val MAX_DECODE_HEIGHT_PX = 1080

    /** Memory-safe Coil target decode dimensions bounded to the active viewport (capped at 1920×1080). */
    fun targetDecodeSizePx(metrics: DisplayMetrics): Pair<Int, Int> {
        val w = metrics.targetWidthPx.coerceIn(160, MAX_DECODE_WIDTH_PX)
        val h = metrics.targetHeightPx.coerceIn(120, MAX_DECODE_HEIGHT_PX)
        return w to h
    }
}
