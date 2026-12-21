package ca.stefanm.ibus.gui.apps.weather.impl.api

import ca.stefanm.ibus.gui.apps.weather.impl.models.CityWeatherReport
import ca.stefanm.ibus.gui.apps.weather.impl.models.CurrentConditions
import ca.stefanm.ibus.gui.apps.weather.impl.models.ForecastPeriod
import ca.stefanm.ibus.gui.apps.weather.impl.models.HourlyForecast
import ca.stefanm.ibus.gui.apps.weather.impl.models.SunTimes
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherAlert
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherCity
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure GeoJSON parser for Environment and Climate Change Canada's OGC API Features
 * `citypageweather-realtime` endpoints (`https://api.weather.gc.ca/collections/citypageweather-realtime/items/...`) (#171).
 */
object EnvCanadaGeoJsonParser {

    private val POP_REGEX = Regex("""(\d{1,3})\s*(?:percent|pour cent|%)""", RegexOption.IGNORE_CASE)

    /** Parse a single citypage GeoJSON `Feature` into a [CityWeatherReport], or `null` if invalid. */
    fun parseCityReport(
        json: String,
        lang: String = "en",
        fetchedAt: Instant = Instant.now(),
        fromCache: Boolean = false,
    ): CityWeatherReport? {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return null
        return parseCityFeature(root, lang, fetchedAt, fromCache)
    }

    /** Parse a GeoJSON `FeatureCollection` into a list of [WeatherCity] entries. */
    fun parseCityDirectory(json: String, lang: String = "en"): List<WeatherCity> {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return emptyList()
        val features = root.get("features")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return features.mapNotNull { el ->
            val feat = el.asObjOrNull() ?: return@mapNotNull null
            parseCityMetadata(feat, lang)
        }.sortedWith(compareBy<WeatherCity> { it.name.lowercase() }.thenBy { it.siteId })
    }

    /** Find the closest [WeatherCity] to `(lat, lon)` using Haversine great-circle distance. */
    fun findNearest(cities: List<WeatherCity>, lat: Double, lon: Double): WeatherCity? =
        cities
            .filter { it.lat != null && it.lon != null }
            .minByOrNull { c -> haversineKm(lat, lon, c.lat!!, c.lon!!) }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun parseCityFeature(
        feature: JsonObject,
        lang: String,
        fetchedAt: Instant,
        fromCache: Boolean,
    ): CityWeatherReport? {
        val city = parseCityMetadata(feature, lang) ?: return null
        val props = feature.obj("properties") ?: return null

        val current = props.obj("currentConditions")?.let { parseCurrentConditions(it, lang) }
        val daily = props.obj("forecastGroup")
            ?.get("forecasts")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.asObjOrNull()?.let { f -> parseForecastPeriod(f, lang) } }
            .orEmpty()
        val hourly = props.obj("hourlyForecastGroup")
            ?.get("hourlyForecasts")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.asObjOrNull()?.let { h -> parseHourlyForecast(h, lang) } }
            .orEmpty()
        val alerts = props.get("warnings")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.asObjOrNull()?.let { w -> parseAlert(w, lang) } }
            .orEmpty()
        val sunTimes = props.obj("riseSet")?.let { rs ->
            val rise = rs.localizedString("sunrise", lang)?.let(::parseInstant)
            val set = rs.localizedString("sunset", lang)?.let(::parseInstant)
            if (rise != null || set != null) SunTimes(sunrise = rise, sunset = set) else null
        }

        return CityWeatherReport(
            city = city,
            current = current,
            dailyForecasts = daily,
            hourlyForecasts = hourly,
            alerts = alerts,
            sunTimes = sunTimes,
            fetchedAt = fetchedAt,
            fromCache = fromCache,
        )
    }

    private fun parseCityMetadata(feature: JsonObject, lang: String): WeatherCity? {
        val props = feature.obj("properties") ?: return null
        val siteId = props.plainString("identifier") ?: feature.plainString("id") ?: return null
        val name = props.localizedString("name", lang) ?: siteId
        val region = props.localizedString("region", lang)
        val province = siteId.substringBefore('-', "").takeIf { it.length == 2 }?.uppercase()
        val coords = feature.obj("geometry")?.get("coordinates")?.takeIf { it.isJsonArray }?.asJsonArray
        val lon = coords?.takeIf { it.size() >= 2 }?.get(0)?.asDoubleOrNull()
        val lat = coords?.takeIf { it.size() >= 2 }?.get(1)?.asDoubleOrNull()
        return WeatherCity(
            siteId = siteId,
            name = name,
            province = province,
            region = region,
            lat = lat,
            lon = lon,
        )
    }

    private fun parseCurrentConditions(cc: JsonObject, lang: String): CurrentConditions {
        val tempC = cc.obj("temperature")?.localizedDouble("value", lang)
        val windChill = cc.obj("windChill")?.localizedDouble("value", lang)
        val humidex = cc.obj("humidex")?.localizedDouble("value", lang)
        val feelsLike = windChill ?: humidex
        val dewpointC = cc.obj("dewpoint")?.localizedDouble("value", lang)
        val condition = cc.localizedString("condition", lang).orEmpty()
        val iconCode = cc.obj("iconCode")?.get("value")?.asIntOrNull()
        val humidity = cc.obj("relativeHumidity")?.localizedInt("value", lang)
        val wind = cc.obj("wind")
        val windKmh = wind?.obj("speed")?.localizedInt("value", lang)
        val windGust = wind?.obj("gust")?.localizedInt("value", lang)?.takeIf { it > 0 }
        val windDir = wind?.obj("direction")?.localizedString("value", lang)
        val pressure = cc.obj("pressure")
        val pressureKpa = pressure?.localizedDouble("value", lang)
        val pressureTendency = pressure?.localizedString("tendency", lang)
        val visibilityKm = cc.obj("visibility")?.localizedDouble("value", lang)
        val stationName = cc.obj("station")?.localizedString("value", lang)
        val observedAt = cc.localizedString("timestamp", lang)?.let(::parseInstant)
            ?: cc.plainString("timestamp")?.let(::parseInstant)

        return CurrentConditions(
            temperatureC = tempC,
            feelsLikeC = feelsLike,
            dewpointC = dewpointC,
            conditionText = condition,
            iconCode = iconCode,
            humidityPercent = humidity,
            windKmh = windKmh,
            windGustKmh = windGust,
            windDirection = windDir,
            pressureKpa = pressureKpa,
            pressureTendency = pressureTendency,
            visibilityKm = visibilityKm,
            stationName = stationName,
            observedAt = observedAt,
        )
    }

    private fun parseForecastPeriod(fc: JsonObject, lang: String): ForecastPeriod? {
        val period = fc.obj("period")
        val name = period?.localizedString("textForecastName", lang)
            ?: period?.localizedString("value", lang)
            ?: return null
        val abbr = fc.obj("abbreviatedForecast")
        val summary = abbr?.localizedString("textSummary", lang) ?: fc.localizedString("cloudPrecip", lang).orEmpty()
        val iconCode = abbr?.obj("icon")?.get("value")?.asIntOrNull()
        val detailed = fc.localizedString("textSummary", lang).orEmpty()
        val cloudPrecip = fc.localizedString("cloudPrecip", lang).orEmpty()
        val pop = abbr?.obj("pop")?.localizedInt("value", lang)
            ?: POP_REGEX.find(cloudPrecip)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: POP_REGEX.find(detailed)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val windSummary = fc.obj("winds")?.localizedString("textSummary", lang)

        val tempObj = fc.obj("temperatures")
            ?.get("temperature")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.firstOrNull()?.asObjOrNull()
        val tempC = tempObj?.localizedDouble("value", lang)?.roundToInt()
        val tempClass = tempObj?.localizedString("class", lang)?.lowercase()
        val lowerName = name.lowercase()
        val isHigh = when (tempClass) {
            "low" -> false
            "high" -> true
            else -> !lowerName.contains("night") && !lowerName.contains("tonight") && !lowerName.contains("nuit")
        }

        return ForecastPeriod(
            name = name,
            temperatureC = tempC,
            isHigh = isHigh,
            summary = summary,
            detailedText = detailed,
            precipProbabilityPercent = pop,
            iconCode = iconCode,
            windSummary = windSummary,
        )
    }

    private fun parseHourlyForecast(hf: JsonObject, lang: String): HourlyForecast? {
        val ts = hf.plainString("timestamp")?.let(::parseInstant)
            ?: hf.localizedString("timestamp", lang)?.let(::parseInstant)
            ?: return null
        val tempC = hf.obj("temperature")?.localizedDouble("value", lang)?.roundToInt() ?: return null
        val condition = hf.localizedString("condition", lang).orEmpty()
        val iconCode = hf.obj("iconCode")?.get("value")?.asIntOrNull()
        val pop = hf.obj("lop")?.localizedInt("value", lang)
        val wind = hf.obj("wind")
        val windKmh = wind?.obj("speed")?.localizedInt("value", lang)
        val windDir = wind?.obj("direction")?.localizedString("value", lang)

        return HourlyForecast(
            time = ts,
            temperatureC = tempC,
            conditionText = condition,
            precipProbabilityPercent = pop,
            iconCode = iconCode,
            windKmh = windKmh,
            windDirection = windDir,
        )
    }

    private fun parseAlert(w: JsonObject, lang: String): WeatherAlert? {
        val headline = w.localizedString("description", lang)
            ?: w.localizedString("headline", lang)
            ?: w.plainString("description")
            ?: return null
        val type = w.localizedString("type", lang) ?: w.plainString("type") ?: "alert"
        val priority = w.localizedString("priority", lang) ?: w.plainString("priority") ?: "medium"
        val detail = w.localizedString("text", lang) ?: w.localizedString("url", lang)
        val issuedAt = (w.plainString("eventIssueTime") ?: w.localizedString("eventIssueTime", lang))
            ?.let(::parseInstant)
        return WeatherAlert(
            type = type,
            priority = priority,
            headline = headline,
            description = detail,
            issuedAt = issuedAt,
        )
    }

    private fun parseInstant(raw: String): Instant? = runCatching { Instant.parse(raw.trim()) }.getOrNull()

    private fun JsonElement.asObjOrNull(): JsonObject? = if (isJsonObject) asJsonObject else null
    private fun JsonObject.obj(key: String): JsonObject? = get(key)?.asObjOrNull()
    private fun JsonObject.plainString(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.localizedElement(key: String, lang: String): JsonElement? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        if (el.isJsonObject) {
            val o = el.asJsonObject
            return o.get(lang) ?: o.get("en") ?: o.get("fr")
        }
        return el
    }

    private fun JsonObject.localizedString(key: String, lang: String): String? =
        localizedElement(key, lang)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.localizedDouble(key: String, lang: String): Double? =
        localizedElement(key, lang)?.asDoubleOrNull()

    private fun JsonObject.localizedInt(key: String, lang: String): Int? =
        localizedElement(key, lang)?.asIntOrNull()

    private fun JsonElement.asDoubleOrNull(): Double? = when {
        isJsonNull || !isJsonPrimitive -> null
        else -> runCatching { asDouble }.getOrNull() ?: runCatching { asString.trim().toDouble() }.getOrNull()
    }

    private fun JsonElement.asIntOrNull(): Int? = when {
        isJsonNull || !isJsonPrimitive -> null
        else -> runCatching { asInt }.getOrNull()
            ?: runCatching { asDouble.roundToInt() }.getOrNull()
            ?: runCatching { asString.trim().toInt() }.getOrNull()
    }
}
