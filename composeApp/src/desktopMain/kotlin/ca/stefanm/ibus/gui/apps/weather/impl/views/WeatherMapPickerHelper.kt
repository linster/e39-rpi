package ca.stefanm.ibus.gui.apps.weather.impl.views

import ca.stefanm.ibus.gui.apps.weather.impl.api.EnvCanadaGeoJsonParser
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.SavedWeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreenParameters
import ca.stefanm.ibus.gui.map.places.FoundMapPoi
import ca.stefanm.ibus.gui.map.places.MapPoi
import ca.stefanm.ibus.gui.map.widget.MapScale
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class WeatherMapPickAction {
    ADD_CITY,
    SET_DEFAULT,
}

/**
 * Pure mapping & orchestration helpers for picking an Environment Canada weather station
 * directly on `MapScreen` using its built-in `PoiBrowser(PoiMode.Select)` mode (#213).
 */
object WeatherMapPickerHelper {

    /** Default fallback center: Ottawa, ON. */
    val DEFAULT_MAP_CENTER: LatLng = LatLng(45.40, -75.69)

    /** Regional zoom scale so multiple Environment Canada stations appear immediately on screen. */
    val WEATHER_MAP_INITIAL_SCALE: MapScale = MapScale.KILOMETERS_100

    private const val EXACT_COORD_EPSILON = 1e-4

    /**
     * Resolves the initial map center: current GPS fix -> current favourite city's coordinates ->
     * first saved city with coordinates -> Canada/Ottawa default.
     */
    fun resolveInitialCenter(
        gpsPosition: LatLng?,
        favouriteCity: SavedWeatherCity?,
        savedCities: List<SavedWeatherCity>,
    ): LatLng {
        if (gpsPosition != null) return gpsPosition
        if (favouriteCity?.lat != null && favouriteCity.lon != null) {
            return LatLng(favouriteCity.lat, favouriteCity.lon)
        }
        val firstWithCoords = savedCities.firstOrNull { it.lat != null && it.lon != null }
        if (firstWithCoords != null) {
            return LatLng(firstWithCoords.lat!!, firstWithCoords.lon!!)
        }
        return DEFAULT_MAP_CENTER
    }

    /** Maps a [WeatherCity] with valid coordinates to a [MapPoi] compatible with `MapPoiLabels`. */
    fun toMapPoi(city: WeatherCity, id: Long): MapPoi? {
        val lat = city.lat ?: return null
        val lon = city.lon ?: return null
        val displayName = if (!city.province.isNullOrBlank()) {
            "${city.name}, ${city.province}"
        } else {
            city.name
        }
        val details = buildMap {
            put("operator", "Environment Canada")
            put("iata", city.shortCode)
            city.region?.trim()?.takeIf { it.isNotEmpty() }?.let { put("addr:city", it) }
        }
        return MapPoi(
            id = id,
            name = displayName,
            location = LatLng(lat, lon),
            category = null,
            details = details,
        )
    }

    /** Converts all Environment Canada stations with coordinates to [FoundMapPoi]s sorted nearest to [center]. */
    fun toFoundMapPois(cities: List<WeatherCity>, center: LatLng): List<FoundMapPoi> =
        cities.mapIndexedNotNull { index, city ->
            val poi = toMapPoi(city, id = index.toLong() + 1L) ?: return@mapIndexedNotNull null
            val distanceMeters = EnvCanadaGeoJsonParser.haversineKm(
                center.latitude,
                center.longitude,
                poi.location.latitude,
                poi.location.longitude,
            ) * 1000.0
            FoundMapPoi(poi = poi, distanceMeters = distanceMeters)
        }.sortedBy { it.distanceMeters }

    /**
     * Resolves a [LatLng] returned by `MapScreenResult.PointSelectedResult` back to its [WeatherCity]:
     * checks exact coordinate match first, then nearest station within [maxDistanceKm].
     */
    fun resolveSelectedCity(
        selectedLocation: LatLng,
        cities: List<WeatherCity>,
        maxDistanceKm: Double = 50.0,
    ): WeatherCity? {
        val withCoords = cities.filter { it.lat != null && it.lon != null }
        if (withCoords.isEmpty()) return null

        val exact = withCoords.firstOrNull { c ->
            abs(c.lat!! - selectedLocation.latitude) < EXACT_COORD_EPSILON &&
                abs(c.lon!! - selectedLocation.longitude) < EXACT_COORD_EPSILON
        }
        if (exact != null) return exact

        val nearest = EnvCanadaGeoJsonParser.findNearest(withCoords, selectedLocation.latitude, selectedLocation.longitude)
            ?: return null
        val distKm = EnvCanadaGeoJsonParser.haversineKm(
            selectedLocation.latitude,
            selectedLocation.longitude,
            nearest.lat!!,
            nearest.lon!!,
        )
        return nearest.takeIf { distKm <= maxDistanceKm }
    }

