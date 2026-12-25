package ca.stefanm.ibus.gui.map

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.*
import org.jxmapviewer.viewer.GeoPosition
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import ca.stefanm.ca.stefanm.ibus.gui.map.widget.GpsReceptionIndicator
import ca.stefanm.ca.stefanm.ibus.gui.map.widget.GpsReceptionOverlayState
import ca.stefanm.ibus.gui.map.widget.ExtentCalculator
import ca.stefanm.ibus.gui.map.widget.MapScale
import ca.stefanm.ibus.gui.map.widget.MapScaleWidget
import ca.stefanm.ibus.gui.map.widget.tile.TileView
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import com.ginsberg.cirkle.circular
import com.javadocmd.simplelatlng.LatLng
import com.javadocmd.simplelatlng.LatLngTool
import com.javadocmd.simplelatlng.util.LengthUnit
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import kotlin.math.abs
import ca.stefanm.ibus.gui.map.widget.tile.LocalMapTileServices
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.map.places.FoundMapPoi
import ca.stefanm.ibus.gui.map.places.MapPoi
import ca.stefanm.ibus.gui.menu.widgets.CenterGradientWithEdgeHighlight
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import kotlin.math.tan
import kotlin.math.sinh
import kotlin.math.ln
import kotlin.math.cos
import kotlin.math.ceil
import kotlin.math.atan
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt


//Defines overlays on the map.
data class OverlayProperties(
    val centerCrossHairsVisible: Boolean,
    val mapScaleVisible : Boolean,
    val gpsReceptionIconVisible : Boolean,
    val gpsReceptionOverlayState: GpsReceptionOverlayState?,
    val route : Route? = null,
    val poiOverlay: PoiOverlay? = null
)

//Defines how much of the world we can see
@Stable
class Extents(
    center : LatLng,
    mapScale: MapScale
) {
    var centerState : LatLng by mutableStateOf(center)
    var mapScaleState : MapScale by mutableStateOf(mapScale)
}

//This is the driving route we want to draw on the map.
data class Route(
    val path : List<LatLng>,

    val color : Color,
    val stroke: Stroke
    //Stroke??
) {
    companion object {
        val DefaultStroke = Stroke(width = 8F)


        fun findCenter(path : List<LatLng>) : LatLng {
            return LatLng(
                (path.minOf { it.latitude } + path.maxOf { it.latitude }) / 2.0,
                (path.minOf { it.longitude } + path.maxOf { it.longitude }) / 2.0
            )
        }

        fun findMapScaleForOverview(path : List<LatLng>) : MapScale {
            val topLeft = LatLng(path.minOf { it.latitude },  path.minOf { it.longitude })
            val bottomRight = LatLng(path.maxOf { it.latitude }, path.maxOf { it.longitude })

            //Hypotenuse.
            val distance = LatLngTool.distance(topLeft, bottomRight, LengthUnit.METER)

            //Match a close-ish "osm distance".
            return MapScale.values().minByOrNull { abs(distance - it.meters) } ?: MapScale.METERS_50
        }
    }
}

