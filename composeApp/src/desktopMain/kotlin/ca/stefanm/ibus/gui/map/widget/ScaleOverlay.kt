package ca.stefanm.ibus.gui.map.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.halveIfNotPixelDoubled
import com.ginsberg.cirkle.circular
import com.javadocmd.simplelatlng.LatLng
import org.jxmapviewer.viewer.GeoPosition
import kotlin.math.cos
import kotlin.math.pow

enum class MapScale(
    val displayString : String,
    val meters : Int,
    val mapZoomLevel : Int)
{
    METERS_25(displayString = "25 m", meters = 25, mapZoomLevel = 19),
    METERS_50(displayString = "50 m", meters = 50, mapZoomLevel = 18),
    METERS_100(displayString = "100 m", meters = 100, mapZoomLevel = 17),
    METERS_200(displayString = "200 m", meters = 200, mapZoomLevel = 16),
    METERS_400(displayString = "400 m", meters = 400, mapZoomLevel = 15),
    METERS_800(displayString = "800 m", meters = 800, mapZoomLevel = 14),
    KILOMETERS_1_6(displayString = "1.6 km", meters = 1600, mapZoomLevel = 13),
    KILOMETERS_3_2(displayString = "3.2 km", meters = 3200, mapZoomLevel = 12), //Distance was a guess
    KILOMETERS_7(displayString = "7 km", meters = 7000, mapZoomLevel = 11), // Distance was a guess
    KILOMETERS_25(displayString = "25 km", meters = 25600, mapZoomLevel = 9),
    KILOMETERS_50(displayString = "50 km", meters = 51200, mapZoomLevel = 8),
    KILOMETERS_100(displayString = "100 km", meters = 102400, mapZoomLevel = 7),
    KILOMETERS_200(displayString = "200 km", meters = 204800, mapZoomLevel = 6), //Distance was a guess
}

//TODO we need a function to calculate a new map center given
//TODO an old mapcenter, the current zoom, and a direction.


@Composable
fun MapScaleWidget(
    scale : MapScale,
    mapCenter : LatLng,
    isSelected : Boolean = false //TODO when we do modal UI.
) {

    val osmZoom = scale.mapZoomLevel
    val tileSizeDp = LocalDisplayMetrics.current.mapTileSizeDp.value.toDouble()

    //How many meters wide is a tile?
    val tileWidthMeters = (40_075_016.686 * cos(Math.toRadians(mapCenter.latitude))) / (2.0.pow(osmZoom))
    val tilePixelsPerMeter = tileSizeDp / tileWidthMeters
    val scaleLength = scale.meters * tilePixelsPerMeter //LOL this might only be true at the center or top of th tile.

    val debugScaleLength = false

    Box(modifier = Modifier
        // Sized for pixel-doubled themes; half that on 1x ones, like the rest of the map.
        .width(128.dp.halveIfNotPixelDoubled())
        .height(64.dp.halveIfNotPixelDoubled())
        .border(
            2.dp.halveIfNotPixelDoubled(),
            Color.DarkGray
        )
        .background(Color.LightGray)
    ) {

        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {

            Text(
                modifier = Modifier.fillMaxWidth().border(1.dp, Color.Cyan),
                text = scale.displayString,
                fontSize = 16.sp.halveIfNotPixelDoubled(),
                textAlign = TextAlign.Center
            )
            if (debugScaleLength) {
                Text("$scaleLength")
            } else {
//                    Canvas(
//                        Modifier.width((scaleLength + 3).dp).height(18.dp)
//                    ) {
//
//                        inset(
//                            top = 8F,
//                            bottom = 0F,
//                            left = 0F,
//                            right = 0F
//                        ) {
//
//                            val tickHeight = 16F
//                            val stroke = 4F
//                            drawLine(
//                                Color.Black,
//                                start = Offset(0F, 0F),
//                                end = Offset(0F, tickHeight),
//                                strokeWidth = stroke
//                            )
//
//                            drawLine(
//                                Color.Black,
//                                start = Offset(0F, tickHeight),
//                                end = Offset(scaleLength.toFloat(), tickHeight),
//                                strokeWidth = stroke
//                            )
//
//                            drawLine(
//                                Color.Black,
//                                start = Offset(scaleLength.toFloat(), 0F),
//                                end = Offset(scaleLength.toFloat(), tickHeight)
//                            )
//
//                        }
//                    }
            }
        }

    }

}