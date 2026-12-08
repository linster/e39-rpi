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
}
