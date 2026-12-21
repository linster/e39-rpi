package ca.stefanm.ibus.gui.apps.weather

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.weather.impl.models.CityWeatherReport
import ca.stefanm.ibus.gui.apps.weather.impl.models.CurrentConditions
import ca.stefanm.ibus.gui.apps.weather.impl.models.ForecastPeriod
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.FakeWeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.SavedWeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherScenarioPreset
import ca.stefanm.ibus.gui.apps.weather.impl.views.MultiCityListEditorScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.MultiCityWeatherListScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherAppSettingsScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherCardFormatting
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherSevenDayForecastScreen
import ca.stefanm.ibus.gui.apps.weather.impl.models.SunTimes
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

internal class MultiCityListRepoAndFormattingTest {

    private fun makeRepo(
        initialJson: String = "",
        initialDefault: String? = "on-118",
        initialFollowGps: Boolean = false,
        onPersist: (json: String?, def: String?, gps: Boolean?) -> Unit = { _, _, _ -> },
    ): MultiCityListRepo = MultiCityListRepo(
        initialCitiesJson = initialJson,
        initialDefaultSiteId = initialDefault,
        initialFollowGps = initialFollowGps,
        persistCitiesJson = { onPersist(it, null, null) },
        persistDefaultSiteId = { onPersist(null, it, null) },
        persistFollowGps = { onPersist(null, null, it) },
    )

    @Test
    fun `default cities initialize cleanly and persist across restarts`() {
        var persistedJson = ""
        var persistedDefault = "on-118"
        var persistedGps = false

        val repo1 = makeRepo(
            onPersist = { json, def, gps ->
                if (json != null) persistedJson = json
                if (def != null) persistedDefault = def
                if (gps != null) persistedGps = gps
            },
        )
        assertEquals(listOf("on-118", "ab-52", "ab-50"), repo1.cities.value.map { it.normalizedSiteId })
        assertEquals("on-118", repo1.defaultCitySiteId.value)

        // Add Vancouver, reorder to front, set as default.
        val vancouver = SavedWeatherCity("BC-74", "Vancouver", "BC", 49.28, -123.12)
        assertTrue(repo1.addCity(vancouver))
        assertFalse("Duplicate siteId must be rejected", repo1.addCity(vancouver.copy(siteId = "bc-74")))

        val reordered = listOf(vancouver) + repo1.cities.value.filterNot { it.normalizedSiteId == "bc-74" }
        repo1.reorderCities(reordered)
        repo1.setDefaultCity("bc-74")

        // Simulate HMI restart by constructing a new repo from persisted config values.
        val repo2 = makeRepo(
            initialJson = persistedJson,
            initialDefault = persistedDefault,
            initialFollowGps = persistedGps,
        )
        assertEquals(listOf("bc-74", "on-118", "ab-52", "ab-50"), repo2.cities.value.map { it.normalizedSiteId })
        assertEquals("bc-74", repo2.defaultCitySiteId.value)
        assertFalse(repo2.followGpsDefault.value)
    }

    @Test
    fun `deleting the default city falls back cleanly to first remaining city or null`() {
        val repo = makeRepo()
        assertEquals("on-118", repo.defaultCitySiteId.value)

        assertTrue(repo.removeCity("ON-118"))
        assertEquals(listOf("ab-52", "ab-50"), repo.cities.value.map { it.normalizedSiteId })
        assertEquals("ab-52", repo.defaultCitySiteId.value)

        assertFalse(repo.removeCity("nonexistent"))
        assertTrue(repo.removeCity("ab-52"))
        assertEquals("ab-50", repo.defaultCitySiteId.value)

        assertTrue(repo.removeCity("ab-50"))
        assertTrue(repo.cities.value.isEmpty())
        assertNull(repo.defaultCitySiteId.value)

        // Adding a city back automatically restores it as default.
        assertTrue(repo.addCity(SavedWeatherCity("bc-74", "Vancouver", "BC")))
        assertEquals("bc-74", repo.defaultCitySiteId.value)
    }

