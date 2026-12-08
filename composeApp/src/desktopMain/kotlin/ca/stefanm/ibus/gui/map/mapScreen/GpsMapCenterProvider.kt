package ca.stefanm.ibus.gui.map.mapScreen

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.map.guidance.GuidanceService
import ca.stefanm.ibus.gui.map.location.LocationRepository
import ca.stefanm.ibus.gui.map.widget.MapScale
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayMetricsRepository
import ca.stefanm.ibus.lib.logging.Logger
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * Where the browsing map is centred: where the user put it, or, while
 * following the GPS, on the car. Following, the map only pans when the GPS
 * point gets within [EDGE_MARGIN_DP] of the map's edge (or leaves it): then it
 * re-centres on the point, so the dot crosses most of the map between pans.
 *
 * The map widget (MapViewer) shows 256 dp Web Mercator tiles at the
 * MapScale's zoom level and reports its size ([onMapViewportChanged]), so
 * where a point lands on it is plain arithmetic.
 */
@ApplicationScope
class GpsMapCenterProvider internal constructor(
    private val gpsPositions: StateFlow<LatLng?>,
    coroutineScope: CoroutineScope,
    initialCenter: LatLng,
    initialZoom: MapScale,
    initialFollow: Boolean,
    private val logger: Logger,
    initialWidthDp: Double = DEFAULT_WIDTH_DP,
    initialHeightDp: Double = DEFAULT_HEIGHT_DP,
    initialTileSizeDp: Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
) {

    @Inject constructor(
        locationRepository: LocationRepository,
        configurationStorage: ConfigurationStorage,
        displayMetricsRepository: DisplayMetricsRepository,
        coroutineScope: CoroutineScope,
        logger: Logger
    ) : this(
        gpsPositions = locationRepository.getPositionStateFlow(),
        coroutineScope = coroutineScope,
        initialCenter = configurationStorage.config[E39Config.MapConfig.defaultMapCenter].let { LatLng(it.first, it.second) },
        initialZoom = MapScale.KILOMETERS_1_6,
        initialFollow = configurationStorage.config[E39Config.MapConfig.followGpsByDefault],
        logger = logger,
        initialWidthDp = displayMetricsRepository.metrics.value.logicalSize.width.value.toDouble(),
        initialHeightDp = displayMetricsRepository.metrics.value.logicalSize.height.value.toDouble(),
        initialTileSizeDp = displayMetricsRepository.metrics.value.mapTileSizeDp.value.toDouble(),
    )

    companion object {
        const val TAG = "GpsMapCenterProvider"
        /**
         * Fallback viewport size until [onMapViewportChanged] reports the
         * measured [MapViewer] viewport.
         */
        const val DEFAULT_WIDTH_DP = 800.0
        const val DEFAULT_HEIGHT_DP = 427.0
        /** Maximum edge margin (dp) on standard/wide screens; smaller screens scale down via [edgeMarginDp]. */
        const val EDGE_MARGIN_DP = 40.0
        const val EDGE_MARGIN_FRACTION = 0.12
        const val MIN_EDGE_MARGIN_DP = 12.0
        /** A reported centre within this of [center] isn't a pan (rounding). */
        private const val SAME_CENTER_DP = 1.0

        /**
         * Margin from the map edge that triggers re-centring: 12% of the shorter
         * viewport dimension, clamped to [[MIN_EDGE_MARGIN_DP], [EDGE_MARGIN_DP]],
         * so tiny screens like 320×170 still leave comfortable travel before panning.
         */
        fun edgeMarginDp(widthDp: Double, heightDp: Double): Double =
            (min(widthDp, heightDp) * EDGE_MARGIN_FRACTION).coerceIn(MIN_EDGE_MARGIN_DP, EDGE_MARGIN_DP)

        /** [point]'s offset from [center] on the map at [zoom], in dp: (right, down). */
        fun offsetDp(
            center: LatLng,
            point: LatLng,
            zoom: MapScale,
            tileSizeDp: Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
        ): Pair<Double, Double> {
            val worldDp = tileSizeDp * 2.0.pow(zoom.mapZoomLevel)
            fun x(p: LatLng) = (p.longitude + 180.0) / 360.0 * worldDp
            fun y(p: LatLng): Double {
                val lat = Math.toRadians(p.latitude)
                return (1.0 - ln(tan(lat) + 1.0 / cos(lat)) / PI) / 2.0 * worldDp
            }
            return (x(point) - x(center)) to (y(point) - y(center))
        }

        /**
         * Whether [point] is within [edgeMarginDp] of the edge of a
         * [widthDp] x [heightDp] map at [center], or off it.
         */
        fun nearEdge(
            center: LatLng,
            point: LatLng,
            zoom: MapScale,
            widthDp: Double,
            heightDp: Double,
            tileSizeDp: Double = DisplayMetrics.DEFAULT_TILE_SIZE_DP.toDouble(),
        ): Boolean {
            val margin = edgeMarginDp(widthDp, heightDp)
            val (dx, dy) = offsetDp(center, point, zoom, tileSizeDp)
            return abs(dx) > widthDp / 2 - margin || abs(dy) > heightDp / 2 - margin
        }
    }

    private val _center = MutableStateFlow(initialCenter)
    /** Where the map should be centred. */
    val center: StateFlow<LatLng> = _center.asStateFlow()

    private val _followGps = MutableStateFlow(initialFollow)
    /** Whether [center] follows the GPS. */
    val followGps: StateFlow<Boolean> = _followGps.asStateFlow()

    private var zoom: MapScale = initialZoom
    private var widthDp = initialWidthDp
    private var heightDp = initialHeightDp
    private var tileSizeDp = initialTileSizeDp
    /** Following without having centred on a fix yet (from [initialFollow]): the first fix centres the map. */
    private var awaitingFix = initialFollow
    private val lock = Any()

    init {
        coroutineScope.launch {
            gpsPositions.collect { position -> if (position != null) onGpsPosition(position) }
        }
    }

    /**
     * The user moved the map to [userPos] or zoomed to [zoom] (the map's pan
     * and zoom controls). A pan stops following the GPS; a zoom alone
     * doesn't (and may bring the GPS point near the edge: then it re-centres).
     */
    fun onUserMapCenterChanged(userPos: LatLng, zoom: MapScale) = synchronized(lock) {
        this.zoom = zoom
        val (dx, dy) = offsetDp(_center.value, userPos, zoom, tileSizeDp)
        if (abs(dx) > SAME_CENTER_DP || abs(dy) > SAME_CENTER_DP) {
            _followGps.value = false
            _center.value = userPos
            return@synchronized
        }
        if (_followGps.value) gpsPositions.value?.let { recentreIfNearEdge(it) }
    }

    /**
     * The map's size on screen, in dp (MapViewer's viewport: it depends on
     * the display profile and the bottom bar). Following, a smaller map may put
     * the GPS point near the edge: then it re-centres.
     */
    fun onMapViewportChanged(
        widthDp: Double,
        heightDp: Double,
        tileSizeDp: Double = this.tileSizeDp,
    ) = synchronized(lock) {
        this.widthDp = widthDp
        this.heightDp = heightDp
        this.tileSizeDp = tileSizeDp
        if (_followGps.value) gpsPositions.value?.let { recentreIfNearEdge(it) }
    }

    /**
     * [follow]: centre on the GPS point now and follow it; false (and no
     * change) without a GPS position yet. Not [follow]: stop following.
     */
    fun followGps(follow: Boolean): Boolean = synchronized(lock) {
        logger.d(TAG, "Setting followGps($follow")
        if (!follow) {
            _followGps.value = false
            return@synchronized true
        }
        val position = gpsPositions.value ?: return@synchronized false
        _center.value = position
        _followGps.value = true
        awaitingFix = false
        true
    }

    private fun onGpsPosition(position: LatLng) = synchronized(lock) {
        if (!_followGps.value) return@synchronized
        if (awaitingFix) {
            awaitingFix = false
            _center.value = position
        } else {
            recentreIfNearEdge(position)
        }
    }

    private fun recentreIfNearEdge(position: LatLng) {
        if (nearEdge(_center.value, position, zoom, widthDp, heightDp, tileSizeDp)) _center.value = position
    }
}