data class PoiOverlay(
    val pois : List<PoiOverlayItem>
) {
    data class PoiOverlayItem(
        val label : String,
        val position: LatLng,
        val icon : @Composable () -> Unit = @Composable {}
    ) {


        //TODO selectable POI overlay item with a hint string box


        companion object {

            fun SelectablePoi(
                poi : MapPoi,
                indexHint : String,
                showPoiNameBox : Boolean = false,
                isPreselected : Boolean = false,
                //Open a sidepane with all the POI info.
                onPoiClicked : (poi : MapPoi) -> Unit
            ) : @Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit = @Composable { allocatedIndex: Int, currentIndex: Int ->

                //First calculate the size of the overlay.
                //The way it's layed out in the overlay layer is that the icon gets centered: the center of this box must
                //also be the location of the icon. We'll have to make a slightly larger fake box

                val boxWidth = 192.dp
                val boxHeight = 48.dp
                val circleRadius = 8.dp

                val selectedColor = ThemeWrapper.ThemeHandle.current.colors.selectedColor
                val isSelected = allocatedIndex == currentIndex
                val circleColor = if (isSelected) {
                    selectedColor
                } else {
                    if (isPreselected) {
                        Color.Red
                    } else {
                        Color.Blue
                    }
                }
                Box(
                    Modifier
                        .width(boxWidth)
                        .height(boxHeight)
                        //.border(1.dp, Color.Red)
                        .clickable { onPoiClicked(poi) }
                ) {
                    val textMeasurer = rememberTextMeasurer()
                    val circleIndexStyle = TextStyle(
                        color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                        fontSize = ThemeWrapper.ThemeHandle.current.smallItem.fontSize,
                    )
                    val circleIndexStyleSelected = TextStyle(
                        color = Color.Black,
                        fontSize = ThemeWrapper.ThemeHandle.current.smallItem.fontSize,
                        fontWeight = FontWeight.Bold
                    )
                    //TODO if isPreselected, make the font red so that you
                    //TODO know which one you're looking for.
                    val circleIndexStylePreSelectedSelected = TextStyle(
                        color = Color.Red,
                        fontSize = ThemeWrapper.ThemeHandle.current.smallItem.fontSize,
                    )
                    val circleTextLayout = remember(indexHint, circleIndexStyle, circleIndexStyleSelected, isSelected) {
                        val style = if (isSelected) {
                            if (isPreselected) {
                                circleIndexStylePreSelectedSelected
                            } else {
                                circleIndexStyleSelected
                            }
                        } else {
                            circleIndexStyle
                        }
                        textMeasurer.measure(indexHint, style)
                    }
                    Canvas(Modifier
                        .size(circleRadius * 2)
                        .absoluteOffset(
                            x = boxWidth / 2,
                            y = boxHeight / 2
                        )
                    ){
                        drawCircle(
                            center = Offset(size.width / 2, size.height / 2),
                            radius = circleRadius.toPx(),
                            color = circleColor,
                        )
                        drawText(
                            textLayoutResult = circleTextLayout,
                            topLeft = Offset(
                                x = center.x - circleTextLayout.size.width / 2f,
                                y = center.y - circleTextLayout.size.height / 2f,
                            )
                        )
                    }

                    if (showPoiNameBox) {
                        Box(
                            Modifier
                                .height(boxHeight * 0.3f)
                                .width(boxWidth * 0.5f)
                                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)

                                .clickable { onPoiClicked(poi) }
                        ) {
                            Text(
                                text = poi.name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding((0.6 * ThemeWrapper.ThemeHandle.current.smallItem.chipWidth).dp),
                                color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                                fontSize = TextUnit.Unspecified,
//                            fontSize = ThemeWrapper.ThemeHandle.current.smallItem.fontSize,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isSelected) {
                                //Draw the selection
                                val highlightWidth = ThemeWrapper.ThemeHandle.current.smallItem.highlightWidth.dp
                                Canvas(
                                    Modifier.fillMaxSize()
                                ) {
                                    drawRect(
                                        color = selectedColor,
                                        style = Stroke(
                                            width = highlightWidth.toPx()
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val ICON_BLUE_CIRCLE = @Composable {
                val circleRadius = 16.dp
                Canvas(Modifier.size(16.dp)){
                    drawCircle(
                        center = Offset(size.width / 2, size.height / 2),
                        radius = circleRadius.toPx(),
                        color = Color.Blue
                    )
                }
            }
            //We can't fully support free-form composable icons because
            //The Composable Lambda has to be a constant at run-time.
            //It cannot be passed along how we think it should be. We also
            //can't do composable function references.

            //It's not a tax, it's a shift -- Stephane Dion
            //It's not a new function on the fly, it's calling the same one with a new parameter.
            val CIRCLE_COLOR : @Composable (color : Color) -> Unit = { color ->
                val circleRadius = 16.dp
                Canvas(Modifier.size(16.dp)){
                    drawCircle(
                        center = Offset(size.width / 2, size.height / 2),
                        radius = circleRadius.toPx(),
                        color = color
                    )
                }
            }

            val ICON_FILE : @Composable (iconFile : DrawableResource, tint : Color?) -> Unit = { iconFile, tint ->
                Image(
                    painter = painterResource(iconFile),
                    contentDescription = null,
                    modifier = Modifier.size(21.dp),
                    colorFilter = tint?.let { ColorFilter.tint(tint, BlendMode.SrcAtop) }
                )
            }

            /**
             * Temporary labeled POI marker for `MapScreenOpenMode.AdHocPoi` (#234).
             *
             * Uses a symmetric [Layout] so the pin dot is mathematically centered at
             * `(width / 2, height / 2)` — matching [PoiOverlayLayer]'s centering on `(lat, lon)` —
             * with a high-contrast themed callout badge (`label` + optional `subtitle`) directly above.
             */
            @Composable
            fun LabeledAdHocPoi(
                label: String,
                subtitle: String? = null,
                onClick: () -> Unit = {},
            ) {
                val theme = ThemeWrapper.ThemeHandle.current
                val layoutClass = LocalDisplayMetrics.current.layoutClass
                val maxLabelWidth = when (layoutClass) {
                    DisplayLayoutClass.COMPACT -> 210.dp
                    DisplayLayoutClass.STANDARD -> 250.dp
                    DisplayLayoutClass.WIDE -> 320.dp
                }
                val titleFontSp = when (layoutClass) {
                    DisplayLayoutClass.COMPACT -> 10.sp
                    DisplayLayoutClass.STANDARD -> 11.sp
                    DisplayLayoutClass.WIDE -> 13.sp
                }
                val subtitleFontSp = when (layoutClass) {
                    DisplayLayoutClass.COMPACT -> 8.5.sp
                    DisplayLayoutClass.STANDARD -> 9.5.sp
                    DisplayLayoutClass.WIDE -> 11.sp
                }
                val pinDiameter = when (layoutClass) {
                    DisplayLayoutClass.COMPACT -> 14.dp
                    DisplayLayoutClass.STANDARD -> 16.dp
                    DisplayLayoutClass.WIDE -> 20.dp
                }
                val gapDp = 4.dp
                val cleanSubtitle = subtitle?.trim()?.takeIf { it.isNotEmpty() }

                Layout(
                    content = {
                        // Child 0: Pin dot placed at exact center (lat, lon)
                        Canvas(
                            modifier = Modifier
                                .size(pinDiameter)
                                .clickable { onClick() }
                        ) {
                            val r = size.minDimension / 2f
                            val c = Offset(size.width / 2f, size.height / 2f)
                            drawCircle(color = theme.colors.menuBackground, radius = r, center = c)
                            drawCircle(color = theme.colors.selectedColor, radius = r * 0.85f, center = c)
                            drawCircle(color = Color(0xFFD32F2F), radius = r * 0.55f, center = c)
                            drawCircle(color = Color.White, radius = r * 0.22f, center = c)
                        }

                        // Child 1: High-contrast callout badge centered above the pin
                        Column(
                            modifier = Modifier
                                .widthIn(max = maxLabelWidth)
                                .clip(RoundedCornerShape(4.dp))
                                .background(theme.colors.menuBackground.copy(alpha = 0.92f))
                                .border(1.5.dp, theme.colors.selectedColor, RoundedCornerShape(4.dp))
                                .clickable { onClick() }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = label,
                                color = theme.colors.TEXT_WHITE,
                                fontSize = titleFontSp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cleanSubtitle != null) {
                                Text(
                                    text = cleanSubtitle,
                                    color = theme.colors.textMenuColorAccent,
                                    fontSize = subtitleFontSp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                ) { measurables, constraints ->
                    val loose = constraints.copy(minWidth = 0, minHeight = 0)
                    val pin = measurables[0].measure(loose)
                    val callout = measurables[1].measure(loose)
                    val gapPx = gapDp.roundToPx()
                    val totalWidth = maxOf(pin.width, callout.width)
                    val totalHeight = pin.height + 2 * (callout.height + gapPx)
                    layout(totalWidth, totalHeight) {
                        val pinTop = totalHeight / 2 - pin.height / 2
                        pin.place(
                            x = totalWidth / 2 - pin.width / 2,
                            y = pinTop,
                        )
                        callout.place(
                            x = totalWidth / 2 - callout.width / 2,
                            y = pinTop - gapPx - callout.height,
                        )
                    }
                }
            }

        }
    }
}

@Composable
fun MapViewer(
    overlayProperties: OverlayProperties,
    extents: Extents,
    onCenterPositionUpdated : (newCenter : LatLng) -> Unit,
    /** The map's size on screen, in dp: what's left of the window (theme, bottom bar). */
    onViewportSizeChanged : (widthDp : Double, heightDp : Double) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val tileSizeDp = LocalDisplayMetrics.current.mapTileSizeDp
    val tileSizeValue = tileSizeDp.value.toDouble()

    Box(modifier = modifier.fillMaxSize()) {

        BoxWithConstraints(
            Modifier.fillMaxSize()
        ) {

            val viewportHeight = this.maxHeight
            val viewportWidth = this.maxWidth
            LaunchedEffect(viewportWidth, viewportHeight) {
                onViewportSizeChanged(viewportWidth.value.toDouble(), viewportHeight.value.toDouble())
            }


            val stateVertical = rememberScrollState(0)
            val stateHorizontal = rememberScrollState(0)
            // Until the first scroll to the centre, the scroll position (0, 0)
            // isn't where the map is: its centre isn't reported.
            var scrolledToCenter by remember { mutableStateOf(false) }

            // The tiles: the viewport's, plus one tile on each side. Panning
            // moves the centre and rebuilds the grid around it.
            val zoom = extents.mapScaleState.mapZoomLevel
            val centerContainingTile = ExtentCalculator.getTileNumber(
                extents.centerState.latitude,
                extents.centerState.longitude,
                zoom
            )
            val tilesEachSideX = ceil(viewportWidth.value / 2.0 / tileSizeValue).toInt() + 1
            val tilesEachSideY = ceil(viewportHeight.value / 2.0 / tileSizeValue).toInt() + 1
            val startX = centerContainingTile.first - tilesEachSideX
            val endX = centerContainingTile.first + tilesEachSideX
            val startY = centerContainingTile.second - tilesEachSideY
            val endY = centerContainingTile.second + tilesEachSideY

            // Pixels per dp: tiles are [tileSizeDp] each, overlays are placed in pixels.
            val scaling = LocalDensity.current.density
            val viewportWidthPx = viewportWidth.value * scaling
            val viewportHeightPx = viewportHeight.value * scaling

            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(stateVertical)
                    .horizontalScroll(stateHorizontal)
            ) {

                // Scroll so the centre is in the middle of the viewport: its
                // pixel on the grid, minus half the viewport.
                LaunchedEffect(extents.centerState, extents.mapScaleState, viewportWidthPx, viewportHeightPx, tileSizeValue) {
                    withFrameNanos { }   // the grid is laid out: the scroll range is known
                    val center = latLngToPixels(extents.centerState, extents, startX, endX, startY, endY, zoom, scaling, tileSizeValue)
                    stateVertical.scrollTo((center.fromTop - viewportHeightPx / 2).roundToInt())
                    stateHorizontal.scrollTo((center.fromLeft - viewportWidthPx / 2).roundToInt())
                    scrolledToCenter = true
                }

                // The map's centre now (the middle of the viewport), for
                // "New POI on Center", Places Nearby, location selection.
                // Keyed on scrolledToCenter too: a centre already in the
                // middle doesn't scroll, but is reported once scrolled to.
                LaunchedEffect(stateHorizontal.value, stateVertical.value, scrolledToCenter, tileSizeValue) {
                    if (!scrolledToCenter) return@LaunchedEffect
                    onCenterPositionUpdated(
                        pixelsToLatLng(
                            stateHorizontal.value + viewportWidthPx / 2.0,
                            stateVertical.value + viewportHeightPx / 2.0,
                            startX, startY, zoom, scaling, tileSizeValue
                        )
                    )
                }

                RawTileGrid(startX, endX, startY, endY, zoom = zoom, tileSizeDp = tileSizeDp)


                if (overlayProperties.poiOverlay != null) {
                    PoiOverlayLayer(
                        poiOverlay = overlayProperties.poiOverlay,
                        extents = extents,
                        startX, endX, startY, endY, zoom, scaling, tileSizeValue
                    )
                }

                if (overlayProperties.route != null) {
                    RouteLineLayer(
                        overlayProperties.route,
                        extents, startX, endX, startY, endY, zoom, scaling, tileSizeValue
                    )
                }
            }
        }

        if (overlayProperties.mapScaleVisible) {
            Box(Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 8.dp)
            ) {
                MapScaleWidget(
                    extents.mapScaleState,
                    extents.centerState,
                    isSelected = false
                )
            }
        }

        if (overlayProperties.gpsReceptionIconVisible && overlayProperties.gpsReceptionOverlayState != null) {
            Box(Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp)
            ) {
                GpsReceptionIndicator(
                    overlayProperties.gpsReceptionOverlayState
                )
            }
        }

        // TODO add gps overlay indicator

        if (overlayProperties.centerCrossHairsVisible) {
            val strokeWidthDp = 4.dp
            Canvas(
                modifier = Modifier.matchParentSize()
            ) {
                val strokeWidth = strokeWidthDp.toPx()
                drawLine(
                    color = Color.DarkGray,
                    strokeWidth = strokeWidth,
                    start = Offset(this.size.width / 2, 0F),
                    end = Offset(this.size.width / 2, this.size.height)
                )

                drawLine(
                    color = Color.DarkGray,
                    strokeWidth = strokeWidth,
                    start = Offset(0F, size.height / 2),
                    end = Offset(this.size.width, size.height / 2)
                )
            }
        }
    }
}

@Composable
fun BoxWithConstraintsScope.RouteLineLayer(
    route: Route,
    extents: Extents,
    startX : Int,
    endX :  Int,
    startY : Int,
    endY : Int,
    zoom : Int,
    scaling : Float = 2F,
    tileSizeDp : Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
) {

    val canvasWidthPixels = ((endX + 1) - startX) * tileSizeDp * scaling
    val canvasHeightPixels = ((endY + 1) - startY) * tileSizeDp * scaling


    Canvas(
        modifier = Modifier.matchParentSize()
    ) {
        val strokeWidthPx = route.stroke.width.dp.toPx()
        route.path.windowed(2, 1, false).forEach {
            val from = it[0]
            val to = it[1]

            drawLine(
                color = route.color,
                strokeWidth = strokeWidthPx,
                start = latLngToPixels(from, extents, startX, endX, startY, endY, zoom, scaling, tileSizeDp).let {
                    Offset(
                        x = it.fromLeft.toFloat().coerceIn(0F, canvasWidthPixels.toFloat()),
                        y = it.fromTop.toFloat().coerceIn(0F, canvasHeightPixels.toFloat())
                    )
                },
                end = latLngToPixels(to, extents, startX, endX, startY, endY, zoom, scaling, tileSizeDp).let {
                    Offset(
                        x = it.fromLeft.toFloat().coerceIn(0F, canvasWidthPixels.toFloat()),
                        y = it.fromTop.toFloat().coerceIn(0F, canvasHeightPixels.toFloat())
                    )
                }
            )
        }
    }



}

data class DoublePixelOffset(
    val fromLeft : Double,
    val fromTop : Double
)

/** [latLng]'s position in tiles (x, y; fractional) at [zoom]: Web Mercator, as the tiles are drawn. */
fun latLngToTile(latLng: LatLng, zoom: Int): Pair<Double, Double> {
    val n = 2.0.pow(zoom)
    val lat = Math.toRadians(latLng.latitude)
    val x = (latLng.longitude + 180.0) / 360.0 * n
    val y = (1.0 - ln(tan(lat) + 1.0 / cos(lat)) / PI) / 2.0 * n
    return x to y
}

/**
 * [latLng]'s pixel on the tile grid whose top-left tile is ([startX],
 * [startY]): tiles are [tileSizeDp] dp, [scaling] pixels per dp.
 * [extents], [endX], [endY]: unused, kept for the callers.
 */
@Suppress("UNUSED_PARAMETER")
fun latLngToPixels(
    latLng: LatLng,
    extents: Extents,
    startX : Int,
    endX :  Int,
    startY : Int,
    endY : Int,
    zoom : Int,
    scaling : Float = 2F,
    tileSizeDp : Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
) : DoublePixelOffset {
    val (x, y) = latLngToTile(latLng, zoom)
    return DoublePixelOffset(
        fromLeft = (x - startX) * tileSizeDp * scaling,
        fromTop = (y - startY) * tileSizeDp * scaling,
    )
}

/** The inverse of [latLngToPixels]: the position at a pixel of the grid. */
fun pixelsToLatLng(
    fromLeft: Double,
    fromTop: Double,
    startX: Int,
    startY: Int,
    zoom: Int,
    scaling: Float,
    tileSizeDp: Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
): LatLng {
    val n = 2.0.pow(zoom)
    val x = startX + fromLeft / (tileSizeDp * scaling)
    val y = startY + fromTop / (tileSizeDp * scaling)
    val lon = x / n * 360.0 - 180.0
    val lat = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / n))))
    return LatLng(lat, lon)
}

@Composable
fun BoxWithConstraintsScope.PoiOverlayLayer(
    poiOverlay: PoiOverlay,
    extents: Extents,
    startX : Int,
    endX :  Int,
    startY : Int,
    endY : Int,
    zoom : Int,
    scaling : Float = 2F,
    tileSizeDp : Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
) {
    poiOverlay.pois.forEach { poi ->
        val (poiPixelsFromLeft, poiPixelsFromTop) = latLngToPixels(
            poi.position,
            extents, startX, endX, startY, endY, zoom, scaling, tileSizeDp
        )

        Layout(
            modifier = Modifier.matchParentSize(),
            content = {
                poi.icon()
            }
        ) { measurables, constraints ->
            // The icon at its own size (not stretched to the layer), centred
            // on the POI.
            val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                val icon = placeables.firstOrNull() ?: return@layout
                icon.place(
                    IntOffset(
                        poiPixelsFromLeft.roundToInt() - icon.width / 2,
                        poiPixelsFromTop.roundToInt() - icon.height / 2,
                    )
                )
            }
        }
    }
}



@Composable
fun RawTileGrid(
    startX : Int,
    endX :  Int,
    startY : Int,
    endY : Int,
    zoom : Int,
    tileSizeDp : Dp = DisplayMetrics.DEFAULT_TILE_SIZE_DP.dp,
) {
    // Tile numbers wrap around the date line.
    val tilesPerSide = 1 shl zoom
    val rowIterations = (min(startY, endY)..kotlin.math.max(startY, endY)).map { Math.floorMod(it, tilesPerSide) }
    val columnIterations = (min(startX, endX)..kotlin.math.max(startX, endX)).map { Math.floorMod(it, tilesPerSide) }

    // Read once for all the tiles.
    val config = LocalMapTileServices.current.configurationStorage.config
    val debug = config[E39Config.MapConfig.showDebugInfoOnTiles]
    val source = config[E39Config.MapConfig.tileSource]

    Column {
        for (y in rowIterations) {
            Row(
                Modifier.height(tileSizeDp)
            ) {
                for (x in columnIterations) {
                    Column(
                        Modifier.width(tileSizeDp)
                    ) {
                        key(x, y) { TileView(x, y, zoom, debug, source, tileSizeDp = tileSizeDp) }
                    }
                }
            }
        }
    }
}