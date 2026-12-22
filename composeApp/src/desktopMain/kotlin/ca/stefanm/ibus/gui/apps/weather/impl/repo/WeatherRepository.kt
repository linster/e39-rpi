package ca.stefanm.ibus.gui.apps.weather.impl.repo

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.weather.impl.api.EnvCanadaApiClient
import ca.stefanm.ibus.gui.apps.weather.impl.api.EnvCanadaGeoJsonParser
import ca.stefanm.ibus.gui.apps.weather.impl.models.CityWeatherReport
import ca.stefanm.ibus.gui.apps.weather.impl.models.CurrentConditions
import ca.stefanm.ibus.gui.apps.weather.impl.models.ForecastPeriod
import ca.stefanm.ibus.gui.apps.weather.impl.models.HourlyForecast
import ca.stefanm.ibus.gui.apps.weather.impl.models.SunTimes
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherAlert
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherCity
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/** One-click debug & test weather scenarios for [FakeWeatherRepository] (#171, #174). */
enum class WeatherScenarioPreset(val label: String) {
    SUNNY("Sunny 24°C (00)"),
    RAIN("Rain 12°C (12)"),
    SNOWSTORM("Snowstorm -14°C (17)"),
    THUNDERSTORM_HAIL("T-Storm Hail 28°C (46)"),
    CLEAR_NIGHT("Clear Night -3°C (30)"),
    OFFLINE_ERROR("Simulate Fetch Error"),
}

/**
 * Layered weather data source decoupling Environment Canada HTTP/cache ([EnvironmentCanadaWeatherRepository])
 * and simulation ([FakeWeatherRepository]) from Weather screens and `WeatherAppViewDebugWindow` (#171, #174).
 */
interface WeatherRepository {
    val isFake: Boolean
    val reports: StateFlow<Map<String, CityWeatherReport>>
    val lastSyncError: StateFlow<String?>
    val lastCacheHit: StateFlow<Boolean>

    suspend fun refreshCity(siteId: String, forceNetwork: Boolean = false): Result<CityWeatherReport>
    suspend fun refreshAll(siteIds: List<String>, forceNetwork: Boolean = false): Result<Unit>
    /** Full cached Environment Canada station directory with coordinates (#213). */
    suspend fun allCities(): Result<List<WeatherCity>>
    suspend fun searchCities(query: String): Result<List<WeatherCity>>
    suspend fun findNearestCity(lat: Double, lon: Double): Result<WeatherCity?>
    fun clearCache()
}

/**
 * Production repository backed by Environment Canada (`api.weather.gc.ca`) with an on-disk
 * GeoJSON cache so the last known forecast stays available offline (#171).
 */
