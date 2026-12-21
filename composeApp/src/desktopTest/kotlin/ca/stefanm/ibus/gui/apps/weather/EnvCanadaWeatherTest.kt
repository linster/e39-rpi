package ca.stefanm.ibus.gui.apps.weather

import ca.stefanm.ibus.gui.apps.weather.impl.api.EnvCanadaApiClient
import ca.stefanm.ibus.gui.apps.weather.impl.api.EnvCanadaGeoJsonParser
import ca.stefanm.ibus.gui.apps.weather.impl.icons.EnvCanadaIconMapper
import ca.stefanm.ibus.gui.apps.weather.impl.icons.WeatherIcon
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherTemperatureUnit
import ca.stefanm.ibus.gui.apps.weather.impl.repo.EnvironmentCanadaWeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.FakeWeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherScenarioPreset
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherCardFormatting
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.time.Instant

class EnvCanadaWeatherTest {

    private fun loadOttawaFixture(): String {
        val stream = javaClass.classLoader.getResourceAsStream("weather/ec-on-118-sample.json")
            ?: error("Missing test fixture weather/ec-on-118-sample.json")
        return stream.bufferedReader().use { it.readText() }
    }

    @Test
    fun parsesRealEnvironmentCanadaOttawaGeoJson() {
        val json = loadOttawaFixture()
        val fetchedAt = Instant.parse("2026-12-10T20:20:00Z")
        val report = EnvCanadaGeoJsonParser.parseCityReport(json, lang = "en", fetchedAt = fetchedAt)

        assertNotNull(report)
        report!!
        assertEquals("on-118", report.city.siteId)
        assertEquals("Ottawa", report.city.name)
        assertEquals("ON", report.city.province)
        assertEquals(45.4, report.city.lat!!, 0.01)
        assertEquals(-75.69, report.city.lon!!, 0.01)
        assertFalse(report.fromCache)
        assertEquals(fetchedAt, report.fetchedAt)

        val current = report.current
        assertNotNull(current)
        current!!
        assertEquals(3.6, current.temperatureC!!, 0.01)
        assertEquals(-0.5, current.dewpointC!!, 0.01)
        assertEquals("Mostly Cloudy", current.conditionText)
        assertEquals(3, current.iconCode)
        assertEquals(75, current.humidityPercent)
        assertEquals(12, current.windKmh)
        assertEquals("ENE", current.windDirection)
        assertEquals(100.9, current.pressureKpa!!, 0.01)
        assertEquals("falling", current.pressureTendency)
        assertEquals("Ottawa Macdonald-Cartier Int'l Airport", current.stationName)
        assertEquals(Instant.parse("2026-12-10T20:00:00Z"), current.observedAt)

        assertTrue(report.dailyForecasts.size >= 10)
        val tonight = report.dailyForecasts[0]
        assertEquals("Tonight", tonight.name)
        assertEquals(-3, tonight.temperatureC)
        assertFalse(tonight.isHigh)
        assertEquals(33, tonight.iconCode)
        assertEquals("Mainly cloudy", tonight.summary)

        val friday = report.dailyForecasts[1]
        assertEquals("Friday", friday.name)
        assertEquals(3, friday.temperatureC)
        assertTrue(friday.isHigh)
        assertEquals(15, friday.iconCode)
        assertEquals(30, friday.precipProbabilityPercent)

        assertTrue(report.hourlyForecasts.isNotEmpty())
        val firstHour = report.hourlyForecasts[0]
        assertEquals(Instant.parse("2026-12-10T21:00:00Z"), firstHour.time)
        assertEquals(4, firstHour.temperatureC)
        assertEquals(31, firstHour.iconCode)
        assertEquals(10, firstHour.precipProbabilityPercent)
        assertEquals(5, firstHour.windKmh)
        assertEquals("VR", firstHour.windDirection)

        assertNotNull(report.sunTimes)
        assertEquals(Instant.parse("2026-12-10T12:31:00Z"), report.sunTimes!!.sunrise)
        assertEquals(Instant.parse("2026-12-10T21:20:00Z"), report.sunTimes!!.sunset)

        // Full 7-day pairing on real Environment Canada Ottawa GeoJSON
        val sevenDayEn = WeatherCardFormatting.extractDailyForecastDays(report, maxDays = 7)
        assertEquals(7, sevenDayEn.size)
        assertEquals(
            listOf("Tonight", "Friday", "Saturday", "Sunday", "Monday", "Tuesday", "Wednesday"),
            sevenDayEn.map { it.dayLabel },
        )
        assertEquals(3, sevenDayEn[1].highC)
        assertEquals(-4, sevenDayEn[1].lowC)
        assertEquals(30, sevenDayEn[1].maxPopPercent)

        // Bilingual French support
        val frReport = EnvCanadaGeoJsonParser.parseCityReport(json, lang = "fr")!!
        assertEquals("Généralement nuageux", frReport.current?.conditionText)
        assertEquals("Ce soir et cette nuit", frReport.dailyForecasts.first().name)
        val sevenDayFr = WeatherCardFormatting.extractDailyForecastDays(frReport, maxDays = 7)
        assertEquals(7, sevenDayFr.size)
        assertEquals("Vendredi", sevenDayFr[1].dayLabel)
        assertEquals(3, sevenDayFr[1].highC)
        assertEquals(-4, sevenDayFr[1].lowC)
    }

