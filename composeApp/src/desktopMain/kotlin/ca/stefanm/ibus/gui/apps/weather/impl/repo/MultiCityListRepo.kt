package ca.stefanm.ibus.gui.apps.weather.impl.repo

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.views.MultiCityListEditorScreen.CityItem
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/** A user-saved Environment Canada weather station in [MultiCityListRepo] (#173). */
data class SavedWeatherCity(
    val siteId: String,
    val displayName: String,
    val province: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
) : CityItem {
    val normalizedSiteId: String get() = siteId.trim().lowercase()

    override fun cityDisplayName(): String = displayName

    override fun cityDetail(): String = "Environment Canada: ${normalizedSiteId.uppercase()}"

    fun toWeatherCity(): WeatherCity = WeatherCity(
        siteId = normalizedSiteId,
        name = displayName,
        province = province,
        lat = lat,
        lon = lon,
    )

    companion object {
        fun fromWeatherCity(city: WeatherCity): SavedWeatherCity = SavedWeatherCity(
            siteId = city.siteId.trim().lowercase(),
            displayName = city.name.trim().ifEmpty { city.siteId.uppercase() },
            province = city.province?.trim()?.takeIf { it.isNotEmpty() },
            lat = city.lat,
            lon = city.lon,
        )
    }
}

/**
 * Persistent, ordered multi-city list and default/favourite forecast selection for the
 * Weather app (#173). Persists to [E39Config.WeatherConfig] via [ConfigurationStorage].
 */
