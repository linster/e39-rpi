package ca.stefanm.ibus.gui.apps.weather

import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.FakeWeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.SavedWeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherMapPickAction
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherMapPickerHelper
import ca.stefanm.ibus.gui.map.Extents
import ca.stefanm.ibus.gui.map.places.MapPoiLabels
import ca.stefanm.ibus.gui.map.widget.MapScale
import ca.stefanm.ibus.gui.map.widget.ZoomCalculator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.StdOutLogger
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherMapPickerTest {

    @Test
    fun `toMapPoi and toFoundMapPois map Environment Canada stations and sort nearest first`() {
        val ottawa = FakeWeatherRepository.OTTAWA
        val kingston = FakeWeatherRepository.KINGSTON
        val noCoords = WeatherCity("xx-0", "NoCoords", "ON", lat = null, lon = null)

        assertNull(WeatherMapPickerHelper.toMapPoi(noCoords, 1L))

        val poi = WeatherMapPickerHelper.toMapPoi(kingston, 7L)!!
        assertEquals(7L, poi.id)
        assertEquals("Kingston, ON", poi.name)
        assertEquals(44.23, poi.location.latitude, 0.001)
        assertEquals(-76.48, poi.location.longitude, 0.001)

        val detailLines = MapPoiLabels.detailLines(poi)
        assertTrue(detailLines.any { it.contains("Environment Canada") })
        assertTrue(detailLines.any { it.contains("ON-69") })
        assertTrue(detailLines.any { it.contains("Kingston - Odessa") })

        val pois = WeatherMapPickerHelper.toFoundMapPois(
            cities = listOf(FakeWeatherRepository.VANCOUVER, kingston, ottawa, noCoords),
            center = LatLng(45.40, -75.69),
        )
        assertEquals(3, pois.size)
        assertEquals("Ottawa, ON", pois[0].poi.name)
        assertEquals("Kingston, ON", pois[1].poi.name)
        assertEquals("Vancouver, BC", pois[2].poi.name)
    }

    @Test
    fun `resolveInitialCenter prefers GPS then favourite city then first saved then Ottawa default`() {
        val gps = LatLng(49.28, -123.12)
        val fav = SavedWeatherCity("ab-52", "Calgary", "AB", 51.05, -114.07)
        val saved = listOf(SavedWeatherCity("ab-50", "Edmonton", "AB", 53.54, -113.49))

        assertEquals(gps, WeatherMapPickerHelper.resolveInitialCenter(gps, fav, saved))
        assertEquals(LatLng(51.05, -114.07), WeatherMapPickerHelper.resolveInitialCenter(null, fav, saved))
        assertEquals(LatLng(53.54, -113.49), WeatherMapPickerHelper.resolveInitialCenter(null, null, saved))
        assertEquals(WeatherMapPickerHelper.DEFAULT_MAP_CENTER, WeatherMapPickerHelper.resolveInitialCenter(null, null, emptyList()))
    }

    @Test
    fun `resolveSelectedCity matches exact station coordinates and falls back to nearest within range`() {
        val cities = FakeWeatherRepository.DIRECTORY_CITIES

        // Exact match
        val exact = WeatherMapPickerHelper.resolveSelectedCity(LatLng(44.23, -76.48), cities)
        assertEquals("on-69", exact?.siteId)

        // Nearby point (~10 km from Ottawa) resolves to Ottawa
        val nearOttawa = WeatherMapPickerHelper.resolveSelectedCity(LatLng(45.45, -75.75), cities, maxDistanceKm = 50.0)
        assertEquals("on-118", nearOttawa?.siteId)

        // Distant point in middle of ocean returns null
        assertNull(WeatherMapPickerHelper.resolveSelectedCity(LatLng(0.0, 0.0), cities, maxDistanceKm = 50.0))
        assertNull(WeatherMapPickerHelper.resolveSelectedCity(LatLng(45.40, -75.69), emptyList()))
    }

    @Test
    fun `allCities and applyMapPickedLocation add deduplicated cities and update default forecast`() = runTest {
        val logger = StdOutLogger()
        val fakeWeather = FakeWeatherRepository(logger)
        val all = fakeWeather.allCities().getOrThrow()
        assertTrue("Expected directory to include >= 8 cities", all.size >= 8)

        val multiCity = MultiCityListRepo(
            initialCitiesJson = "",
            initialDefaultSiteId = "on-118",
            initialFollowGps = false,
            persistCitiesJson = {},
            persistDefaultSiteId = {},
            persistFollowGps = {},
        )
        val hub = NotificationHub()

        // Add Kingston via map pick
        val added = WeatherMapPickerHelper.applyMapPickedLocation(
            location = LatLng(44.23, -76.48),
            action = WeatherMapPickAction.ADD_CITY,
            weatherRepository = fakeWeather,
            multiCityListRepo = multiCity,
            notificationHub = hub,
        )
        assertNotNull(added)
        assertEquals("on-69", added?.normalizedSiteId)
        assertTrue(multiCity.cities.value.any { it.normalizedSiteId == "on-69" })
        assertEquals("on-118", multiCity.defaultCitySiteId.value)
        assertTrue(fakeWeather.reports.value.containsKey("on-69"))

        // Picking Kingston again for SET_DEFAULT does not duplicate it, and promotes it to default
        val countBefore = multiCity.cities.value.size
        val setDefault = WeatherMapPickerHelper.applyMapPickedLocation(
            location = LatLng(44.23, -76.48),
            action = WeatherMapPickAction.SET_DEFAULT,
            weatherRepository = fakeWeather,
            multiCityListRepo = multiCity,
            notificationHub = hub,
        )
        assertEquals("on-69", setDefault?.normalizedSiteId)
        assertEquals(countBefore, multiCity.cities.value.size)
        assertEquals("on-69", multiCity.defaultCitySiteId.value)
    }

    @Test
    fun `ZoomCalculator filterAndThinVisible declutters dense stations at wide zoom and reveals them when zoomed in`() {
        val ottawa = LatLng(45.40, -75.69)
        // Simulate 35 tightly clustered stations around Ottawa/Montréal
        val denseCluster = (0 until 35).map { i ->
            LatLng(45.40 + (i % 7) * 0.03, -75.69 + (i / 7) * 0.03)
        }

        val wideExtents = Extents(center = ottawa, mapScale = MapScale.KILOMETERS_100)
        val wideKept = ZoomCalculator.filterAndThinVisible(
            items = denseCluster,
            locationOf = { it },
            extents = wideExtents,
            viewportWidth = 400.dp,
            viewportHeight = 200.dp,
            minSpacingDp = 22.0,
            denseThreshold = 20,
        )
        assertTrue("Dense cluster at 100km should be thinned (kept=${wideKept.size})", wideKept.size < denseCluster.size)
        assertTrue("At least 1 station should remain visible", wideKept.isNotEmpty())

        // Zooming in to 7km spreads pins out on screen so more local stations become selectable
        val closeExtents = Extents(center = ottawa, mapScale = MapScale.KILOMETERS_7)
        val closeKept = ZoomCalculator.filterAndThinVisible(
            items = denseCluster,
            locationOf = { it },
            extents = closeExtents,
            viewportWidth = 400.dp,
            viewportHeight = 200.dp,
            minSpacingDp = 22.0,
            denseThreshold = 20,
        )
        assertTrue("Zoomed-in local stations should reveal more nearby pins", closeKept.size > wideKept.size)
    }

    @Test
    fun `ZoomCalculator filterAndThinVisible uses exact rectangular bounds including corners and excluding north-south overflow`() {
        val center = LatLng(45.40, -75.69)
        val extents = Extents(center = center, mapScale = MapScale.KILOMETERS_100)
        val viewportW = 400.dp
        val viewportH = 200.dp

        // Candidate grid spanning well beyond all four edges of the 400x200 viewport
        val candidates = (-4..4).flatMap { dLat ->
            (-4..4).map { dLon ->
                LatLng(center.latitude + dLat * 0.45, center.longitude + dLon * 0.70)
            }
        }

        val kept = ZoomCalculator.filterAndThinVisible(
            items = candidates,
            locationOf = { it },
            extents = extents,
            viewportWidth = viewportW,
            viewportHeight = viewportH,
            minSpacingDp = 10.0,
            denseThreshold = 0, // always run thinning path
        )

        // 1. Every returned point MUST satisfy exact rectangular isLatLngInZoom (no north/south leak!)
        kept.forEach { loc ->
            assertTrue(
                "Returned point $loc must be strictly inside rectangular viewport bounds",
                ZoomCalculator.isLatLngInZoom(loc, extents, viewportW, viewportH),
            )
        }

        // 2. Corner points (whose radial distance > halfH = 100 dp) MUST be included!
        val cornerPoints = kept.filter { loc ->
            val (dx, dy) = ZoomCalculator.offsetFromCenterDp(loc, extents)!!
            kotlin.math.hypot(dx, dy) > viewportH.value / 2.0
        }
        assertTrue(
            "Expected rectangular corner points with radial distance > halfH to be kept",
            cornerPoints.isNotEmpty(),
        )
    }
}
