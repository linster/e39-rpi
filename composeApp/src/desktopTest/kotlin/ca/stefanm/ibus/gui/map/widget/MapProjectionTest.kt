package ca.stefanm.ibus.gui.map.widget

import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.map.Extents
import ca.stefanm.ibus.gui.map.latLngToPixels
import ca.stefanm.ibus.gui.map.latLngToTile
import ca.stefanm.ibus.gui.map.pixelsToLatLng
import com.javadocmd.simplelatlng.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class MapProjectionTest {

    private val parliament = LatLng(45.4236, -75.7009)
    private val extents = Extents(parliament, MapScale.KILOMETERS_1_6)

    @Test
    fun `tile corners land on 256 px boundaries`() {
        val zoom = 13
        val (tx, ty) = ExtentCalculator.getTileNumber(parliament.latitude, parliament.longitude, zoom)
        val startX = tx - 2
        val startY = ty - 2
        for (scaling in listOf(1F, 2F)) {
            // The top-left corner of the tile two right and three down.
            val corner = LatLng(ExtentCalculator.tile2lat(startY + 3, zoom), ExtentCalculator.tile2lon(startX + 2, zoom))
            val p = latLngToPixels(corner, extents, startX, startX + 4, startY, startY + 4, zoom, scaling)
            // LatLng keeps 6 decimals: up to ~0.006 px at zoom 13.
            assertEquals(2 * 256.0 * scaling, p.fromLeft, 0.02)
            assertEquals(3 * 256.0 * scaling, p.fromTop, 0.02)
        }
    }

    @Test
    fun `pixels and positions convert both ways`() {
        val zoom = 15
        val (tx, ty) = ExtentCalculator.getTileNumber(parliament.latitude, parliament.longitude, zoom)
        val p = latLngToPixels(parliament, extents, tx - 3, tx + 3, ty - 2, ty + 2, zoom, 1F)
        val back = pixelsToLatLng(p.fromLeft, p.fromTop, tx - 3, ty - 2, zoom, 1F)
        assertEquals(parliament.latitude, back.latitude, 1e-6)
        assertEquals(parliament.longitude, back.longitude, 1e-6)
    }

    @Test
    fun `the fractional tile agrees with the tile number`() {
        for (zoom in listOf(6, 13, 16)) {
            val (x, y) = latLngToTile(parliament, zoom)
            assertEquals(ExtentCalculator.getTileNumber(parliament.latitude, parliament.longitude, zoom),
                Pair(x.toInt(), y.toInt()))
        }
    }

    @Test
    fun `projection and ZoomCalculator support arbitrary densities and tile sizes`() {
        val zoom = 14
        val (tx, ty) = ExtentCalculator.getTileNumber(parliament.latitude, parliament.longitude, zoom)
        for (scaling in listOf(0.75f, 1.0f, 2.0f, 3.0f)) {
            for (tileSizeDp in listOf(128.0, 256.0)) {
                val p = latLngToPixels(parliament, extents, tx - 2, tx + 2, ty - 2, ty + 2, zoom, scaling, tileSizeDp)
                val back = pixelsToLatLng(p.fromLeft, p.fromTop, tx - 2, ty - 2, zoom, scaling, tileSizeDp)
                assertEquals(parliament.latitude, back.latitude, 1e-6)
                assertEquals(parliament.longitude, back.longitude, 1e-6)
            }
        }

        // Half a tile east is 128 dp at 256 dp/tile: outside a 200 dp viewport, inside 320/400/800/1280 dp.
        val halfTileEast = LatLng(parliament.latitude, parliament.longitude + 180.0 / (1 shl extents.mapScaleState.mapZoomLevel))
        assertFalse(ZoomCalculator.isLatLngInZoom(halfTileEast, extents, 200.dp, 170.dp, tileSizeDp = 256.0))
        for ((w, h) in listOf(320 to 170, 400 to 234, 800 to 480, 1280 to 720)) {
            assertTrue(
                "Expected half-tile east inside ${w}x${h}",
                ZoomCalculator.isLatLngInZoom(halfTileEast, extents, w.dp, h.dp, tileSizeDp = 256.0),
            )
        }
        // At 128 dp/tile, half a tile is only 64 dp -> fits even inside 200 dp!
        assertTrue(ZoomCalculator.isLatLngInZoom(halfTileEast, extents, 200.dp, 170.dp, tileSizeDp = 128.0))
    }
}
