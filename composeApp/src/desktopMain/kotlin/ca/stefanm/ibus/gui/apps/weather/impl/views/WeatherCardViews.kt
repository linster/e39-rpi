package ca.stefanm.ibus.gui.apps.weather.impl.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.apps.weather.impl.icons.EnvCanadaIconMapper
import ca.stefanm.ibus.gui.apps.weather.impl.icons.WeatherIcon
import ca.stefanm.ibus.gui.apps.weather.impl.icons.WeatherIconGraphic
import ca.stefanm.ibus.gui.apps.weather.impl.models.CityWeatherReport
import ca.stefanm.ibus.gui.apps.weather.impl.models.CurrentConditions
import ca.stefanm.ibus.gui.apps.weather.impl.models.ForecastPeriod
import ca.stefanm.ibus.gui.apps.weather.impl.models.SunTimes
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherAlert
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherTemperatureUnit
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.SavedWeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.ArbitraryContentsMenuItem
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem as HmiChipMenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Paired day/night forecast entry for a single calendar day (up to 7 days from Environment Canada). */
data class DailyForecastDay(
    val dayLabel: String,
    val shortLabel: String,
    val dayPeriod: ForecastPeriod?,
    val nightPeriod: ForecastPeriod?,
) {
    val primaryPeriod: ForecastPeriod get() = dayPeriod ?: nightPeriod!!
    val iconCode: Int? get() = primaryPeriod.iconCode
    val icon: WeatherIcon get() = EnvCanadaIconMapper.fromCode(iconCode)
    val highC: Int? get() = dayPeriod?.temperatureC ?: nightPeriod?.takeIf { it.isHigh }?.temperatureC
    val lowC: Int? get() = nightPeriod?.temperatureC ?: dayPeriod?.takeIf { !it.isHigh }?.temperatureC

    val maxPopPercent: Int?
        get() = listOfNotNull(
            dayPeriod?.precipProbabilityPercent,
            nightPeriod?.precipProbabilityPercent,
        ).maxOrNull()

    val summary: String
        get() = primaryPeriod.summary.ifBlank { nightPeriod?.summary.orEmpty() }

    fun hiLoCompact(): String = when {
        highC != null && lowC != null -> "${highC}°/${lowC}°"
        highC != null -> "H:${highC}°"
        lowC != null -> "L:${lowC}°"
        else -> "--"
    }

    fun hiLoSpaced(): String = when {
        highC != null && lowC != null -> "${highC}° / ${lowC}°"
        highC != null -> "Hi ${highC}°"
        lowC != null -> "Lo ${lowC}°"
        else -> "--"
    }
}

/** Compact cell for the 3-day outlook strip on `WeatherAppHomeScreen`. */
data class ThreeDayCell(
    val label: String,
    val icon: WeatherIcon,
    val highC: Int?,
    val lowC: Int?,
    val precipPercent: Int?,
) {
    fun tempRangeText(): String = when {
        highC != null && lowC != null -> "${highC}°/${lowC}°"
        highC != null -> "${highC}°"
        lowC != null -> "${lowC}°"
        else -> "--"
    }
}

/** Pure formatting & telemetry helpers shared by Weather cards and forecast side panes (#173, #212). */
object WeatherCardFormatting {

    private val HOURLY_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    /**
     * Compact Windchill / Humidex / Feels-like tag for cards:
     * - `WC -24°` when cold (`temp <= 0°C` and `feelsLike < temp`)
     * - `Hx 28°` when warm (`temp >= 20°C` and `feelsLike > temp`)
     * - `Feels 11°` otherwise when `feelsLikeC` is present.
     */
    fun formatFeelsLikeTag(current: CurrentConditions?): String? {
        val feels = current?.feelsLikeC ?: return null
        val temp = current.temperatureC
        val rounded = feels.roundToInt()
        return when {
            temp != null && temp <= 0.0 && feels < temp - 0.4 -> "WC ${rounded}°"
            temp != null && temp >= 20.0 && feels > temp + 0.4 -> "Hx ${rounded}°"
            else -> "Feels ${rounded}°"
        }
    }