@ApplicationScope
class MultiCityListRepo internal constructor(
    initialCitiesJson: String,
    initialDefaultSiteId: String?,
    initialFollowGps: Boolean,
    private val persistCitiesJson: (String) -> Unit,
    private val persistDefaultSiteId: (String) -> Unit,
    private val persistFollowGps: (Boolean) -> Unit,
) {

    @Inject
    constructor(configurationStorage: ConfigurationStorage) : this(
        initialCitiesJson = configurationStorage.config[E39Config.WeatherConfig.savedCitiesJson],
        initialDefaultSiteId = configurationStorage.config[E39Config.WeatherConfig.defaultSiteId],
        initialFollowGps = configurationStorage.config[E39Config.WeatherConfig.followGpsDefault],
        persistCitiesJson = { json ->
            configurationStorage.config[E39Config.WeatherConfig.savedCitiesJson] = json
        },
        persistDefaultSiteId = { siteId ->
            configurationStorage.config[E39Config.WeatherConfig.defaultSiteId] = siteId
        },
        persistFollowGps = { follow ->
            configurationStorage.config[E39Config.WeatherConfig.followGpsDefault] = follow
        },
    )

    companion object {
        private val gson = Gson()

        val DEFAULT_CITIES: List<SavedWeatherCity> = listOf(
            SavedWeatherCity("on-118", "Ottawa", "ON", 45.40, -75.69),
            SavedWeatherCity("ab-52", "Calgary", "AB", 51.05, -114.07),
            SavedWeatherCity("ab-50", "Edmonton", "AB", 53.54, -113.49),
        )

        fun serializeCities(cities: List<SavedWeatherCity>): String = gson.toJson(cities)

        fun deserializeCities(json: String): List<SavedWeatherCity>? {
            if (json.isBlank()) return null
            return runCatching {
                val arr = JsonParser.parseString(json).asJsonArray
                val parsed = mutableListOf<SavedWeatherCity>()
                val seen = mutableSetOf<String>()
                for (elem in arr) {
                    if (!elem.isJsonObject) continue
                    val obj = elem.asJsonObject
                    val siteId = obj.get("siteId")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.lowercase()
                        ?.takeIf { it.isNotEmpty() } ?: continue
                    if (!seen.add(siteId)) continue
                    val name = obj.get("displayName")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                        ?.takeIf { it.isNotEmpty() } ?: siteId.uppercase()
                    val province = obj.get("province")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                        ?.takeIf { it.isNotEmpty() }
                    val lat = obj.get("lat")?.takeIf { it.isJsonPrimitive }?.asDouble
                    val lon = obj.get("lon")?.takeIf { it.isJsonPrimitive }?.asDouble
                    parsed.add(SavedWeatherCity(siteId, name, province, lat, lon))
                }
                parsed
            }.getOrNull()
        }
    }

    private val _cities = MutableStateFlow(
        deserializeCities(initialCitiesJson) ?: DEFAULT_CITIES
    )
    val cities: StateFlow<List<SavedWeatherCity>> = _cities.asStateFlow()

    private val _defaultCitySiteId = MutableStateFlow(
        resolveValidDefault(initialDefaultSiteId, _cities.value)
    )
    val defaultCitySiteId: StateFlow<String?> = _defaultCitySiteId.asStateFlow()

    private val _followGpsDefault = MutableStateFlow(initialFollowGps)
    val followGpsDefault: StateFlow<Boolean> = _followGpsDefault.asStateFlow()

    /** Backwards-compatible alias for [cities]. */
    fun getMultiCityList(): StateFlow<List<SavedWeatherCity>> = cities

    /** Persists a new city order (deduplicating by normalized [SavedWeatherCity.siteId]). */
    fun reorderCities(newOrder: List<SavedWeatherCity>) {
        val deduped = newOrder.distinctBy { it.normalizedSiteId }
        _cities.value = deduped
        persistCities(deduped)
        val nextDefault = resolveValidDefault(_defaultCitySiteId.value, deduped)
        if (nextDefault != _defaultCitySiteId.value) {
            _defaultCitySiteId.value = nextDefault
            persistDefault(nextDefault)
        }
    }

    /** Backwards-compatible alias for [reorderCities]. */
    fun updateCityList(new: List<SavedWeatherCity>) = reorderCities(new)

    /**
     * Adds [city] to the end of the list unless a city with the same [SavedWeatherCity.siteId]
     * is already saved. Returns `true` if added, `false` if duplicate.
     */
    fun addCity(city: SavedWeatherCity): Boolean {
        val normalized = city.copy(siteId = city.normalizedSiteId)
        val current = _cities.value
        if (current.any { it.normalizedSiteId == normalized.normalizedSiteId }) {
            return false
        }
        val updated = current + normalized
        _cities.value = updated
        persistCities(updated)
        if (_defaultCitySiteId.value == null) {
            _defaultCitySiteId.value = normalized.normalizedSiteId
            persistDefault(normalized.normalizedSiteId)
        }
        return true
    }

    /**
     * Removes the city with [siteId]. If it was the default city, falls back cleanly to the
     * first remaining city (or `null` if the list becomes empty). Returns `true` if removed.
     */
    fun removeCity(siteId: String): Boolean {
        val key = siteId.trim().lowercase()
        val current = _cities.value
        val updated = current.filterNot { it.normalizedSiteId == key }
        if (updated.size == current.size) return false
        _cities.value = updated
        persistCities(updated)
        if (_defaultCitySiteId.value == key) {
            val fallback = updated.firstOrNull()?.normalizedSiteId
            _defaultCitySiteId.value = fallback
            persistDefault(fallback)
        }
        return true
    }

    /** Selects [siteId] as the default/favourite forecast city and disables GPS auto-follow. */
    fun setDefaultCity(siteId: String?) {
        val normalized = siteId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val resolved = resolveValidDefault(normalized, _cities.value)
        _defaultCitySiteId.value = resolved
        _followGpsDefault.value = false
        persistDefault(resolved)
        runCatching { persistFollowGps(false) }
    }

    /** Toggles automatic nearest-station-by-GPS default selection. */
    fun setFollowGpsDefault(enabled: Boolean) {
        _followGpsDefault.value = enabled
        runCatching { persistFollowGps(enabled) }
    }

    /**
     * Resolves which city should be featured on `WeatherAppHomeScreen`:
     * prefers [nearestGpsCity] when [followGpsDefault] is active, otherwise the saved
     * [defaultCitySiteId], falling back to the first saved city.
     */
    fun effectiveFavouriteCity(nearestGpsCity: WeatherCity? = null): SavedWeatherCity? {
        if (_followGpsDefault.value && nearestGpsCity != null) {
            return SavedWeatherCity.fromWeatherCity(nearestGpsCity)
        }
        val list = _cities.value
        val defId = _defaultCitySiteId.value
        return list.firstOrNull { it.normalizedSiteId == defId } ?: list.firstOrNull()
    }

    private fun resolveValidDefault(candidate: String?, list: List<SavedWeatherCity>): String? {
        val key = candidate?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (key != null && list.any { it.normalizedSiteId == key }) return key
        return list.firstOrNull()?.normalizedSiteId
    }

    private fun persistCities(list: List<SavedWeatherCity>) {
        runCatching { persistCitiesJson(serializeCities(list)) }
    }

    private fun persistDefault(siteId: String?) {
        runCatching { persistDefaultSiteId(siteId.orEmpty()) }
    }
}