    @Test
    fun parsesAlertsAndHandlesMissingOptionalFieldsGracefully() {
        val minimalWithAlert = """
            {
              "type": "Feature",
              "id": "ab-50",
              "geometry": { "type": "Point", "coordinates": [-113.49, 53.54] },
              "properties": {
                "identifier": "ab-50",
                "name": { "en": "Edmonton" },
                "warnings": [
                  {
                    "type": { "en": "warning" },
                    "priority": { "en": "urgent" },
                    "description": { "en": "Extreme Cold Warning in effect" },
                    "eventIssueTime": "2026-12-10T12:00:00Z"
                  }
                ]
              }
            }
        """.trimIndent()

        val report = EnvCanadaGeoJsonParser.parseCityReport(minimalWithAlert)
        assertNotNull(report)
        report!!
        assertEquals("ab-50", report.city.siteId)
        assertEquals("Edmonton", report.city.name)
        assertEquals("AB", report.city.province)
        assertNull(report.current)
        assertTrue(report.dailyForecasts.isEmpty())
        assertTrue(report.hourlyForecasts.isEmpty())
        assertEquals(1, report.alerts.size)
        assertEquals("warning", report.alerts[0].type)
        assertEquals("urgent", report.alerts[0].priority)
        assertEquals("Extreme Cold Warning in effect", report.alerts[0].headline)
        assertEquals(Instant.parse("2026-12-10T12:00:00Z"), report.alerts[0].issuedAt)

        assertNull(EnvCanadaGeoJsonParser.parseCityReport("{not valid json"))
    }