    /** Structured label/value pair for Windchill / Humidex / Feels-like telemetry rows. */
    fun formatFeelsLikePair(current: CurrentConditions?): Pair<String, String>? {
        val feels = current?.feelsLikeC ?: return null
        val temp = current.temperatureC
        val rounded = feels.roundToInt()
        val label = when {
            temp != null && temp <= 0.0 && feels < temp - 0.4 -> "Windchill"
            temp != null && temp >= 20.0 && feels > temp + 0.4 -> "Humidex"
            else -> "Feels like"
        }
        return label to "${rounded}°C"
    }

    /** Verbose Windchill / Humidex / Feels-like line for the detailed forecast side pane. */
    fun formatFeelsLikeVerbose(current: CurrentConditions?): String? =
        formatFeelsLikePair(current)?.let { (label, value) -> "$label: $value" }

    /** Formats sunrise/sunset into a compact single-line telemetry value (e.g. `↑07:31 ↓16:20`). */
    fun formatSunTimesCompact(sunTimes: SunTimes?, zoneId: ZoneId = ZoneId.systemDefault()): Pair<String, String>? {
        if (sunTimes == null) return null
        val rise = sunTimes.sunrise?.let { formatHourlyTime(it, zoneId) }
        val set = sunTimes.sunset?.let { formatHourlyTime(it, zoneId) }
        return when {
            rise != null && set != null -> "Sun" to "↑$rise ↓$set"
            rise != null -> "Sunrise" to rise
            set != null -> "Sunset" to set
            else -> null
        }
    }

    /** Extracts today's (or nearest upcoming) high and low temperatures from daily forecasts. */
    fun extractTodayHiLo(report: CityWeatherReport?): Pair<Int?, Int?> {
        val periods = report?.dailyForecasts.orEmpty()
        if (periods.isEmpty()) return null to null
        val firstHigh = periods.take(2).firstOrNull { it.isHigh && it.temperatureC != null }?.temperatureC
            ?: periods.firstOrNull { it.isHigh && it.temperatureC != null }?.temperatureC
        val firstLow = periods.take(2).firstOrNull { !it.isHigh && it.temperatureC != null }?.temperatureC
            ?: periods.firstOrNull { !it.isHigh && it.temperatureC != null }?.temperatureC
        return firstHigh to firstLow
    }

    fun formatHiLo(report: CityWeatherReport?): String? {
        val (hi, lo) = extractTodayHiLo(report)
        return when {
            hi != null && lo != null -> "H:${hi}° L:${lo}°"
            hi != null -> "H:${hi}°"
            lo != null -> "L:${lo}°"
            else -> null
        }
    }

    /** Best immediate precipitation probability (%) from today's forecast or next hourly slots. */
    fun extractCurrentPopPercent(report: CityWeatherReport?): Int? {
        if (report == null) return null
        val fromDaily = report.dailyForecasts.firstOrNull()?.precipProbabilityPercent
        if (fromDaily != null) return fromDaily
        return report.hourlyForecasts.take(3).mapNotNull { it.precipProbabilityPercent }.maxOrNull()
    }

    fun formatWindCompact(current: CurrentConditions?): String? {
        val kmh = current?.windKmh ?: return null
        val dir = current.windDirection?.trim().orEmpty()
        val gust = current.windGustKmh?.takeIf { it > kmh }
        val speedPart = if (gust != null) "${kmh}g${gust}" else "$kmh"
        return if (dir.isNotEmpty()) "$dir ${speedPart}km/h" else "${speedPart}km/h"
    }

    /**
     * Dense single-line telemetry strip combining feels-like (WC/Hx), rain chance (POP%),
     * wind (+ gusts), and relative humidity (RH%).
     */
    fun formatTelemetryLine(report: CityWeatherReport?): String {
        if (report == null) return "Waiting for weather data..."
        val current = report.current
        val parts = mutableListOf<String>()
        formatFeelsLikeTag(current)?.let { parts.add(it) }
        extractCurrentPopPercent(report)?.let { parts.add("POP $it%") }
        formatWindCompact(current)?.let { parts.add(it) }
        current?.humidityPercent?.let { parts.add("RH $it%") }
        if (report.fromCache) parts.add("cached")
        return parts.joinToString(" · ")
    }

