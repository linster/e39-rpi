package ca.stefanm.ibus.gui.apps.actionRouter.apps.maps

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.map.location.LocationRepository
import ca.stefanm.ibus.gui.map.repo.GeocodeRepository
import ca.stefanm.ibus.gui.map.repo.MapsBackendException
import ca.stefanm.ibus.lib.logging.Logger
import com.javadocmd.simplelatlng.LatLng
import javax.inject.Inject

/**
 * Creates [ActionSubject.LocationSubject] instances backed by [GeocodeRepository] so callers
 * (Newsreader, Contacts, Calendar, etc.) don't duplicate geocoding and error-mapping logic
 * when constructing an [ActionSubject.UnresolvedAddress].
 */
class LocationSubjectFactory internal constructor(
    private val geocodeRepository: GeocodeRepository?,
    private val currentLocationProvider: () -> LatLng?,
    private val logger: Logger,
) {
    @Inject constructor(
        geocodeRepository: GeocodeRepository,
        locationRepository: LocationRepository,
        logger: Logger,
    ) : this(
        geocodeRepository = geocodeRepository,
        currentLocationProvider = { locationRepository.getPositionStateFlow().value },
        logger = logger,
    )

    companion object {
        private const val TAG = "LocationSubjectFactory"
    }

    fun fromCoordinates(
        lat: Double,
        lon: Double,
        label: String? = null,
        subtitle: String? = null,
        address: String? = null,
    ): ActionSubject.LocationWithName = ActionSubject.LocationWithName(
        location = LatLng(lat, lon),
        name = label?.trim().orEmpty(),
        subtitle = subtitle,
        address = address,
    )

    fun fromAddress(
        address: String,
        label: String? = null,
        subtitle: String? = null,
    ): ActionSubject.UnresolvedAddress = ActionSubject.UnresolvedAddress(
        address = address.trim(),
        label = label,
        subtitle = subtitle,
        geocode = ::geocodeAddress,
    )

    suspend fun geocodeAddress(address: String): Result<LatLng> {
        val query = address.trim()
        if (query.isEmpty()) {
            return Result.failure(IllegalArgumentException("Address is blank"))
        }
        val geocoder = geocodeRepository
            ?: return Result.failure(IllegalStateException("Geocoder unavailable for '$query'"))

        val near = currentLocationProvider()
        return geocoder.geocode(query = query, near = near).fold(
            onSuccess = { candidates ->
                val top = candidates.firstOrNull()
                if (top == null) {
                    Result.failure(NoSuchElementException("Address not found: $query"))
                } else {
                    Result.success(top.location)
                }
            },
            onFailure = { e ->
                logger.w(TAG, "Geocoding '$query' failed: $e")
                val msg = when (e) {
                    is GeocodeRepository.NoGeocodingData ->
                        "This map has no address data"
                    is MapsBackendException.Unavailable ->
                        e.message ?: "Maps backend unavailable"
                    else ->
                        e.message ?: "Couldn't look up address"
                }
                Result.failure(IllegalStateException(msg, e))
            },
        )
    }
}