class EnvironmentCanadaWeatherRepository internal constructor(
    private val apiClient: EnvCanadaApiClient,
    private val logger: Logger,
    private val cacheDir: File,
    private val minRefreshAgeMs: Long,
) : WeatherRepository {

    companion object {
        const val TAG = "EnvCanadaWeatherRepo"
        const val DEFAULT_MIN_REFRESH_AGE_MS = 15L * 60L * 1000L

        fun defaultCacheDir(): File {
            val base = System.getenv("E39_CONFIG_DIR")?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { File(it) }
                ?: File(System.getProperty("user.home"), ".cache/e39-rpi")
            return File(base, "weather-cache")
        }
    }

    override val isFake: Boolean = false

    private val _reports = MutableStateFlow<Map<String, CityWeatherReport>>(emptyMap())
    override val reports: StateFlow<Map<String, CityWeatherReport>> = _reports.asStateFlow()

    private val _lastSyncError = MutableStateFlow<String?>(null)
    override val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

    private val _lastCacheHit = MutableStateFlow(false)
    override val lastCacheHit: StateFlow<Boolean> = _lastCacheHit.asStateFlow()

    @Volatile
    private var cachedDirectory: List<WeatherCity>? = null

    override suspend fun refreshCity(siteId: String, forceNetwork: Boolean): Result<CityWeatherReport> =
        withContext(Dispatchers.IO) {
            val id = siteId.trim().lowercase()
            val existing = _reports.value[id]
            val now = Instant.now()

            if (!forceNetwork && existing != null && !existing.fromCache) {
                val ageMs = now.toEpochMilli() - existing.fetchedAt.toEpochMilli()
                if (ageMs in 0 until minRefreshAgeMs) {
                    _lastCacheHit.value = true
                    return@withContext Result.success(existing)
                }
            }

            val fetched = apiClient.fetchCityJson(id)
            if (fetched.isSuccess) {
                val json = fetched.getOrThrow()
                val parsed = EnvCanadaGeoJsonParser.parseCityReport(json, fetchedAt = now, fromCache = false)
                if (parsed != null) {
                    writeCacheFile(id, json)
                    _reports.value = _reports.value + (id to parsed)
                    _lastSyncError.value = null
                    _lastCacheHit.value = false
                    return@withContext Result.success(parsed)
                }
                val err = IllegalStateException("Could not parse Environment Canada GeoJSON for $id")
                _lastSyncError.value = err.message
                return@withContext Result.failure(err)
            }

            // Network failed: fall back cleanly to on-disk cached GeoJSON if available.
            val errMsg = fetched.exceptionOrNull()?.message ?: "Network error fetching $id"
            _lastSyncError.value = errMsg
            val cached = readCachedReport(id)
            if (cached != null) {
                logger.i(TAG, "Serving cached offline weather for $id after fetch failure: $errMsg")
                _reports.value = _reports.value + (id to cached)
                _lastCacheHit.value = true
                return@withContext Result.success(cached)
            }
            Result.failure(fetched.exceptionOrNull() ?: IllegalStateException(errMsg))
        }

    override suspend fun refreshAll(siteIds: List<String>, forceNetwork: Boolean): Result<Unit> {
        var firstError: Throwable? = null
        for (id in siteIds.distinct()) {
            refreshCity(id, forceNetwork = forceNetwork).onFailure { if (firstError == null) firstError = it }
        }
        return if (firstError != null) Result.failure(firstError!!) else Result.success(Unit)
    }

    override suspend fun allCities(): Result<List<WeatherCity>> = loadDirectory()

    override suspend fun searchCities(query: String): Result<List<WeatherCity>> {
        val dir = loadDirectory().getOrElse { return Result.failure(it) }
        val q = query.trim().lowercase()
        if (q.isEmpty()) return Result.success(dir.take(50))
        return Result.success(
            dir.filter { c ->
                c.name.lowercase().contains(q) ||
                    c.siteId.lowercase().contains(q) ||
                    (c.region?.lowercase()?.contains(q) == true)
            }.take(50)
        )
    }

    override suspend fun findNearestCity(lat: Double, lon: Double): Result<WeatherCity?> {
        val dir = loadDirectory().getOrElse { return Result.failure(it) }
        return Result.success(EnvCanadaGeoJsonParser.findNearest(dir, lat, lon))
    }

    override fun clearCache() {
        cachedDirectory = null
        _reports.value = emptyMap()
        _lastCacheHit.value = false
        _lastSyncError.value = null
        runCatching {
            if (cacheDir.isDirectory) {
                cacheDir.listFiles()?.forEach { it.delete() }
            }
        }
    }

    private suspend fun loadDirectory(): Result<List<WeatherCity>> = withContext(Dispatchers.IO) {
        cachedDirectory?.let { return@withContext Result.success(it) }
        val fetched = apiClient.fetchCityDirectoryJson()
        if (fetched.isSuccess) {
            val json = fetched.getOrThrow()
            val list = EnvCanadaGeoJsonParser.parseCityDirectory(json)
            if (list.isNotEmpty()) {
                writeCacheFile("_directory", json)
                cachedDirectory = list
                return@withContext Result.success(list)
            }
        }
        val cachedFile = File(cacheDir, "_directory.json")
        if (cachedFile.isFile) {
            val list = EnvCanadaGeoJsonParser.parseCityDirectory(cachedFile.readText())
            if (list.isNotEmpty()) {
                cachedDirectory = list
                return@withContext Result.success(list)
            }
        }
        Result.failure(fetched.exceptionOrNull() ?: IllegalStateException("Could not load Environment Canada city list"))
    }

    private fun cacheFile(siteId: String): File = File(cacheDir, "${siteId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.json")

    private fun writeCacheFile(key: String, json: String) {
        runCatching {
            cacheDir.mkdirs()
            val target = cacheFile(key)
            val tmp = File(cacheDir, "${target.name}.new")
            tmp.writeText(json)
            tmp.renameTo(target)
        }
    }

    private fun readCachedReport(siteId: String): CityWeatherReport? = runCatching {
        val f = cacheFile(siteId)
        if (!f.isFile || !f.canRead()) return null
        EnvCanadaGeoJsonParser.parseCityReport(
            json = f.readText(),
            fetchedAt = Instant.ofEpochMilli(f.lastModified()),
            fromCache = true,
        )
    }.getOrNull()
}