    /**
     * Groups Environment Canada day/night [ForecastPeriod]s into up to [maxDays] paired
     * [DailyForecastDay] entries (supporting both morning-first `Today`/`Tonight` and
     * evening-first `Tonight`/`Friday`/`Friday night` sequences in English & French).
     */
    fun groupDailyForecasts(periods: List<ForecastPeriod>, maxDays: Int = 7): List<DailyForecastDay> {
        if (periods.isEmpty() || maxDays <= 0) return emptyList()
        val days = mutableListOf<DailyForecastDay>()
        var idx = 0
        while (idx < periods.size && days.size < maxDays) {
            val first = periods[idx]
            val next = periods.getOrNull(idx + 1)
            val pairWithNext = next != null && isNightCompanion(first, next)
            val dayPeriod = when {
                first.isHigh -> first
                pairWithNext && next!!.isHigh -> next
                else -> null
            }
            val nightPeriod = when {
                !first.isHigh -> first
                pairWithNext && !next!!.isHigh -> next
                else -> null
            }
            val primaryName = (dayPeriod ?: first).name.trim()
            days.add(
                DailyForecastDay(
                    dayLabel = primaryName,
                    shortLabel = shortenDayLabel(primaryName),
                    dayPeriod = dayPeriod,
                    nightPeriod = nightPeriod,
                )
            )
            idx += if (pairWithNext) 2 else 1
        }
        return days
    }

    fun extractDailyForecastDays(report: CityWeatherReport?, maxDays: Int = 7): List<DailyForecastDay> =
        groupDailyForecasts(report?.dailyForecasts.orEmpty(), maxDays = maxDays)

    /**
     * Groups Environment Canada day/night [ForecastPeriod]s into up to 3 compact day cells
     * (`Today`, `Tom.`, `Mon`, etc.) for the Home screen outlook strip.
     */
    fun extractThreeDayCells(report: CityWeatherReport?): List<ThreeDayCell> =
        extractDailyForecastDays(report, maxDays = 3).map { day ->
            ThreeDayCell(
                label = day.shortLabel,
                icon = day.icon,
                highC = day.highC,
                lowC = day.lowC,
                precipPercent = day.maxPopPercent,
            )
        }

    fun isWarningAlert(alert: WeatherAlert): Boolean {
        val type = alert.type.lowercase()
        val prio = alert.priority.lowercase()
        return type.contains("warning") || prio == "urgent" || prio == "high"
    }

    fun formatHourlyTime(epochInstant: java.time.Instant, zoneId: ZoneId = ZoneId.systemDefault()): String =
        HOURLY_TIME_FMT.format(epochInstant.atZone(zoneId))

    internal fun isNightCompanion(first: ForecastPeriod, second: ForecastPeriod): Boolean {
        if (!first.isHigh || second.isHigh) return false
        val a = first.name.trim().lowercase()
        val b = second.name.trim().lowercase()
        if ((a == "today" || a == "this afternoon" || a == "this morning") && b == "tonight") return true
        if (a == "aujourd'hui" && (b.contains("ce soir") || b.contains("cette nuit"))) return true
        val dayToken = a.substringBefore(' ')
        return (b.contains("night") || b.contains("nuit") || b.contains("soir")) && b.startsWith(dayToken)
    }

    internal fun shortenDayLabel(rawName: String): String {
        val trimmed = rawName.trim()
        val lower = trimmed.lowercase()
        return when {
            lower == "today" -> "Today"
            lower == "tonight" || lower.startsWith("ce soir") -> "Tnght"
            lower == "tomorrow" -> "Tom."
            lower.endsWith(" night") -> "${trimmed.take(3)} Nt"
            trimmed.length > 5 -> trimmed.take(3)
            else -> trimmed
        }
    }
}

/**
 * Theme-native weather city card built on [ArbitraryContentsMenuItem] (`ItemChipOrientation.W`).
 * Reused on both `WeatherAppHomeScreen` (favourite city) and `MultiCityWeatherListScreen`.
 */