    @Test
    fun `effectiveFavouriteCity honours followGpsDefault with graceful fallback`() {
        val repo = makeRepo()
        val gpsMatch = WeatherCity("bc-74", "Vancouver", "BC", lat = 49.28, lon = -123.12)

        // Disabled -> uses defaultSiteId
        assertEquals("on-118", repo.effectiveFavouriteCity(gpsMatch)?.normalizedSiteId)

        // Enabled with fix -> uses nearest GPS city
        repo.setFollowGpsDefault(true)
        assertEquals("bc-74", repo.effectiveFavouriteCity(gpsMatch)?.normalizedSiteId)

        // Enabled without fix -> falls back cleanly to saved default
        assertEquals("on-118", repo.effectiveFavouriteCity(null)?.normalizedSiteId)
    }

    @Test
    fun `deserializeCities tolerates corrupt json and falls back to defaults`() {
        assertNull(MultiCityListRepo.deserializeCities("{broken"))
        val repo = makeRepo(initialJson = "{broken")
        assertEquals(MultiCityListRepo.DEFAULT_CITIES, repo.cities.value)
    }

    @Test
    fun `WeatherCardFormatting distinguishes windchill humidex feels-like pop and wind gusts`() {
        val cold = CurrentConditions(temperatureC = -14.0, feelsLikeC = -24.0, windKmh = 35, windGustKmh = 55, windDirection = "NW", humidityPercent = 90)
        assertEquals("WC -24°", WeatherCardFormatting.formatFeelsLikeTag(cold))
        assertEquals("Windchill: -24°C", WeatherCardFormatting.formatFeelsLikeVerbose(cold))
        assertEquals("NW 35g55km/h", WeatherCardFormatting.formatWindCompact(cold))

        val hot = CurrentConditions(temperatureC = 28.0, feelsLikeC = 34.0, windKmh = 12, windDirection = "SW", humidityPercent = 72)
        assertEquals("Hx 34°", WeatherCardFormatting.formatFeelsLikeTag(hot))
        assertEquals("Humidex: 34°C", WeatherCardFormatting.formatFeelsLikeVerbose(hot))

        val mild = CurrentConditions(temperatureC = 12.0, feelsLikeC = 11.0)
        assertEquals("Feels 11°", WeatherCardFormatting.formatFeelsLikeTag(mild))

        val rainReport = FakeWeatherRepository.buildReportForPreset(
            FakeWeatherRepository.OTTAWA,
            WeatherScenarioPreset.RAIN,
        )
        assertEquals("H:13° L:8°", WeatherCardFormatting.formatHiLo(rainReport))
        assertEquals(80, WeatherCardFormatting.extractCurrentPopPercent(rainReport))
        val telemetry = WeatherCardFormatting.formatTelemetryLine(rainReport)
        assertTrue(telemetry.contains("Feels 11°"))
        assertTrue(telemetry.contains("POP 80%"))
        assertTrue(telemetry.contains("E 22g35km/h"))
        assertTrue(telemetry.contains("RH 88%"))
    }

