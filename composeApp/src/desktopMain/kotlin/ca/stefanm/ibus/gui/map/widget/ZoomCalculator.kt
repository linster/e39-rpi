package ca.stefanm.ibus.gui.map.widget

import androidx.compose.ui.unit.Dp
import ca.stefanm.ibus.gui.map.Extents
import ca.stefanm.ibus.gui.map.latLngToTile
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import com.javadocmd.simplelatlng.LatLng
import kotlin.math.abs

object ZoomCalculator {

    /**
     * Whether [location] is on screen in a map of [viewportWidth] x
     * [viewportHeight] showing [extents] (centred on its centre, at its
     * zoom), edges included.
     *
     * Done as [MapViewer] places things: Web Mercator tile coordinates
     * ([latLngToTile]) at the scale's zoom level, and [tileSizeDp] dp tiles.
     * The tiles and the viewport are both in dp, so the window's density
     * (pixels per dp) scales both sides alike.
     */
    fun isLatLngInZoom(
        location : LatLng,
        extents: Extents,
        viewportWidth : Dp,
        viewportHeight : Dp,
        tileSizeDp : Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
    ) : Boolean {
        val zoom = extents.mapScaleState.mapZoomLevel

        val (locationX, locationY) = latLngToTile(location, zoom)
        val (centerX, centerY) = latLngToTile(extents.centerState, zoom)

        // How far the location is from the middle of the viewport, in dp.
        val fromCenterXDp = (locationX - centerX) * tileSizeDp
        val fromCenterYDp = (locationY - centerY) * tileSizeDp

        // Beyond Web Mercator's latitudes (the poles) there's no position for it.
        if (!fromCenterXDp.isFinite() || !fromCenterYDp.isFinite()) {
            return false
        }

        return abs(fromCenterXDp) <= viewportWidth.value / 2.0 &&
                abs(fromCenterYDp) <= viewportHeight.value / 2.0
    }

    /** Returns `(dxDp, dyDp)` from viewport center in dp, or `null` if outside Web Mercator bounds. */
    fun offsetFromCenterDp(
        location: LatLng,
        extents: Extents,
        tileSizeDp: Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
    ): Pair<Double, Double>? {
        val zoom = extents.mapScaleState.mapZoomLevel
        val (locationX, locationY) = latLngToTile(location, zoom)
        val (centerX, centerY) = latLngToTile(extents.centerState, zoom)
        val dx = (locationX - centerX) * tileSizeDp
        val dy = (locationY - centerY) * tileSizeDp
        if (!dx.isFinite() || !dy.isFinite()) return null
        return dx to dy
    }

    /**
     * Filters [items] to the visible map viewport and, when more than [denseThreshold] markers
     * fall inside the screen (e.g. ~844 Environment Canada stations at regional zoom), greedily
     * thins overlapping pins so kept markers are at least [minSpacingDp] apart (preferring
     * [isPriority] items and markers nearest the map center). Zooming in increases screen
     * spacing so local stations automatically reveal themselves.
     */
    fun <T> filterAndThinVisible(
        items: List<T>,
        locationOf: (T) -> LatLng,
        extents: Extents,
        viewportWidth: Dp,
        viewportHeight: Dp,
        minSpacingDp: Double = 20.0,
        denseThreshold: Int = 20,
        tileSizeDp: Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
        isPriority: (T) -> Boolean = { false },
    ): List<T> {
        val halfW = viewportWidth.value / 2.0
        val halfH = viewportHeight.value / 2.0
        if (halfW <= 0.0 || halfH <= 0.0) return emptyList()

        data class Projected<T>(val item: T, val dx: Double, val dy: Double, val distSq: Double, val priority: Boolean)

        val visible = items.mapNotNull { item ->
            val (dx, dy) = offsetFromCenterDp(locationOf(item), extents, tileSizeDp) ?: return@mapNotNull null
            if (abs(dx) <= halfW && abs(dy) <= halfH) {
                Projected(item, dx, dy, dx * dx + dy * dy, isPriority(item))
            } else {
                null
            }
        }
        if (visible.size <= denseThreshold || minSpacingDp <= 0.0) {
            return visible.map { it.item }
        }

        val minDistSq = minSpacingDp * minSpacingDp
        val kept = mutableListOf<Projected<T>>()
        val ordered = visible.sortedWith(
            compareByDescending<Projected<T>> { it.priority }.thenBy { it.distSq }
        )
        for (candidate in ordered) {
            val overlaps = kept.any { existing ->
                val ddx = candidate.dx - existing.dx
                val ddy = candidate.dy - existing.dy
                ddx * ddx + ddy * ddy < minDistSq
            }
            if (!overlaps) {
                kept.add(candidate)
            }
        }
        return kept.map { it.item }
    }
}
