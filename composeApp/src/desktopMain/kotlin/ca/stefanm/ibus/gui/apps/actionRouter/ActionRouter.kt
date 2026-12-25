package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.map.location.LocationRepository
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreenParameters
import ca.stefanm.ibus.gui.map.places.FoundMapPoi
import ca.stefanm.ibus.gui.map.places.MapPoi
import ca.stefanm.ibus.gui.map.repo.GeocodeRepository
import ca.stefanm.ibus.gui.map.repo.MapsBackendException
import ca.stefanm.ibus.gui.map.widget.MapScale
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Domain-agnostic request to show a geographic location on the map (#234, #236).
 *
 * Callers (such as RemoteCompose cards via `map:show_poi`, Calendar events, or Contacts) may
 * provide direct `(lat, lon)` coordinates for instant offline display and/or an [address] string
 * for optional geocoding fallback.
 */
data class MapPointRequest(
    val lat: Double? = null,
    val lon: Double? = null,
    val label: String? = null,
    val subtitle: String? = null,
    val address: String? = null,
) {
    val hasCoordinates: Boolean
        get() = lat != null && lon != null &&
            lat.isFinite() && lon.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0

    val hasAddress: Boolean
        get() = !address.isNullOrBlank()

    val isValid: Boolean
        get() = hasCoordinates || hasAddress

    val displayLabel: String
        get() = label?.trim()?.takeIf { it.isNotEmpty() }
            ?: address?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (hasCoordinates) "%.5f, %.5f".format(lat, lon) else "Map Point"
}

class ActionRouter internal constructor(
    private val mimeTools: MimeTools,
    private val notificationHub: NotificationHub,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val geocodeRepository: GeocodeRepository?,
    private val currentLocationProvider: () -> LatLng?,
    private val coroutineScope: CoroutineScope,
    private val logger: Logger,
) {

    @Inject constructor(
        mimeTools: MimeTools,
        notificationHub: NotificationHub,
        navigationNodeTraverser: NavigationNodeTraverser,
        geocodeRepository: GeocodeRepository,
        locationRepository: LocationRepository,
        coroutineScope: CoroutineScope,
        logger: Logger,
    ) : this(
        mimeTools = mimeTools,
        notificationHub = notificationHub,
        navigationNodeTraverser = navigationNodeTraverser,
        geocodeRepository = geocodeRepository,
        currentLocationProvider = { locationRepository.getPositionStateFlow().value },
        coroutineScope = coroutineScope,
        logger = logger,
    )

    companion object {
        private const val TAG = "ActionRouter"
    }

    // TODO(#236, #198): Replace hardcoded FileAction.VIEW dispatch with a central queryable
    //  handler registry (`availableFileActions` / `availableFolderActions`) so FileSidebar,
    //  FolderSidebar, and cross-app intents all resolve actions through one Intent-style API.
    fun handleFileAction(file : File, action: FileAction) {
        if (action == FileAction.VIEW) {
            viewFile(file, mimeTools.getFileTypeForFile(file))
        }
    }

    /**
     * Opens [MapScreen] centered on an ad-hoc labeled temporary POI (#234, #236).
     *
     * - If [request] provides direct `(lat, lon)`, navigates immediately offline with zero
     *   geocoding round-trip at street/neighbourhood zoom ([MapScale.METERS_400]).
     * - If [request] provides only an [MapPointRequest.address], resolves coordinates asynchronously
     *   via the configured `e39-rpi-maps` gRPC [GeocodeRepository] before opening [MapScreen].
     */
    fun openMapPoint(request: MapPointRequest) {
        if (!request.isValid) {
            postMapError("Invalid map point", "No coordinates or address provided")
            return
        }
        if (request.hasCoordinates) {
            openMapScreenForAdHocPoi(request, MapScale.METERS_400)
            return
        }
        coroutineScope.launch(Dispatchers.IO) {
            resolveAndOpenMapPoint(request, postFailureNotification = true)
        }
    }

    /**
     * Suspending entry point for [openMapPoint]: opens [MapScreen] immediately when coordinates
     * are present, or awaits [GeocodeRepository.geocode] for address-only requests (#234).
     */
    suspend fun resolveAndOpenMapPoint(
        request: MapPointRequest,
        postFailureNotification: Boolean = false,
    ): Result<MapPointRequest> {
        if (!request.isValid) {
            val msg = "Invalid map point: missing coordinates and address"
            if (postFailureNotification) postMapError("Can't open map", msg)
            return Result.failure(IllegalArgumentException(msg))
        }

        if (request.hasCoordinates) {
            openMapScreenForAdHocPoi(request, MapScale.METERS_400)
            return Result.success(request)
        }

        val query = request.address!!.trim()
        val geocoder = geocodeRepository
        if (geocoder == null) {
            val msg = "Geocoder unavailable for '$query'"
            if (postFailureNotification) postMapError("Can't look up address", msg)
            return Result.failure(IllegalStateException(msg))
        }

        val near = currentLocationProvider()
        return geocoder.geocode(query = query, near = near).fold(
            onSuccess = { candidates ->
                val top = candidates.firstOrNull()
                if (top == null) {
                    val msg = "Address not found on the map: $query"
                    if (postFailureNotification) postMapError("Address not found", query)
                    Result.failure(NoSuchElementException(msg))
                } else {
                    val resolved = MapPointRequest(
                        lat = top.location.latitude,
                        lon = top.location.longitude,
                        label = request.label?.trim()?.takeIf { it.isNotEmpty() } ?: top.label,
                        subtitle = request.subtitle,
                        address = request.address?.trim()?.takeIf { it.isNotEmpty() } ?: top.label,
                    )
                    val scale = if (top.precision.isExact || top.precision == GeocodeRepository.Precision.STREET) {
                        MapScale.METERS_400
                    } else {
                        MapScale.KILOMETERS_1_6
                    }
                    openMapScreenForAdHocPoi(resolved, scale)
                    Result.success(resolved)
                }
            },
            onFailure = { e ->
                logger.w(TAG, "Geocoding '$query' failed: $e")
                val (topText, detail) = when (e) {
                    is GeocodeRepository.NoGeocodingData ->
                        "Can't look up addresses" to "This map has no address data"
                    is MapsBackendException.Unavailable ->
                        "Can't reach maps backend" to (e.message ?: "Maps backend unavailable")
                    else ->
                        "Couldn't look up address" to (e.message ?: e.toString())
                }
                if (postFailureNotification) postMapError(topText, detail)
                Result.failure(IllegalStateException("$topText: $detail", e))
            },
        )
    }

    private fun openMapScreenForAdHocPoi(request: MapPointRequest, scale: MapScale) {
        val center = LatLng(request.lat!!, request.lon!!)
        val label = request.displayLabel
        val details = buildMap {
            request.subtitle?.trim()?.takeIf { it.isNotEmpty() }?.let { put("subtitle", it) }
            request.address?.trim()?.takeIf {
                it.isNotEmpty() && !it.equals(label.trim(), ignoreCase = true)
            }?.let { put("address", it) }
            put("coordinates", "%.5f, %.5f".format(center.latitude, center.longitude))
        }
        val found = FoundMapPoi(
            poi = MapPoi(
                id = 1L,
                name = label,
                location = center,
                category = null,
                details = details,
            ),
            distanceMeters = 0.0,
        )
        navigationNodeTraverser.navigateToNodeWithParameters(
            MapScreen::class.java,
            MapScreenParameters.PoiBrowser(
                center = center,
                pois = listOf(found),
                poiMode = MapScreenParameters.MapScreenOpenMode.PoiBrowser.PoiMode.BrowseOfferNavigation,
                preSelected = found,
                initialScale = scale,
            ),
        )
    }

    private fun postMapError(topText: String, contentText: String) {
        notificationHub.postNotificationBackground(
            Notification(
                Notification.NotificationImage.MAP_GENERAL,
                topText,
                contentText,
            )
        )
    }

    private fun viewFile(file: File, fileType: FileType) {
        when (fileType) {
            FileType.Archive -> notifyActionUnsupported()
            FileType.Audio -> notifyActionUnsupported()
            FileType.Movie -> viewMovie(file)
            FileType.Other -> notifyActionUnsupported()
            FileType.PDF -> viewPdf(file)
            FileType.Picture -> viewPicture(file)
            FileType.TextFile -> notifyActionUnsupported()
            FileType.Unknown -> notifyActionUnsupported()
        }
    }
    private fun notifyActionUnsupported() {
        notificationHub.postNotificationBackground(Notification(
            Notification.NotificationImage.ALERT_TRIANGLE,
            "Action unsupported for filetype."
        ))
    }
    private fun viewPdf(file: File) {
        PdfViewerScreen.openWithFilename(navigationNodeTraverser, filename = file)
    }
    private fun viewMovie(file: File) {
        VideoPlayerScreen.openWithFile(navigationNodeTraverser, VideoPlayerScreen.VideoPlayerScreenParams(
            file, callOnPlaybackEnd = { navigationNodeTraverser.goBack() }
        ))
    }

    private fun viewPicture(file: File) {
        ImageViewerScreen.openForBrowse(navigationNodeTraverser, file)
    }
}