    @Test
    fun `extractThreeDayCells pairs day and night forecasts into compact cells`() {
        val report = CityWeatherReport(
            city = FakeWeatherRepository.OTTAWA,
            dailyForecasts = listOf(
                ForecastPeriod("Today", 24, isHigh = true, precipProbabilityPercent = 20, iconCode = 2),
                ForecastPeriod("Tonight", 13, isHigh = false, precipProbabilityPercent = 40, iconCode = 32),
                ForecastPeriod("Monday", 19, isHigh = true, precipProbabilityPercent = 80, iconCode = 12),
                ForecastPeriod("Monday night", 9, isHigh = false, precipProbabilityPercent = 60, iconCode = 36),
                ForecastPeriod("Tuesday", 22, isHigh = true, precipProbabilityPercent = 0, iconCode = 0),
                ForecastPeriod("Tuesday night", 11, isHigh = false, precipProbabilityPercent = 0, iconCode = 30),
                ForecastPeriod("Wednesday", 25, isHigh = true, precipProbabilityPercent = 10, iconCode = 1),
            ),
        )
        val cells = WeatherCardFormatting.extractThreeDayCells(report)
        assertEquals(3, cells.size)
        assertEquals("Today", cells[0].label)
        assertEquals("24°/13°", cells[0].tempRangeText())
        assertEquals(40, cells[0].precipPercent)

        assertEquals("Mon", cells[1].label)
        assertEquals("19°/9°", cells[1].tempRangeText())
        assertEquals(80, cells[1].precipPercent)

        assertEquals("Tue", cells[2].label)
        assertEquals("22°/11°", cells[2].tempRangeText())
        assertEquals(0, cells[2].precipPercent)
    }

    @Test
    fun `extractDailyForecastDays pairs full 7-day forecasts in morning-first, evening-first, and French sequences`() {
        // Evening-first sequence (like real EC afternoon feed: Tonight + 6 days)
        val eveningPeriods = listOf(
            ForecastPeriod("Tonight", -3, isHigh = false, summary = "Mainly cloudy", iconCode = 33),
            ForecastPeriod("Friday", 3, isHigh = true, summary = "Chance of showers", precipProbabilityPercent = 30, iconCode = 15),
            ForecastPeriod("Friday night", -4, isHigh = false, summary = "Chance of flurries", precipProbabilityPercent = 40, iconCode = 38),
            ForecastPeriod("Saturday", 2, isHigh = true, summary = "Sunny", iconCode = 0),
            ForecastPeriod("Saturday night", -6, isHigh = false, summary = "Clear", iconCode = 30),
            ForecastPeriod("Sunday", 7, isHigh = true, summary = "Showers", precipProbabilityPercent = 30, iconCode = 6),
            ForecastPeriod("Sunday night", 3, isHigh = false, summary = "Rain", precipProbabilityPercent = 60, iconCode = 12),
            ForecastPeriod("Monday", 7, isHigh = true, summary = "Rain", precipProbabilityPercent = 60, iconCode = 12),
            ForecastPeriod("Monday night", 1, isHigh = false, summary = "Rain", precipProbabilityPercent = 50, iconCode = 12),
            ForecastPeriod("Tuesday", 5, isHigh = true, summary = "Showers", precipProbabilityPercent = 40, iconCode = 6),
            ForecastPeriod("Tuesday night", -5, isHigh = false, summary = "Flurries", precipProbabilityPercent = 30, iconCode = 38),
            ForecastPeriod("Wednesday", -3, isHigh = true, summary = "Mix of sun and cloud", iconCode = 2),
        )
        val eveningDays = WeatherCardFormatting.groupDailyForecasts(eveningPeriods, maxDays = 7)
        assertEquals(7, eveningDays.size)
        assertEquals("Tonight", eveningDays[0].dayLabel)
        assertEquals("Tnght", eveningDays[0].shortLabel)
        assertNull(eveningDays[0].dayPeriod)
        assertNotNull(eveningDays[0].nightPeriod)
        assertEquals("L:-3°", eveningDays[0].hiLoCompact())
        assertEquals("Lo -3°", eveningDays[0].hiLoSpaced())

        assertEquals("Friday", eveningDays[1].dayLabel)
        assertEquals("Fri", eveningDays[1].shortLabel)
        assertEquals(3, eveningDays[1].highC)
        assertEquals(-4, eveningDays[1].lowC)
        assertEquals(40, eveningDays[1].maxPopPercent)
        assertEquals("3°/-4°", eveningDays[1].hiLoCompact())
        assertEquals("3° / -4°", eveningDays[1].hiLoSpaced())

        assertEquals("Wednesday", eveningDays[6].dayLabel)
        assertEquals("Wed", eveningDays[6].shortLabel)
        assertNotNull(eveningDays[6].dayPeriod)
        assertNull(eveningDays[6].nightPeriod)
        assertEquals("H:-3°", eveningDays[6].hiLoCompact())
        assertEquals("Hi -3°", eveningDays[6].hiLoSpaced())

        // French day/night pairing
        val frenchPeriods = listOf(
            ForecastPeriod("Ce soir et cette nuit", -3, isHigh = false, summary = "Généralement nuageux", iconCode = 33),
            ForecastPeriod("Vendredi", 3, isHigh = true, summary = "Possibilité d'averses", precipProbabilityPercent = 30, iconCode = 15),
            ForecastPeriod("Vendredi soir et nuit", -4, isHigh = false, summary = "Possibilité de neige", precipProbabilityPercent = 30, iconCode = 15),
        )
        val frenchDays = WeatherCardFormatting.groupDailyForecasts(frenchPeriods, maxDays = 7)
        assertEquals(2, frenchDays.size)
        assertEquals("Tnght", frenchDays[0].shortLabel)
        assertEquals("Vendredi", frenchDays[1].dayLabel)
        assertEquals(3, frenchDays[1].highC)
        assertEquals(-4, frenchDays[1].lowC)

        // All FakeWeatherRepository presets provide a complete 7-day forecast
        WeatherScenarioPreset.entries.forEach { preset ->
            val presetReport = FakeWeatherRepository.buildReportForPreset(FakeWeatherRepository.OTTAWA, preset)
            val days = WeatherCardFormatting.extractDailyForecastDays(presetReport, maxDays = 7)
            assertEquals("Preset $preset should group into 7 days", 7, days.size)
        }
    }

