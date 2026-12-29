package ca.stefanm.ibus.gui.apps.weather.impl.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.weather.impl.icons.EnvCanadaIconMapper
import ca.stefanm.ibus.gui.apps.weather.impl.icons.WeatherIconGraphic
import ca.stefanm.ibus.gui.apps.weather.impl.models.ForecastPeriod
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.SavedWeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.ArbitraryContentsMenuItem
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import javax.inject.Inject

/**
 * Full-screen 7-day Environment Canada forecast view (#212).
 *
 * Groups day/night [ForecastPeriod]s into paired [DailyForecastDay] cards with
 * [WeatherIconGraphic] vectors, High/Low temperatures, precipitation probability (`POP%`),
 * concise summaries, and click-to-expand detailed day & night narratives.
 */
@ScreenDoc(
    screenName = "WeatherSevenDayForecastScreen",
    description = "Full 7-day Environment Canada forecast screen with paired day/night icons, High/Low temperatures, POP%, and expandable period details (#212)",
)
@ScreenDoc.OptionalParameters(
    parameterType = WeatherSevenDayForecastScreen.Params::class,
    reason = "Displays the 7-day forecast for a specific city siteId; falls back to the favourite or first configured city",
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class WeatherSevenDayForecastScreen @Inject constructor(
    private val multiCityListRepo: MultiCityListRepo,
    private val weatherRepository: WeatherRepository,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    data class Params(
        val siteId: String,
        val cityName: String? = null,
    )

    companion object {
        const val TAG = "WeatherSevenDayForecastScreen"

        fun openForCity(
            navigationNodeTraverser: NavigationNodeTraverser,
            city: SavedWeatherCity,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                WeatherSevenDayForecastScreen::class.java,
                Params(siteId = city.normalizedSiteId, cityName = city.displayName),
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = WeatherSevenDayForecastScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val params = incoming?.requestParameters as? Params
        val cities by multiCityListRepo.cities.collectAsState()
        val reports by weatherRepository.reports.collectAsState()
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val compact = machineType == MachineType.CARDPUTER_ZERO ||
            LocalDisplayMetrics.current.layoutClass == DisplayLayoutClass.COMPACT

        val fallbackCity = multiCityListRepo.effectiveFavouriteCity() ?: cities.firstOrNull()
        val resolvedSiteId = params?.siteId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: fallbackCity?.normalizedSiteId
            ?: reports.keys.firstOrNull()

        val report = resolvedSiteId?.let { reports[it] }
        val cityDisplayName = params?.cityName?.takeIf { it.isNotBlank() }
            ?: cities.firstOrNull { it.normalizedSiteId == resolvedSiteId }?.displayName
            ?: report?.city?.name
            ?: resolvedSiteId?.uppercase()
            ?: "Weather"

        LaunchedEffect(resolvedSiteId) {
            if (resolvedSiteId != null && reports[resolvedSiteId] == null) {
                weatherRepository.refreshCity(resolvedSiteId)
            }
        }

        val days = WeatherCardFormatting.extractDailyForecastDays(report, maxDays = 7)
        var expandedDayIndex by remember(resolvedSiteId) { mutableStateOf<Int?>(null) }

        val rows: List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit> =
            buildList {
                if (days.isEmpty()) {
                    add { _, _ ->
                        val theme = ThemeWrapper.ThemeHandle.current
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = if (report == null) "Loading 7-day forecast..."
                                else "No daily forecast data available for $cityDisplayName.",
                                color = theme.colors.textMenuColorAccent,
                                fontSize = theme.smallItem.fontSize,
                            )
                        }
                    }
                } else {
                    days.forEachIndexed { index, day ->
                        add { allocatedIndex, currentIndex ->
                            val theme = ThemeWrapper.ThemeHandle.current
                            val isExpanded = expandedDayIndex == index
                            Column(modifier = Modifier.fillMaxWidth()) {
                                WeatherDayForecastRow(
                                    day = day,
                                    isSelected = allocatedIndex == currentIndex,
                                    isExpanded = isExpanded,
                                    compact = compact,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        expandedDayIndex = if (expandedDayIndex == index) null else index
                                    },
                                )
                                if (index < days.lastIndex) {
                                    Spacer(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(theme.colors.sideMenuBorder)
                                    )
                                }
                            }
                        }
                    }
                }
            }

        key(resolvedSiteId, days.size) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreenCustomViews(
                header = "7-Day Forecast: $cityDisplayName",
                prependGoBackEntry = true,
                items = rows,
            )
        }
    }
}

