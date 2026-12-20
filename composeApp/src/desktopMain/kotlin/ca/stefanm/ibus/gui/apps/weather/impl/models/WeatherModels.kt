package ca.stefanm.ibus.gui.apps.weather.impl.models

import java.time.Instant
import kotlin.math.roundToInt

/** Temperature display unit helper. */
enum class WeatherTemperatureUnit(val symbol: String) {
    CELSIUS("°C"),
    FAHRENHEIT("°F");

    fun format(celsius: Double): String {
        val v = if (this == FAHRENHEIT) celsius * 9.0 / 5.0 + 32.0 else celsius
        return "${v.roundToInt()}$symbol"
    }
}

/** An Environment Canada citypage site (e.g. `on-118` Ottawa, `ab-50` Edmonton). */
data class WeatherCity(
    val siteId: String,
    val name: String,
    val province: String? = null,
    val region: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
) {
    val shortCode: String get() = siteId.uppercase()
}

/** Current observed weather conditions from `currentConditions`. */
data class CurrentConditions(
    val temperatureC: Double? = null,
    val feelsLikeC: Double? = null,
    val dewpointC: Double? = null,
    val conditionText: String = "",
    val iconCode: Int? = null,
    val humidityPercent: Int? = null,
    val windKmh: Int? = null,
    val windGustKmh: Int? = null,
    val windDirection: String? = null,
    val pressureKpa: Double? = null,
    val pressureTendency: String? = null,
    val visibilityKm: Double? = null,
    val stationName: String? = null,
    val observedAt: Instant? = null,
)

/** One day/night forecast period from `forecastGroup.forecasts`. */
data class ForecastPeriod(
    val name: String,
    val temperatureC: Int? = null,
    val isHigh: Boolean = true,
    val summary: String = "",
    val detailedText: String = "",
    val precipProbabilityPercent: Int? = null,
    val iconCode: Int? = null,
    val windSummary: String? = null,
)

/** One hourly forecast slot from `hourlyForecastGroup.hourlyForecasts`. */
data class HourlyForecast(
    val time: Instant,
    val temperatureC: Int,
    val conditionText: String = "",
    val precipProbabilityPercent: Int? = null,
    val iconCode: Int? = null,
    val windKmh: Int? = null,
    val windDirection: String? = null,
)

/** Active Environment Canada weather alert (Watch / Warning / Statement). */
data class WeatherAlert(
    val type: String,
    val priority: String = "medium",
    val headline: String,
    val description: String? = null,
    val issuedAt: Instant? = null,
)

/** Sunrise and sunset UTC instants from `riseSet`. */
data class SunTimes(
    val sunrise: Instant? = null,
    val sunset: Instant? = null,
)

/** Complete weather report for a single city (#171). */
data class CityWeatherReport(
    val city: WeatherCity,
    val current: CurrentConditions? = null,
    val dailyForecasts: List<ForecastPeriod> = emptyList(),
    val hourlyForecasts: List<HourlyForecast> = emptyList(),
    val alerts: List<WeatherAlert> = emptyList(),
    val sunTimes: SunTimes? = null,
    val fetchedAt: Instant = Instant.now(),
    val fromCache: Boolean = false,
)