    @Test
    fun `formatFeelsLikePair and formatSunTimesCompact format telemetry cleanly`() {
        val cold = CurrentConditions(temperatureC = -14.0, feelsLikeC = -24.0)
        assertEquals("Windchill" to "-24°C", WeatherCardFormatting.formatFeelsLikePair(cold))

        val hot = CurrentConditions(temperatureC = 28.0, feelsLikeC = 35.0)
        assertEquals("Humidex" to "35°C", WeatherCardFormatting.formatFeelsLikePair(hot))

        val sun = SunTimes(
            sunrise = Instant.parse("2026-12-10T12:31:00Z"),
            sunset = Instant.parse("2026-12-10T21:20:00Z"),
        )
        assertEquals("Sun" to "↑12:31 ↓21:20", WeatherCardFormatting.formatSunTimesCompact(sun, ZoneOffset.UTC))
        assertEquals("Sunrise" to "12:31", WeatherCardFormatting.formatSunTimesCompact(SunTimes(sunrise = sun.sunrise), ZoneOffset.UTC))
        assertEquals("Sunset" to "21:20", WeatherCardFormatting.formatSunTimesCompact(SunTimes(sunset = sun.sunset), ZoneOffset.UTC))
        assertNull(WeatherCardFormatting.formatSunTimesCompact(null, ZoneOffset.UTC))
    }

    @Test
    fun `all weather screens carry ScreenDoc partition and AutoDiscover registration`() {
        val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
        listOf(
            WeatherAppHomeScreen::class.java,
            MultiCityWeatherListScreen::class.java,
            MultiCityListEditorScreen::class.java,
            WeatherAppSettingsScreen::class.java,
            WeatherSevenDayForecastScreen::class.java,
        ).forEach { clazz ->
            assertNotNull("Missing @ScreenDoc on ${clazz.simpleName}", clazz.getAnnotation(ScreenDoc::class.java))
            assertNotNull("Missing @AppsScreenDocPartition on ${clazz.simpleName}", clazz.getAnnotation(AppsScreenDocPartition::class.java))
            assertTrue("${clazz.simpleName} missing from AutoDiscoveredNodesRegistry", clazz in discovered)
        }
    }
}
