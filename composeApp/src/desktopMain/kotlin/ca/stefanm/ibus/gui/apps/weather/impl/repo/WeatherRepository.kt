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

        val SAMPLE_CITIES = listOf(OTTAWA, CALGARY, EDMONTON, VANCOUVER)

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
                    ForecastPeriod("Today", 25, true, "Sunny", "Sunny. High 25.", 0, 0),
                    ForecastPeriod("Tonight", 14, false, "Clear", "Clear. Low 14.", 0, 30),
                    ForecastPeriod("Tomorrow", 26, true, "Mainly sunny", "Mainly sunny. High 26.", 10, 1),
                    ForecastPeriod("Tomorrow night", 15, false, "Clear", "Clear. Low 15.", 0, 30),
                    ForecastPeriod("Monday", 23, true, "Partly cloudy", "Mix of sun and cloud. High 23.", 20, 2),
                    ForecastPeriod("Monday night", 12, false, "Cloudy periods", "Cloudy periods. Low 12.", 10, 32),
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
                    ForecastPeriod("Today", 13, true, "Rain", "Rain. Amount 15 mm. High 13.", 80, 12),
                    ForecastPeriod("Tonight", 8, false, "Showers", "Showers ending near midnight. Low 8.", 60, 36),
                    ForecastPeriod("Tomorrow", 16, true, "Partly cloudy", "A mix of sun and cloud. High 16.", 20, 2),
                    ForecastPeriod("Tomorrow night", 7, false, "Partly cloudy", "Partly cloudy. Low 7.", 10, 32),
                    ForecastPeriod("Monday", 19, true, "Sunny", "Sunny. High 19.", 0, 0),
                    ForecastPeriod("Monday night", 9, false, "Clear", "Clear. Low 9.", 0, 30),
                ),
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
                    ForecastPeriod("Today", -12, true, "Heavy snow", "Snow heavy at times. Amount 20 cm. High minus 12.", 100, 18),
                    ForecastPeriod("Tonight", -21, false, "Blowing snow", "Periods of snow and blowing snow. Low minus 21.", 90, 40),
                    ForecastPeriod("Tomorrow", -15, true, "Flurries", "Chance of flurries. High minus 15.", 40, 8),
                    ForecastPeriod("Tomorrow night", -22, false, "Cloudy periods", "Cloudy periods. Low minus 22.", 20, 32),
                    ForecastPeriod("Monday", -9, true, "Mainly sunny", "Mainly sunny. High minus 9.", 10, 1),
                    ForecastPeriod("Monday night", -17, false, "Clear", "Clear. Low minus 17.", 0, 30),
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
                    ForecastPeriod("Today", 29, true, "Thunderstorm with hail", "Severe thunderstorms with hail. High 29.", 90, 46),
                    ForecastPeriod("Tonight", 17, false, "Clearing", "Clearing near midnight. Low 17.", 30, 35),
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
                    ForecastPeriod("Tonight", -6, false, "Clear", "Clear. Low minus 6.", 0, 30),
                    ForecastPeriod("Tomorrow", 4, true, "Sunny", "Sunny. High 4.", 0, 0),
                ),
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
            SAMPLE_CITIES.firstOrNull { it.siteId == siteId } ?: WeatherCity(siteId, siteId.uppercase()),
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

    override suspend fun searchCities(query: String): Result<List<WeatherCity>> {
        val q = query.trim().lowercase()
        val matches = if (q.isEmpty()) SAMPLE_CITIES else SAMPLE_CITIES.filter {
            it.name.lowercase().contains(q) || it.siteId.lowercase().contains(q)
        }
        return Result.success(matches)
    }

    override suspend fun findNearestCity(lat: Double, lon: Double): Result<WeatherCity?> =
        Result.success(EnvCanadaGeoJsonParser.findNearest(SAMPLE_CITIES, lat, lon))

    override fun clearCache() {
        _lastCacheHit.value = false
        _lastSyncError.value = null
    }
}