    @Test
    fun parsesCityDirectoryAndFindsNearestCity() {
        val directoryJson = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "type": "Feature",
                  "id": "on-118",
                  "geometry": { "type": "Point", "coordinates": [-75.69, 45.40] },
                  "properties": { "identifier": "on-118", "name": { "en": "Ottawa" }, "region": { "en": "Ottawa" } }
                },
                {
                  "type": "Feature",
                  "id": "bc-74",
                  "geometry": { "type": "Point", "coordinates": [-123.12, 49.28] },
                  "properties": { "identifier": "bc-74", "name": { "en": "Vancouver" }, "region": { "en": "Metro Vancouver" } }
                },
                {
                  "type": "Feature",
                  "id": "ab-52",
                  "geometry": { "type": "Point", "coordinates": [-114.07, 51.05] },
                  "properties": { "identifier": "ab-52", "name": { "en": "Calgary" }, "region": { "en": "City of Calgary" } }
                }
              ]
            }
        """.trimIndent()

        val cities = EnvCanadaGeoJsonParser.parseCityDirectory(directoryJson)
        assertEquals(listOf("Calgary", "Ottawa", "Vancouver"), cities.map { it.name })

        // Point near Kanata / Ottawa
        val nearest = EnvCanadaGeoJsonParser.findNearest(cities, 45.30, -75.90)
        assertEquals("on-118", nearest?.siteId)
    }

    @Test
    fun iconMapperCoversAllEnvironmentCanadaCodes00Through48() {
        assertEquals(49, EnvCanadaIconMapper.ALL_CODES.size)
        assertEquals((0..48).toList(), EnvCanadaIconMapper.ALL_CODES.map { it.code })

        for (code in 0..48) {
            val desc = EnvCanadaIconMapper.descriptor(code)
            assertNotNull("Missing descriptor for code $code", desc)
            assertEquals("%02d".format(code), desc!!.formattedCode)
            assertTrue("Empty description for code $code", desc.description.isNotBlank())
            if (code == 29) {
                assertEquals(WeatherIcon.UNKNOWN, EnvCanadaIconMapper.fromCode(code))
            } else {
                assertNotEquals("Code $code should map to a concrete WeatherIcon", WeatherIcon.UNKNOWN, EnvCanadaIconMapper.fromCode(code))
            }
        }

        assertEquals(WeatherIcon.UNKNOWN, EnvCanadaIconMapper.fromCode(null))
        assertEquals(WeatherIcon.UNKNOWN, EnvCanadaIconMapper.fromCode(-1))
        assertEquals(WeatherIcon.UNKNOWN, EnvCanadaIconMapper.fromCode(99))
        assertEquals("Unknown", EnvCanadaIconMapper.describe(99))

        assertEquals("0°C", WeatherTemperatureUnit.CELSIUS.format(0.0))
        assertEquals("32°F", WeatherTemperatureUnit.FAHRENHEIT.format(0.0))
    }

    @Test
    fun environmentCanadaRepositoryCachesAndFallsBackOffline() = runTest {
        val dir = Files.createTempDirectory("e39rpi-weather-cache-test").toFile()
        val ottawaJson = loadOttawaFixture()
        var failNetwork = false
        var fetchCount = 0

        val stubApi = object : EnvCanadaApiClient {
            override suspend fun fetchCityJson(siteId: String, lang: String): Result<String> {
                fetchCount++
                return if (failNetwork) {
                    Result.failure(IOException("offline"))
                } else {
                    Result.success(ottawaJson)
                }
            }

            override suspend fun fetchCityDirectoryJson(lang: String, bbox: String?): Result<String> =
                Result.success("""{"type":"FeatureCollection","features":[]}""")
        }

        try {
            val repo = EnvironmentCanadaWeatherRepository(
                apiClient = stubApi,
                logger = StdOutLogger(),
                cacheDir = dir,
                minRefreshAgeMs = 60_000L,
            )

            // 1. Live fetch populates memory + disk cache
            val first = repo.refreshCity("on-118")
            assertTrue(first.isSuccess)
            assertEquals(1, fetchCount)
            assertFalse(first.getOrThrow().fromCache)
            assertFalse(repo.lastCacheHit.value)
            assertNull(repo.lastSyncError.value)

            // 2. Second fetch within throttle window hits memory cache without network call
            val throttled = repo.refreshCity("on-118", forceNetwork = false)
            assertTrue(throttled.isSuccess)
            assertEquals(1, fetchCount)
            assertTrue(repo.lastCacheHit.value)

            // 3. New repository instance (cold start) offline falls back to on-disk GeoJSON cache
            failNetwork = true
            val offlineRepo = EnvironmentCanadaWeatherRepository(
                apiClient = stubApi,
                logger = StdOutLogger(),
                cacheDir = dir,
                minRefreshAgeMs = 60_000L,
            )
            val cached = offlineRepo.refreshCity("on-118", forceNetwork = true)
            assertTrue(cached.isSuccess)
            assertTrue(cached.getOrThrow().fromCache)
            assertEquals("Ottawa", cached.getOrThrow().city.name)
            assertTrue(offlineRepo.lastCacheHit.value)
            assertEquals("offline", offlineRepo.lastSyncError.value)

            // 4. Clearing cache removes on-disk files so subsequent offline fetch fails cleanly
            offlineRepo.clearCache()
            assertTrue(offlineRepo.reports.value.isEmpty())
            val failed = offlineRepo.refreshCity("on-118", forceNetwork = true)
            assertTrue(failed.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fakeWeatherRepositorySupportsPresetsEditsAndErrors() = runTest {
        val fake = FakeWeatherRepository(StdOutLogger())
        assertTrue(fake.isFake)
        assertEquals(4, fake.reports.value.size)
        assertEquals(24.0, fake.reports.value["on-118"]?.current?.temperatureC!!, 0.01)

        fake.applyPreset("on-118", WeatherScenarioPreset.SNOWSTORM)
        val snow = fake.reports.value["on-118"]!!
        assertEquals(-14.0, snow.current?.temperatureC!!, 0.01)
        assertEquals(17, snow.current?.iconCode)
        assertEquals(1, snow.alerts.size)

        fake.applyPreset("on-118", WeatherScenarioPreset.OFFLINE_ERROR)
        assertNotNull(fake.lastSyncError.value)
        assertTrue(fake.lastCacheHit.value)
        assertTrue(fake.refreshCity("on-118").isFailure)

        val matches = fake.searchCities("calg").getOrThrow()
        assertEquals(listOf("ab-52"), matches.map { it.siteId })

        val nearest = fake.findNearestCity(49.28, -123.12).getOrThrow()
        assertEquals("bc-74", nearest?.siteId)

        fake.reset()
        assertNull(fake.lastSyncError.value)
        assertEquals(24.0, fake.reports.value["on-118"]?.current?.temperatureC!!, 0.01)
    }
}