@Composable
fun WeatherCityCard(
    city: SavedWeatherCity,
    report: CityWeatherReport?,
    isFavourite: Boolean,
    isGpsResolved: Boolean = false,
    isSelected: Boolean,
    compact: Boolean = false,
    onClicked: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val current = report?.current
    val icon = EnvCanadaIconMapper.fromCode(current?.iconCode)
    val tempText = current?.temperatureC?.let { WeatherTemperatureUnit.CELSIUS.format(it) } ?: "--°C"
    val conditionText = current?.conditionText?.takeIf { it.isNotBlank() }
        ?: if (report == null) "Loading..." else "No current observation"
    val hiLoText = WeatherCardFormatting.formatHiLo(report)
    val telemetryLine = WeatherCardFormatting.formatTelemetryLine(report)
    val topAlert = report?.alerts?.firstOrNull()

    val iconSize: Dp = if (compact) 24.dp else 30.dp
    val titleFontSize = if (compact) theme.smallItem.fontSize else theme.bigItem.fontSize
    val detailFontSize = theme.smallItem.fontSize

    val displayTitle = buildString {
        append(city.displayName)
        if (isFavourite) append(" ★")
        if (isGpsResolved) append(" [GPS]")
    }

    ArbitraryContentsMenuItem(
        boxModifier = Modifier.fillMaxWidth(),
        chipOrientation = ItemChipOrientation.W,
        isSelected = isSelected,
        isSmallSize = compact,
        onClicked = onClicked,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WeatherIconGraphic(
                icon = icon,
                modifier = Modifier.size(iconSize),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                // Row 1: City name (+ ★ / [GPS])  |  Alert badge  |  Current temperature
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = displayTitle,
                        color = theme.colors.TEXT_WHITE,
                        fontSize = titleFontSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (topAlert != null) {
                        val isWarning = WeatherCardFormatting.isWarningAlert(topAlert)
                        Box(
                            modifier = Modifier
                                .background(
                                    if (isWarning) theme.statusChipColors.criticalBg
                                    else theme.statusChipColors.warningBg
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "!",
                                color = if (isWarning) theme.statusChipColors.criticalFg
                                else theme.statusChipColors.warningFg,
                                fontSize = detailFontSize,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = tempText,
                        color = theme.colors.TEXT_WHITE,
                        fontSize = titleFontSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }

                // Row 2: Condition text  |  Today's Hi/Lo
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = conditionText,
                        color = theme.colors.textMenuColorAccent,
                        fontSize = detailFontSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (hiLoText != null) {
                        Text(
                            text = hiLoText,
                            color = theme.colors.TEXT_WHITE,
                            fontSize = detailFontSize,
                            maxLines = 1,
                        )
                    }
                }

                // Row 3: High-density telemetry (Windchill/Humidex · POP% · Wind/Gust · RH%)
                if (telemetryLine.isNotEmpty()) {
                    Text(
                        text = telemetryLine,
                        color = theme.colors.textMenuColorAccent,
                        fontSize = detailFontSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Compact 3-day outlook strip for `WeatherAppHomeScreen`, using theme hairline dividers
 * (`sideMenuBorder`) and EC vector icons (`WeatherIconCanvas`).
 */
@Composable
fun HomeThreeDayStrip(
    report: CityWeatherReport?,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val cells = WeatherCardFormatting.extractThreeDayCells(report)
    if (cells.isEmpty()) return
    val theme = ThemeWrapper.ThemeHandle.current

    Column(modifier = modifier.fillMaxWidth()) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(theme.colors.sideMenuBorder)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 6.dp, vertical = if (compact) 2.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            cells.forEachIndexed { index, cell ->
                if (index > 0) {
                    Spacer(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(theme.colors.sideMenuBorder)
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                ) {
                    WeatherIconGraphic(
                        icon = cell.icon,
                        modifier = Modifier.size(if (compact) 14.dp else 18.dp),
                    )
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = cell.label,
                            color = theme.colors.textMenuColorAccent,
                            fontSize = theme.smallItem.fontSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val detail = buildString {
                            append(cell.tempRangeText())
                            cell.precipPercent?.takeIf { it > 0 }?.let { append(" $it%") }
                        }
                        Text(
                            text = detail,
                            color = theme.colors.TEXT_WHITE,
                            fontSize = theme.smallItem.fontSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SidePaneSectionHeader(title: String) {
    val theme = ThemeWrapper.ThemeHandle.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(theme.colors.sideMenuBorder)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = title.uppercase(),
            color = theme.colors.textMenuColorAccent,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SidePaneInfoSection(
    isSelected: Boolean,
    onClicked: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val focusModifier = if (isSelected) {
        Modifier.border(width = 1.5.dp, color = theme.colors.selectedColor)
    } else {
        Modifier
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp)
            .then(focusModifier)
            .clickable { onClicked() }
            .semantics { selected = isSelected }
            .padding(horizontal = 5.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

@Composable
private fun SidePaneTelemetryRow(
    label: String,
    value: String,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = theme.colors.textMenuColorAccent,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 4.dp),
        )
        Text(
            text = value,
            color = theme.colors.TEXT_WHITE,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Opens a scrollable HMI `SidePanelMenu` showing top actions (`Go Back`, `7-Day Forecast...`,
 * `Set as Favourite`, `Refresh City`) with `ItemChipOrientation.W` chips, followed by chip-free,
 * theme-native sections for active alerts, current telemetry (including sunrise/sunset), next
 * hours, and a compact icon-backed 7-day outlook (#173, #212).
 */
fun openCityForecastSidePane(
    modalMenuService: ModalMenuService,
    multiCityListRepo: MultiCityListRepo,
    weatherRepository: WeatherRepository,
    notificationHub: NotificationHub,
    scope: CoroutineScope,
    city: SavedWeatherCity,
    report: CityWeatherReport?,
    isFavourite: Boolean,
    tag: String,
    navigationNodeTraverser: NavigationNodeTraverser? = null,
) {
    val current = report?.current
    val dailyDays = WeatherCardFormatting.extractDailyForecastDays(report, maxDays = 7)

    val openSevenDay: (() -> Unit)? = navigationNodeTraverser?.let { traverser ->
        {
            modalMenuService.closeSidePaneOverlay(true)
            WeatherSevenDayForecastScreen.openForCity(traverser, city)
        }
    }

    val telemetryRows: List<Pair<String, String>> = buildList {
        WeatherCardFormatting.formatFeelsLikePair(current)?.let { add(it) }
        WeatherCardFormatting.formatWindCompact(current)?.let { add("Wind" to it) }
        current?.humidityPercent?.let { add("Humidity" to "$it%") }
        current?.pressureKpa?.let { kpa ->
            val trend = current.pressureTendency?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            add("Pressure" to String.format(Locale.US, "%.1f kPa%s", kpa, trend))
        }
        current?.visibilityKm?.let { vis ->
            add("Visibility" to String.format(Locale.US, "%.1f km", vis))
        }
        WeatherCardFormatting.formatSunTimesCompact(report?.sunTimes)?.let { add(it) }
    }

    val items: List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit> =
        buildList {
            // Selectable actions at the top — only real actions wear ItemChipOrientation.W chips.
            if (openSevenDay != null) {
                add { allocatedIndex, currentIndex ->
                    HmiChipMenuItem(
                        label = "7-Day Forecast...",
                        chipOrientation = ItemChipOrientation.W,
                        isSelected = allocatedIndex == currentIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { openSevenDay() },
                    )
                }
            }

            if (!isFavourite) {
                add { allocatedIndex, currentIndex ->
                    HmiChipMenuItem(
                        label = "Set as Favourite",
                        chipOrientation = ItemChipOrientation.W,
                        isSelected = allocatedIndex == currentIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            multiCityListRepo.setDefaultCity(city.normalizedSiteId)
                            modalMenuService.closeSidePaneOverlay(true)
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.NONE,
                                    "Default forecast: ${city.displayName}",
                                )
                            )
                        },
                    )
                }
            }

            add { allocatedIndex, currentIndex ->
                HmiChipMenuItem(
                    label = "Refresh City",
                    chipOrientation = ItemChipOrientation.W,
                    isSelected = allocatedIndex == currentIndex,
                    isSmallSize = true,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            val res = weatherRepository.refreshCity(city.normalizedSiteId, forceNetwork = true)
                            res.fold(
                                onSuccess = {
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.NONE,
                                            "Weather updated",
                                            city.displayName,
                                        )
                                    )
                                },
                                onFailure = { err ->
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.ALERT_TRIANGLE,
                                            "Weather refresh failed",
                                            err.message ?: "Network error",
                                        )
                                    )
                                },
                            )
                        }
                    },
                )
            }

            // Read-only sections — chip-free with theme hairline headers so actions stand out cleanly.
            if (report != null && report.alerts.isNotEmpty()) {
                add { allocatedIndex, currentIndex ->
                    val theme = ThemeWrapper.ThemeHandle.current
                    SidePaneInfoSection(
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {},
                    ) {
                        SidePaneSectionHeader("Alerts")
                        report.alerts.forEach { alert ->
                            val isWarning = WeatherCardFormatting.isWarningAlert(alert)
                            val bg = if (isWarning) theme.statusChipColors.criticalBg else theme.statusChipColors.warningBg
                            val fg = if (isWarning) theme.statusChipColors.criticalFg else theme.statusChipColors.warningFg
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(bg)
                                    .padding(horizontal = 5.dp, vertical = 3.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                Text(
                                    text = "! ${alert.headline}",
                                    color = fg,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                alert.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Text(
                                        text = desc,
                                        color = fg,
                                        fontSize = 8.5.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (telemetryRows.isNotEmpty()) {
                add { allocatedIndex, currentIndex ->
                    SidePaneInfoSection(
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {},
                    ) {
                        SidePaneSectionHeader("Current")
                        telemetryRows.forEach { (label, value) ->
                            SidePaneTelemetryRow(label = label, value = value)
                        }
                    }
                }
            }

            if (report != null && report.hourlyForecasts.isNotEmpty()) {
                add { allocatedIndex, currentIndex ->
                    val theme = ThemeWrapper.ThemeHandle.current
                    SidePaneInfoSection(
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {},
                    ) {
                        SidePaneSectionHeader("Next Hours")
                        report.hourlyForecasts.take(6).forEach { slot ->
                            val timeStr = WeatherCardFormatting.formatHourlyTime(slot.time)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = timeStr,
                                    color = theme.colors.textMenuColorAccent,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                WeatherIconGraphic(
                                    iconCode = slot.iconCode,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "${slot.temperatureC}°",
                                    color = theme.colors.TEXT_WHITE,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = slot.conditionText,
                                    color = theme.colors.textMenuColorAccent,
                                    fontSize = 8.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                slot.precipProbabilityPercent?.takeIf { it > 0 }?.let { pop ->
                                    Text(
                                        text = "$pop%",
                                        color = theme.colors.TEXT_WHITE,
                                        fontSize = 8.5.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (dailyDays.isNotEmpty()) {
                add { allocatedIndex, currentIndex ->
                    val theme = ThemeWrapper.ThemeHandle.current
                    SidePaneInfoSection(
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            openSevenDay?.invoke()
                        },
                    ) {
                        SidePaneSectionHeader("7-Day Outlook")
                        dailyDays.forEach { day ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = day.shortLabel,
                                    color = theme.colors.textMenuColorAccent,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(30.dp),
                                )
                                WeatherIconGraphic(
                                    icon = day.icon,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = day.hiLoCompact(),
                                    color = theme.colors.TEXT_WHITE,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                day.maxPopPercent?.takeIf { it > 0 }?.let { pop ->
                                    Text(
                                        text = "$pop%",
                                        color = theme.colors.textMenuColorAccent,
                                        fontSize = 8.5.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

    modalMenuService.showSidePaneOverlay(darkenBackground = true) {
        SidePanelMenu.SmoothScrollSidePanelMenuCustomViews(
            title = city.displayName,
            tag = "$tag:Forecast",
            onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
            text = {
                val theme = ThemeWrapper.ThemeHandle.current
                val temp = current?.temperatureC?.let { WeatherTemperatureUnit.CELSIUS.format(it) } ?: "--°C"
                val cond = current?.conditionText?.takeIf { it.isNotBlank() } ?: "No observation"
                val hiLo = WeatherCardFormatting.formatHiLo(report)
                val subLine = if (hiLo != null) "$hiLo · ${city.normalizedSiteId.uppercase()}" else city.cityDetail()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    WeatherIconGraphic(
                        iconCode = current?.iconCode,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$temp · $cond",
                            color = theme.colors.TEXT_WHITE,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subLine,
                            color = theme.colors.textMenuColorAccent,
                            fontSize = 8.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            items = items,
        )
    }
}

/**
 * Shared Environment Canada city-search & add flow used by both `WeatherAppSettingsScreen`
 * and `MultiCityListEditorScreen` (#173).
 */
fun openSearchAndAddCityKeyboard(
    modalMenuService: ModalMenuService,
    weatherRepository: WeatherRepository,
    multiCityListRepo: MultiCityListRepo,
    notificationHub: NotificationHub,
    scope: CoroutineScope,
    tag: String,
) {
    modalMenuService.showKeyboard(
        type = Keyboard.KeyboardType.FULL,
        prompt = "Search Canadian city (e.g. Vancouver)",
        onTextEntered = { query ->
            scope.launch {
                val res = weatherRepository.searchCities(query)
                res.fold(
                    onSuccess = { matches ->
                        showCitySearchResultsSidePane(
                            modalMenuService = modalMenuService,
                            weatherRepository = weatherRepository,
                            multiCityListRepo = multiCityListRepo,
                            notificationHub = notificationHub,
                            scope = scope,
                            query = query,
                            matches = matches,
                            tag = tag,
                        )
                    },
                    onFailure = { err ->
                        notificationHub.postNotificationBackground(
                            Notification(
                                Notification.NotificationImage.ALERT_TRIANGLE,
                                "City search failed",
                                err.message ?: "Could not load EC station list",
                            )
                        )
                    },
                )
            }
        },
    )
}

fun showCitySearchResultsSidePane(
    modalMenuService: ModalMenuService,
    weatherRepository: WeatherRepository,
    multiCityListRepo: MultiCityListRepo,
    notificationHub: NotificationHub,
    scope: CoroutineScope,
    query: String,
    matches: List<WeatherCity>,
    tag: String,
) {
    val savedIds = multiCityListRepo.cities.value.map { it.normalizedSiteId }.toSet()
    val buttons: List<MenuItem> = if (matches.isEmpty()) {
        listOf(
            TextMenuItem(
                title = "No stations matching \"$query\"",
                isSelectable = false,
                onClicked = {},
            )
        )
    } else {
        matches.map { station ->
            val alreadySaved = station.siteId.trim().lowercase() in savedIds
            val prov = station.province?.let { ", $it" }.orEmpty()
            val label = buildString {
                append("${station.name}$prov (${station.shortCode})")
                if (alreadySaved) append(" [saved]")
            }
            TextMenuItem(
                title = label,
                onClicked = {
                    modalMenuService.closeSidePaneOverlay(true)
                    val saved = SavedWeatherCity.fromWeatherCity(station)
                    val added = multiCityListRepo.addCity(saved)
                    if (added) {
                        scope.launch { weatherRepository.refreshCity(saved.normalizedSiteId) }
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
                },
            )
        }
    }

    modalMenuService.showSidePaneOverlay(darkenBackground = true) {
        SidePanelMenu.SmoothScrollSidePanelMenu(
            title = "Add Weather City",
            tag = "$tag:CitySearch",
            onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
            text = {
                InfoLabel(
                    if (query.isBlank()) "Environment Canada stations"
                    else "Matches for \"$query\"",
                    FontWeight.Bold,
                )
            },
            buttons = buttons,
        )
    }
}