/**
 * Single paired day/night row in [WeatherSevenDayForecastScreen], using [ArbitraryContentsMenuItem]
 * with [ItemChipOrientation.W], EC vector icons, High/Low temps, POP%, and inline detail expansion.
 */
@Composable
fun WeatherDayForecastRow(
    day: DailyForecastDay,
    isSelected: Boolean,
    isExpanded: Boolean,
    compact: Boolean = false,
    onClicked: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val iconSize = if (compact) 20.dp else 24.dp
    val titleFontSize = theme.smallItem.fontSize
    val summaryFontSize = if (compact) 9.5.sp else 10.sp
    val detailFontSize = if (compact) 9.sp else 9.5.sp
    val summaryText = day.summary.ifBlank { EnvCanadaIconMapper.describe(day.iconCode) }

    ArbitraryContentsMenuItem(
        boxModifier = Modifier.fillMaxWidth(),
        chipOrientation = ItemChipOrientation.W,
        isSelected = isSelected,
        isSmallSize = true,
        onClicked = onClicked,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WeatherIconGraphic(
                    icon = day.icon,
                    modifier = Modifier.size(iconSize),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    // Line 1: Day name  |  POP%  |  High / Low
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = day.dayLabel,
                            color = theme.colors.TEXT_WHITE,
                            fontSize = titleFontSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        day.maxPopPercent?.takeIf { it > 0 }?.let { pop ->
                            Text(
                                text = "POP $pop%",
                                color = theme.colors.textMenuColorAccent,
                                fontSize = summaryFontSize,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = day.hiLoSpaced(),
                            color = theme.colors.TEXT_WHITE,
                            fontSize = titleFontSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }

                    // Line 2: Condition summary  |  optional night icon preview
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = summaryText,
                            color = theme.colors.textMenuColorAccent,
                            fontSize = summaryFontSize,
                            maxLines = if (isExpanded) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (day.dayPeriod != null && day.nightPeriod != null && !isExpanded) {
                            WeatherIconGraphic(
                                iconCode = day.nightPeriod.iconCode,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }

            if (isExpanded) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(theme.colors.sideMenuBorder)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    day.dayPeriod?.let { period ->
                        ForecastPeriodDetailBlock(period = period, fontSize = detailFontSize)
                    }
                    day.nightPeriod?.let { period ->
                        ForecastPeriodDetailBlock(period = period, fontSize = detailFontSize)
                    }
                }
            }
        }
    }
}

@Composable
private fun ForecastPeriodDetailBlock(
    period: ForecastPeriod,
    fontSize: androidx.compose.ui.unit.TextUnit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val heading = buildString {
        append(period.name)
        period.temperatureC?.let {
            append(if (period.isHigh) " · High ${it}°C" else " · Low ${it}°C")
        }
        period.precipProbabilityPercent?.takeIf { it > 0 }?.let {
            append(" · POP $it%")
        }
    }
    val narrative = period.detailedText.ifBlank { period.summary }
        .ifBlank { EnvCanadaIconMapper.describe(period.iconCode) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        WeatherIconGraphic(
            iconCode = period.iconCode,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(14.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = heading,
                color = theme.colors.TEXT_WHITE,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = narrative,
                color = theme.colors.textMenuColorAccent,
                fontSize = fontSize,
            )
        }
    }
}