    /** Loads all Environment Canada stations and opens `MapScreen` in `PoiBrowser(PoiMode.Select)`. */
    fun launchWeatherCityMapPicker(
        scope: CoroutineScope,
        weatherRepository: WeatherRepository,
        multiCityListRepo: MultiCityListRepo,
        gpsPosition: LatLng?,
        navigationNodeTraverser: NavigationNodeTraverser,
        notificationHub: NotificationHub,
        onLaunched: () -> Unit = {},
    ) {
        scope.launch {
            weatherRepository.allCities().fold(
                onSuccess = { stations ->
                    val center = resolveInitialCenter(
                        gpsPosition = gpsPosition,
                        favouriteCity = multiCityListRepo.effectiveFavouriteCity(),
                        savedCities = multiCityListRepo.cities.value,
                    )
                    val pois = toFoundMapPois(stations, center)
                    if (pois.isEmpty()) {
                        notificationHub.postNotificationBackground(
                            Notification(
                                Notification.NotificationImage.ALERT_CIRCLE,
                                "No stations available",
                                "Environment Canada station directory had no coordinates.",
                            )
                        )
                        return@fold
                    }
                    onLaunched()
                    navigationNodeTraverser.navigateToNodeWithParameters(
                        MapScreen::class.java,
                        MapScreenParameters.PoiBrowser(
                            center = center,
                            pois = pois,
                            poiMode = MapScreenParameters.MapScreenOpenMode.PoiBrowser.PoiMode.Select,
                            preSelected = pois.firstOrNull(),
                            initialScale = WEATHER_MAP_INITIAL_SCALE,
                        ),
                    )
                },
                onFailure = { err ->
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.ALERT_TRIANGLE,
                            "Map station load failed",
                            err.message ?: "Could not load Environment Canada station list",
                        )
                    )
                },
            )
        }
    }

    /** Applies a map-picked location to [MultiCityListRepo], refreshes weather, and posts confirmation. */
    suspend fun applyMapPickedLocation(
        location: LatLng,
        action: WeatherMapPickAction,
        weatherRepository: WeatherRepository,
        multiCityListRepo: MultiCityListRepo,
        notificationHub: NotificationHub,
    ): SavedWeatherCity? {
        val stations = weatherRepository.allCities().getOrElse { err ->
            notificationHub.postNotificationBackground(
                Notification(
                    Notification.NotificationImage.ALERT_TRIANGLE,
                    "Station lookup failed",
                    err.message ?: "Could not resolve selected map station",
                )
            )
            return null
        }

        val matched = resolveSelectedCity(location, stations)
        if (matched == null) {
            notificationHub.postNotificationBackground(
                Notification(
                    Notification.NotificationImage.ALERT_CIRCLE,
                    "No Environment Canada station found",
                    "Selected point was not near a weather station.",
                )
            )
            return null
        }

        val saved = SavedWeatherCity.fromWeatherCity(matched)
        val added = multiCityListRepo.addCity(saved)
        if (action == WeatherMapPickAction.SET_DEFAULT) {
            multiCityListRepo.setDefaultCity(saved.normalizedSiteId)
            weatherRepository.refreshCity(saved.normalizedSiteId)
            notificationHub.postNotificationBackground(
                Notification(
                    Notification.NotificationImage.NONE,
                    "Default forecast: ${saved.displayName}",
                    saved.cityDetail(),
                )
            )
        } else {
            if (added) {
                weatherRepository.refreshCity(saved.normalizedSiteId)
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.NONE,
                        "Added ${saved.displayName}",
                        saved.cityDetail(),
                    )
                )
            } else {
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.ALERT_CIRCLE,
                        "${saved.displayName} is already saved",
                    )
                )
            }
        }
        return saved
    }
}