/**
 * Controllable in-memory weather repository for desktop dev, `WeatherAppViewDebugWindow`,
 * and `uitest` (#171, #174).
 */
@ApplicationScope
class FakeWeatherRepository @Inject constructor(
    private val logger: Logger,
) : WeatherRepository {

    companion object {
        const val TAG = "FakeWeatherRepo"

        val OTTAWA = WeatherCity("on-118", "Ottawa", "ON", "Ottawa North - Kanata - Orléans", 45.40, -75.69)
        val CALGARY = WeatherCity("ab-52", "Calgary", "AB", "City of Calgary", 51.05, -114.07)
        val EDMONTON = WeatherCity("ab-50", "Edmonton", "AB", "City of Edmonton", 53.54, -113.49)
        val VANCOUVER = WeatherCity("bc-74", "Vancouver", "BC", "Metro Vancouver", 49.28, -123.12)
        val KINGSTON = WeatherCity("on-69", "Kingston", "ON", "Kingston - Odessa - Frontenac Islands", 44.23, -76.48)
        val CORNWALL = WeatherCity("on-152", "Cornwall", "ON", "Cornwall - Lancaster", 45.02, -74.73)
        val MONTREAL = WeatherCity("qc-147", "Montréal", "QC", "Montréal Island", 45.50, -73.57)
        val TORONTO = WeatherCity("on-143", "Toronto", "ON", "City of Toronto", 43.65, -79.38)

        val SAMPLE_CITIES = listOf(OTTAWA, CALGARY, EDMONTON, VANCOUVER)
        val DIRECTORY_CITIES = listOf(OTTAWA, CALGARY, EDMONTON, VANCOUVER, KINGSTON, CORNWALL, MONTREAL, TORONTO)

        fun buildReportForPreset(
            city: WeatherCity,
            preset: WeatherScenarioPreset,
            now: Instant = Instant.now(),
        ): CityWeatherReport = when (preset) {
            WeatherScenarioPreset.SUNNY -> CityWeatherReport(
                city = city,
                current = CurrentConditions(
                    temperatureC = 24.0,
                    feelsLikeC = 26.0,
                    conditionText = "Sunny",
                    iconCode = 0,
                    humidityPercent = 48,
                    windKmh = 12,
                    windDirection = "SW",
                    pressureKpa = 101.8,
                    pressureTendency = "steady",
                    visibilityKm = 24.0,
                    observedAt = now,
                ),
                dailyForecasts = listOf(
                    ForecastPeriod("Today", 25, true, "Sunny", "Sunny. Wind southwest 15 km/h. High 25. Humidex 27.", 0, 0),
                    ForecastPeriod("Tonight", 14, false, "Clear", "Clear. Wind light. Low 14.", 0, 30),
                    ForecastPeriod("Tomorrow", 26, true, "Mainly sunny", "Mainly sunny. High 26. Humidex 28.", 10, 1),
                    ForecastPeriod("Tomorrow night", 15, false, "Clear", "Clear. Low 15.", 0, 30),
                    ForecastPeriod("Monday", 23, true, "Partly cloudy", "A mix of sun and cloud. High 23.", 20, 2),
                    ForecastPeriod("Monday night", 12, false, "Cloudy periods", "Cloudy periods. Low 12.", 10, 32),
                    ForecastPeriod("Tuesday", 21, true, "Chance of showers", "Cloudy with 40 percent chance of afternoon showers. High 21.", 40, 6),
                    ForecastPeriod("Tuesday night", 11, false, "Clearing", "Clearing near midnight. Low 11.", 20, 35),
                    ForecastPeriod("Wednesday", 24, true, "Sunny", "Sunny. High 24.", 0, 0),
                    ForecastPeriod("Wednesday night", 13, false, "Clear", "Clear. Low 13.", 0, 30),
                    ForecastPeriod("Thursday", 27, true, "Mainly sunny", "Mainly sunny and warm. High 27.", 10, 1),
                    ForecastPeriod("Thursday night", 16, false, "A few clouds", "A few clouds. Low 16.", 10, 31),
                    ForecastPeriod("Friday", 22, true, "Mix of sun and cloud", "A mix of sun and cloud with 30 percent chance of showers. High 22.", 30, 22),
                    ForecastPeriod("Friday night", 12, false, "Partly cloudy", "Partly cloudy. Low 12.", 10, 32),
                ),
                hourlyForecasts = (1..6).map { h ->
                    HourlyForecast(now.plus(h.toLong(), ChronoUnit.HOURS), 24 - h / 2, "Sunny", 0, 0, 12, "SW")
                },
                sunTimes = SunTimes(now.minus(6, ChronoUnit.HOURS), now.plus(6, ChronoUnit.HOURS)),
                fetchedAt = now,
            )
            WeatherScenarioPreset.RAIN -> CityWeatherReport(
                city = city,
                current = CurrentConditions(
                    temperatureC = 12.0,
                    feelsLikeC = 11.0,
                    conditionText = "Rain",
                    iconCode = 12,
                    humidityPercent = 88,
                    windKmh = 22,
                    windGustKmh = 35,
                    windDirection = "E",
                    pressureKpa = 100.2,
                    pressureTendency = "falling",
                    visibilityKm = 8.0,
                    observedAt = now,
                ),
                dailyForecasts = listOf(
                    ForecastPeriod("Today", 13, true, "Rain", "Rain. Amount 15 mm. Wind east 20 km/h gusting to 35. High 13.", 80, 12),
                    ForecastPeriod("Tonight", 8, false, "Showers", "Showers ending near midnight then cloudy. Low 8.", 60, 36),
                    ForecastPeriod("Tomorrow", 16, true, "Partly cloudy", "A mix of sun and cloud. High 16.", 20, 2),
                    ForecastPeriod("Tomorrow night", 7, false, "Partly cloudy", "Partly cloudy. Low 7.", 10, 32),
                    ForecastPeriod("Monday", 19, true, "Sunny", "Sunny. High 19.", 0, 0),
                    ForecastPeriod("Monday night", 9, false, "Clear", "Clear. Low 9.", 0, 30),
                    ForecastPeriod("Tuesday", 17, true, "Mainly cloudy", "Mainly cloudy with 30 percent chance of showers. High 17.", 30, 3),
                    ForecastPeriod("Tuesday night", 10, false, "Periods of rain", "Periods of rain beginning overnight. Low 10.", 70, 12),
                    ForecastPeriod("Wednesday", 14, true, "Showers", "Showers. Amount 10 mm. High 14.", 70, 6),
                    ForecastPeriod("Wednesday night", 6, false, "Clearing", "Clearing late in the evening. Low 6.", 20, 35),
                    ForecastPeriod("Thursday", 18, true, "Mainly sunny", "Mainly sunny. High 18.", 10, 1),
                    ForecastPeriod("Thursday night", 8, false, "Clear", "Clear. Low 8.", 0, 30),
                    ForecastPeriod("Friday", 20, true, "Sunny", "Sunny. High 20.", 0, 0),
                    ForecastPeriod("Friday night", 10, false, "A few clouds", "A few clouds. Low 10.", 10, 31),
                ),
                hourlyForecasts = listOf(
                    HourlyForecast(now.plus(1, ChronoUnit.HOURS), 12, "Rain", 80, 12, 22, "E"),
                    HourlyForecast(now.plus(2, ChronoUnit.HOURS), 12, "Rain", 80, 12, 20, "E"),
                    HourlyForecast(now.plus(3, ChronoUnit.HOURS), 11, "Showers", 60, 6, 18, "NE"),
                    HourlyForecast(now.plus(4, ChronoUnit.HOURS), 10, "Showers", 60, 36, 15, "NE"),
                    HourlyForecast(now.plus(5, ChronoUnit.HOURS), 9, "Cloudy", 30, 10, 12, "N"),
                    HourlyForecast(now.plus(6, ChronoUnit.HOURS), 8, "Mainly cloudy", 20, 33, 10, "N"),
                ),
                sunTimes = SunTimes(now.minus(5, ChronoUnit.HOURS), now.plus(5, ChronoUnit.HOURS)),
                fetchedAt = now,
            )
            WeatherScenarioPreset.SNOWSTORM -> CityWeatherReport(
                city = city,
                current = CurrentConditions(
                    temperatureC = -14.0,
                    feelsLikeC = -24.0,
                    conditionText = "Snow",
                    iconCode = 17,
                    humidityPercent = 90,
                    windKmh = 35,
                    windGustKmh = 55,
                    windDirection = "NW",
                    pressureKpa = 99.4,
                    pressureTendency = "falling",
                    visibilityKm = 1.2,
                    observedAt = now,
                ),
                dailyForecasts = listOf(
                    ForecastPeriod("Today", -12, true, "Heavy snow", "Snow heavy at times. Amount 20 cm. Wind northwest 35 km/h gusting to 55. High minus 12. Wind chill near minus 24.", 100, 18),
                    ForecastPeriod("Tonight", -21, false, "Blowing snow", "Periods of snow and blowing snow ending before morning. Amount 5 cm. Low minus 21.", 90, 40),
                    ForecastPeriod("Tomorrow", -15, true, "Flurries", "Cloudy with 40 percent chance of flurries. Wind northwest 20 km/h. High minus 15.", 40, 8),
                    ForecastPeriod("Tomorrow night", -22, false, "Cloudy periods", "Cloudy periods. Low minus 22.", 20, 32),
                    ForecastPeriod("Monday", -9, true, "Mainly sunny", "Mainly sunny. High minus 9.", 10, 1),
                    ForecastPeriod("Monday night", -17, false, "Clear", "Clear. Low minus 17.", 0, 30),
                    ForecastPeriod("Tuesday", -6, true, "Partly cloudy", "A mix of sun and cloud. High minus 6.", 20, 2),
                    ForecastPeriod("Tuesday night", -13, false, "Light snow", "Periods of light snow beginning after midnight. Low minus 13.", 60, 16),
                    ForecastPeriod("Wednesday", -4, true, "Snow", "Periods of snow. Amount 5 to 10 cm. High minus 4.", 70, 17),
                    ForecastPeriod("Wednesday night", -11, false, "Flurries", "Cloudy with 40 percent chance of flurries. Low minus 11.", 40, 38),
                    ForecastPeriod("Thursday", -7, true, "Clearing", "Clearing in the morning. High minus 7.", 10, 5),
                    ForecastPeriod("Thursday night", -16, false, "Clear", "Clear. Low minus 16.", 0, 30),
                    ForecastPeriod("Friday", -3, true, "Sunny", "Sunny. High minus 3.", 0, 0),
                    ForecastPeriod("Friday night", -12, false, "A few clouds", "A few clouds. Low minus 12.", 10, 31),
                ),
                hourlyForecasts = listOf(
                    HourlyForecast(now.plus(1, ChronoUnit.HOURS), -14, "Heavy snow", 100, 18, 35, "NW"),
                    HourlyForecast(now.plus(2, ChronoUnit.HOURS), -15, "Heavy snow", 90, 18, 32, "NW"),
                    HourlyForecast(now.plus(3, ChronoUnit.HOURS), -16, "Snow", 90, 17, 30, "NW"),
                    HourlyForecast(now.plus(4, ChronoUnit.HOURS), -18, "Blowing snow", 80, 40, 28, "NW"),
                    HourlyForecast(now.plus(5, ChronoUnit.HOURS), -19, "Flurries", 60, 38, 22, "NW"),
                    HourlyForecast(now.plus(6, ChronoUnit.HOURS), -20, "Cloudy", 30, 10, 18, "W"),
                ),
                alerts = listOf(
                    WeatherAlert(
                        type = "warning",
                        priority = "urgent",
                        headline = "Winter Storm Warning in effect",
                        description = "Heavy snow and blowing snow reducing visibility to near zero.",
                        issuedAt = now,
                    )
                ),
                sunTimes = SunTimes(now.minus(4, ChronoUnit.HOURS), now.plus(4, ChronoUnit.HOURS)),
                fetchedAt = now,
            )
            WeatherScenarioPreset.THUNDERSTORM_HAIL -> CityWeatherReport(
                city = city,
                current = CurrentConditions(
                    temperatureC = 28.0,
                    feelsLikeC = 35.0,
                    conditionText = "Thunderstorm with hail",
                    iconCode = 46,
                    humidityPercent = 78,
                    windKmh = 45,
                    windGustKmh = 75,
                    windDirection = "W",
                    pressureKpa = 99.8,
                    pressureTendency = "falling",
                    visibilityKm = 4.0,
                    observedAt = now,
                ),
                dailyForecasts = listOf(
                    ForecastPeriod("Today", 29, true, "Thunderstorm with hail", "Severe thunderstorms with hail. High 29. Humidex 36.", 90, 46),
                    ForecastPeriod("Tonight", 17, false, "Clearing", "Clearing near midnight. Low 17.", 30, 35),
                    ForecastPeriod("Tomorrow", 25, true, "Mainly sunny", "Mainly sunny. High 25.", 10, 1),
                    ForecastPeriod("Tomorrow night", 15, false, "Clear", "Clear. Low 15.", 0, 30),
                    ForecastPeriod("Monday", 27, true, "Sunny", "Sunny. High 27.", 0, 0),
                    ForecastPeriod("Monday night", 16, false, "A few clouds", "A few clouds. Low 16.", 10, 31),
                    ForecastPeriod("Tuesday", 26, true, "Chance of thunderstorms", "A mix of sun and cloud with 40 percent chance of late afternoon thunderstorms. High 26.", 40, 9),
                    ForecastPeriod("Tuesday night", 15, false, "Showers", "Showers ending overnight. Low 15.", 40, 36),
                    ForecastPeriod("Wednesday", 23, true, "Partly cloudy", "A mix of sun and cloud. High 23.", 20, 2),
                    ForecastPeriod("Wednesday night", 13, false, "Clear", "Clear. Low 13.", 0, 30),
                    ForecastPeriod("Thursday", 24, true, "Sunny", "Sunny. High 24.", 0, 0),
                    ForecastPeriod("Thursday night", 14, false, "Clear", "Clear. Low 14.", 0, 30),
                    ForecastPeriod("Friday", 25, true, "Mainly sunny", "Mainly sunny. High 25.", 10, 1),
                    ForecastPeriod("Friday night", 15, false, "Partly cloudy", "Partly cloudy. Low 15.", 10, 32),
                ),
                hourlyForecasts = listOf(
                    HourlyForecast(now.plus(1, ChronoUnit.HOURS), 28, "Thunderstorm", 90, 46, 45, "W"),
                    HourlyForecast(now.plus(2, ChronoUnit.HOURS), 25, "Heavy rain", 80, 13, 35, "W"),
                    HourlyForecast(now.plus(3, ChronoUnit.HOURS), 22, "Showers", 60, 6, 25, "NW"),
                    HourlyForecast(now.plus(4, ChronoUnit.HOURS), 20, "Cloudy", 30, 10, 18, "NW"),
                ),
                alerts = listOf(
                    WeatherAlert(
                        type = "warning",
                        priority = "urgent",
                        headline = "Severe Thunderstorm Warning in effect",
                        description = "Strong wind gusts and nickel-sized hail possible.",
                        issuedAt = now,
                    )
                ),
                sunTimes = SunTimes(now.minus(7, ChronoUnit.HOURS), now.plus(7, ChronoUnit.HOURS)),
                fetchedAt = now,
            )
            WeatherScenarioPreset.CLEAR_NIGHT -> CityWeatherReport(
                city = city,
                current = CurrentConditions(
                    temperatureC = -3.0,
                    feelsLikeC = -7.0,
                    conditionText = "Clear",
                    iconCode = 30,
                    humidityPercent = 65,
                    windKmh = 9,
                    windDirection = "N",
                    pressureKpa = 102.4,
                    pressureTendency = "rising",
                    visibilityKm = 24.0,
                    observedAt = now,
                ),
                dailyForecasts = listOf(
                    ForecastPeriod("Tonight", -6, false, "Clear", "Clear. Wind north 10 km/h. Low minus 6.", 0, 30),
                    ForecastPeriod("Tomorrow", 4, true, "Sunny", "Sunny. High 4.", 0, 0),
                    ForecastPeriod("Tomorrow night", -5, false, "Clear", "Clear. Low minus 5.", 0, 30),
                    ForecastPeriod("Monday", 6, true, "Mainly sunny", "Mainly sunny. High 6.", 10, 1),
                    ForecastPeriod("Monday night", -2, false, "Partly cloudy", "Partly cloudy. Low minus 2.", 10, 32),
                    ForecastPeriod("Tuesday", 5, true, "Chance of showers", "Cloudy with 40 percent chance of showers. High 5.", 40, 6),
                    ForecastPeriod("Tuesday night", -3, false, "Chance of flurries", "Cloudy with 30 percent chance of flurries. Low minus 3.", 30, 38),
                    ForecastPeriod("Wednesday", 3, true, "Partly cloudy", "A mix of sun and cloud. High 3.", 20, 2),
                    ForecastPeriod("Wednesday night", -6, false, "Clear", "Clear. Low minus 6.", 0, 30),
                    ForecastPeriod("Thursday", 5, true, "Sunny", "Sunny. High 5.", 0, 0),
                    ForecastPeriod("Thursday night", -4, false, "A few clouds", "A few clouds. Low minus 4.", 10, 31),
                    ForecastPeriod("Friday", 7, true, "Mainly sunny", "Mainly sunny. High 7.", 10, 1),
                    ForecastPeriod("Friday night", -1, false, "Partly cloudy", "Partly cloudy. Low minus 1.", 10, 32),
                ),
                hourlyForecasts = listOf(
                    HourlyForecast(now.plus(1, ChronoUnit.HOURS), -4, "Clear", 0, 30, 9, "N"),
                    HourlyForecast(now.plus(2, ChronoUnit.HOURS), -5, "Clear", 0, 30, 8, "N"),
                    HourlyForecast(now.plus(3, ChronoUnit.HOURS), -5, "Clear", 0, 30, 7, "NW"),
                    HourlyForecast(now.plus(4, ChronoUnit.HOURS), -6, "A few clouds", 0, 31, 6, "NW"),
                ),
                sunTimes = SunTimes(now.plus(7, ChronoUnit.HOURS), now.minus(4, ChronoUnit.HOURS)),
                fetchedAt = now,
            )
            WeatherScenarioPreset.OFFLINE_ERROR -> buildReportForPreset(city, WeatherScenarioPreset.SUNNY, now)
                .copy(fromCache = true)
        }

        fun defaultReports(): Map<String, CityWeatherReport> = mapOf(
            OTTAWA.siteId to buildReportForPreset(OTTAWA, WeatherScenarioPreset.SUNNY),
            CALGARY.siteId to buildReportForPreset(CALGARY, WeatherScenarioPreset.CLEAR_NIGHT),
            EDMONTON.siteId to buildReportForPreset(EDMONTON, WeatherScenarioPreset.SNOWSTORM),
            VANCOUVER.siteId to buildReportForPreset(VANCOUVER, WeatherScenarioPreset.RAIN),
        )
    }

    override val isFake: Boolean = true

    private var simulatedError: String? = null
    private val _reports = MutableStateFlow(defaultReports())
    override val reports: StateFlow<Map<String, CityWeatherReport>> = _reports.asStateFlow()

    private val _lastSyncError = MutableStateFlow<String?>(null)
    override val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

    private val _lastCacheHit = MutableStateFlow(false)
    override val lastCacheHit: StateFlow<Boolean> = _lastCacheHit.asStateFlow()

    fun applyPreset(siteId: String, preset: WeatherScenarioPreset) {
        val city = SAMPLE_CITIES.firstOrNull { it.siteId == siteId }
            ?: _reports.value[siteId]?.city
            ?: WeatherCity(siteId, siteId.uppercase())
        if (preset == WeatherScenarioPreset.OFFLINE_ERROR) {
            simulatedError = "Simulated network timeout contacting api.weather.gc.ca"
            _lastSyncError.value = simulatedError
            _lastCacheHit.value = true
            _reports.value = _reports.value + (siteId to buildReportForPreset(city, preset))
        } else {
            simulatedError = null
            _lastSyncError.value = null
            _lastCacheHit.value = false
            _reports.value = _reports.value + (siteId to buildReportForPreset(city, preset))
        }
        logger.d(TAG, "Applied preset $preset to $siteId")
    }

    fun updateReport(siteId: String, transform: (CityWeatherReport) -> CityWeatherReport) {
        val current = _reports.value[siteId]
            ?: buildReportForPreset(
                SAMPLE_CITIES.firstOrNull { it.siteId == siteId } ?: WeatherCity(siteId, siteId.uppercase()),
                WeatherScenarioPreset.SUNNY,
            )
        _reports.value = _reports.value + (siteId to transform(current))
    }

    fun setSimulatedError(error: String?) {
        simulatedError = error
        _lastSyncError.value = error
    }

    fun reset() {
        simulatedError = null
        _lastSyncError.value = null
        _lastCacheHit.value = false
        _reports.value = defaultReports()
    }

    override suspend fun refreshCity(siteId: String, forceNetwork: Boolean): Result<CityWeatherReport> {
        simulatedError?.let { msg ->
            _lastSyncError.value = msg
            return Result.failure(IllegalStateException(msg))
        }
        val report = _reports.value[siteId] ?: buildReportForPreset(
            DIRECTORY_CITIES.firstOrNull { it.siteId == siteId } ?: WeatherCity(siteId, siteId.uppercase()),
            WeatherScenarioPreset.SUNNY,
        )
        _reports.value = _reports.value + (siteId to report)
        return Result.success(report)
    }

    override suspend fun refreshAll(siteIds: List<String>, forceNetwork: Boolean): Result<Unit> {
        simulatedError?.let { msg ->
            _lastSyncError.value = msg
            return Result.failure(IllegalStateException(msg))
        }
        return Result.success(Unit)
    }

    override suspend fun allCities(): Result<List<WeatherCity>> = Result.success(DIRECTORY_CITIES)

    override suspend fun searchCities(query: String): Result<List<WeatherCity>> {
        val q = query.trim().lowercase()
        val matches = if (q.isEmpty()) DIRECTORY_CITIES else DIRECTORY_CITIES.filter {
            it.name.lowercase().contains(q) || it.siteId.lowercase().contains(q)
        }
        return Result.success(matches)
    }

    override suspend fun findNearestCity(lat: Double, lon: Double): Result<WeatherCity?> =
        Result.success(EnvCanadaGeoJsonParser.findNearest(DIRECTORY_CITIES, lat, lon))

    override fun clearCache() {
        _lastCacheHit.value = false
        _lastSyncError.value = null
    }
}
