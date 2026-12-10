package ca.stefanm.ibus.gui.apps.weather.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Tab
import androidx.compose.material.TabRow
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.gui.apps.weather.impl.icons.EnvCanadaIconMapper
import ca.stefanm.ibus.gui.apps.weather.impl.icons.WeatherIconGraphic
import ca.stefanm.ibus.gui.apps.weather.impl.models.CityWeatherReport
import ca.stefanm.ibus.gui.apps.weather.impl.models.CurrentConditions
import ca.stefanm.ibus.gui.apps.weather.impl.models.ForecastPeriod
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherAlert
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherTemperatureUnit
import ca.stefanm.ibus.gui.apps.weather.impl.repo.FakeWeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherScenarioPreset
import ca.stefanm.ibus.gui.debug.windows.NestingCard
import ca.stefanm.ibus.gui.debug.windows.NestingCardHeader
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Debug window for inspecting and simulating [WeatherRepository] (#171, #174):
 * - Simulator & Inspector tab: city selector, one-click scenario presets, current & daily forecast editors,
 *   weather alert injector, and live API/cache controls.
 * - EC Icon Gallery (00–48) tab: complete Environment Canada icon code showcase against a dark BMW card surface.
 */
class WeatherAppViewDebugWindow @Inject constructor(
    private val weatherRepository: WeatherRepository,
    private val logger: Logger,
) : WindowManager.E39Window {

    companion object {
        const val WINDOW_TITLE = "Weather Debug"
        private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault())
        private val BMW_CARD_BG = Color(0xFF14284B)
        private val BMW_TILE_BG = Color(0xFF1D355E)
        private val BMW_BORDER = Color(0xFF4F78B8)
        private val ALERT_WARNING_BG = Color(0xFFB71C1C)
        private val ALERT_WATCH_BG = Color(0xFFE65100)
        private val ALERT_STATEMENT_BG = Color(0xFF1565C0)
    }

    override val title: String = WINDOW_TITLE
    override val size: DpSize = DpSize(1240.dp, 860.dp)
    override val tag: Any = this
    override val defaultPosition = WindowManager.E39Window.DefaultPosition.ANYWHERE

    private enum class DebugTab(val label: String) {
        SIMULATOR("Simulator & Inspector"),
        ICON_GALLERY("EC Icon Gallery (00–48)"),
    }

    override fun content(): @Composable (WindowScope.() -> Unit) = {
        val reports by weatherRepository.reports.collectAsState()
        val lastSyncError by weatherRepository.lastSyncError.collectAsState()
        val lastCacheHit by weatherRepository.lastCacheHit.collectAsState()
        val fakeRepo = weatherRepository as? FakeWeatherRepository
        val scope = rememberCoroutineScope()

        var activeTab by remember { mutableStateOf(DebugTab.SIMULATOR) }
        var selectedSiteId by remember { mutableStateOf(FakeWeatherRepository.OTTAWA.siteId) }
        var displayUnit by remember { mutableStateOf(WeatherTemperatureUnit.CELSIUS) }
        var statusMessage by remember { mutableStateOf<String?>(null) }

        val effectiveSiteId = if (reports.containsKey(selectedSiteId)) {
            selectedSiteId
        } else {
            reports.keys.firstOrNull() ?: selectedSiteId
        }
        val activeReport = reports[effectiveSiteId]

        Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            TabRow(selectedTabIndex = activeTab.ordinal) {
                DebugTab.entries.forEach { tab ->
                    Tab(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        text = { Text(tab.label, fontWeight = FontWeight.SemiBold) },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            ToolbarHeader(
                isFake = weatherRepository.isFake,
                lastCacheHit = lastCacheHit,
                lastSyncError = lastSyncError,
                reportCount = reports.size,
                displayUnit = displayUnit,
                statusMessage = statusMessage,
                onToggleUnit = {
                    displayUnit = if (displayUnit == WeatherTemperatureUnit.CELSIUS) {
                        WeatherTemperatureUnit.FAHRENHEIT
                    } else {
                        WeatherTemperatureUnit.CELSIUS
                    }
                },
                onFetchNow = {
                    scope.launch {
                        statusMessage = "Fetching $effectiveSiteId..."
                        val result = weatherRepository.refreshCity(effectiveSiteId, forceNetwork = true)
                        statusMessage = result.fold(
                            onSuccess = { r ->
                                val src = if (r.fromCache) "offline cache" else if (weatherRepository.isFake) "fake repo" else "live API"
                                "Loaded ${r.city.name} (${r.city.siteId}) from $src"
                            },
                            onFailure = { e -> "Fetch failed: ${e.message}" },
                        )
                    }
                },
                onClearCache = {
                    weatherRepository.clearCache()
                    statusMessage = "Weather cache cleared"
                },
                onResetFake = fakeRepo?.let { repo ->
                    {
                        repo.reset()
                        selectedSiteId = FakeWeatherRepository.OTTAWA.siteId
                        statusMessage = "Reset sample weather data"
                    }
                },
            )

            Spacer(Modifier.height(6.dp))

            when (activeTab) {
                DebugTab.SIMULATOR -> SimulatorTab(
                    reports = reports,
                    selectedSiteId = effectiveSiteId,
                    activeReport = activeReport,
                    fakeRepo = fakeRepo,
                    displayUnit = displayUnit,
                    onSelectSite = { selectedSiteId = it },
                    onStatus = { statusMessage = it },
                )
                DebugTab.ICON_GALLERY -> IconGalleryTab(
                    selectedSiteId = effectiveSiteId,
                    activeIconCode = activeReport?.current?.iconCode,
                    fakeRepo = fakeRepo,
                    onPickIcon = { desc ->
                        if (fakeRepo != null) {
                            fakeRepo.updateReport(effectiveSiteId) { r ->
                                val cc = r.current ?: CurrentConditions()
                                r.copy(
                                    current = cc.copy(
                                        iconCode = desc.code,
                                        conditionText = desc.description,
                                    ),
                                    fetchedAt = Instant.now(),
                                )
                            }
                            statusMessage = "Applied icon ${desc.formattedCode} (${desc.description}) to $effectiveSiteId"
                        } else {
                            statusMessage = "Icon ${desc.formattedCode}: ${desc.description} (switch to FakeWeatherRepository to inject)"
                        }
                    },
                )
            }
        }
    }

    @Composable
    private fun ToolbarHeader(
        isFake: Boolean,
        lastCacheHit: Boolean,
        lastSyncError: String?,
        reportCount: Int,
        displayUnit: WeatherTemperatureUnit,
        statusMessage: String?,
        onToggleUnit: () -> Unit,
        onFetchNow: () -> Unit,
        onClearCache: () -> Unit,
        onResetFake: (() -> Unit)?,
    ) {
        NestingCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val modeLabel = if (isFake) "FakeWeatherRepository (Simulated)" else "EnvironmentCanadaWeatherRepository (Live)"
                    Text(
                        text = "Mode: $modeLabel  |  Cities loaded: $reportCount  |  Cache hit: $lastCacheHit",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                    if (lastSyncError != null) {
                        Text(
                            text = "Last sync error: $lastSyncError",
                            color = Color(0xFFC62828),
                            fontSize = 12.sp,
                        )
                    }
                    if (statusMessage != null) {
                        Text(
                            text = statusMessage,
                            color = Color(0xFF1565C0),
                            fontSize = 12.sp,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onToggleUnit) {
                        Text("Unit: ${displayUnit.symbol}")
                    }
                    Button(onClick = onFetchNow) {
                        Text("Fetch Now")
                    }
                    OutlinedButton(onClick = onClearCache) {
                        Text("Clear Cache")
                    }
                    if (onResetFake != null) {
                        OutlinedButton(onClick = onResetFake) {
                            Text("Reset Sample Weather")
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun SimulatorTab(
        reports: Map<String, CityWeatherReport>,
        selectedSiteId: String,
        activeReport: CityWeatherReport?,
        fakeRepo: FakeWeatherRepository?,
        displayUnit: WeatherTemperatureUnit,
        onSelectSite: (String) -> Unit,
        onStatus: (String) -> Unit,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Left column: City selector, Scenario presets, Alert injector.
            Column(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NestingCard {
                    NestingCardHeader("Cities")
                    val knownCities = (FakeWeatherRepository.SAMPLE_CITIES.map { it.siteId } + reports.keys).distinct()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        knownCities.forEach { siteId ->
                            val report = reports[siteId]
                            val city = report?.city ?: FakeWeatherRepository.SAMPLE_CITIES.firstOrNull { it.siteId == siteId }
                            val selected = siteId == selectedSiteId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) BMW_CARD_BG else Color(0xFFE8EEF5))
                                    .clickable { onSelectSite(siteId) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(BMW_TILE_BG),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        WeatherIconGraphic(iconCode = report?.current?.iconCode, modifier = Modifier.size(26.dp))
                                    }
                                    Column {
                                        Text(
                                            text = "${city?.name ?: siteId} ($siteId)",
                                            color = if (selected) Color.White else Color.Black,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                        )
                                        Text(
                                            text = report?.current?.conditionText?.ifBlank { "No data" } ?: "Not fetched",
                                            color = if (selected) Color(0xFFCFD8DC) else Color.DarkGray,
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                                val tempLabel = report?.current?.temperatureC?.let { displayUnit.format(it) } ?: "--"
                                Text(
                                    text = tempLabel,
                                    color = if (selected) Color(0xFFFFCA28) else Color.Black,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                )
                            }
                        }
                    }
                }

                NestingCard {
                    NestingCardHeader("Scenario Presets (${selectedSiteId})")
                    if (fakeRepo == null) {
                        Text(
                            "Presets require weatherConfig.useFakeData=true.",
                            color = Color.Gray,
                            fontSize = 12.sp,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WeatherScenarioPreset.entries.forEach { preset ->
                                Button(
                                    onClick = {
                                        fakeRepo.applyPreset(selectedSiteId, preset)
                                        logger.i("WeatherDebug", "Applied preset $preset to $selectedSiteId")
                                        onStatus("Applied ${preset.label} to $selectedSiteId")
                                    },
                                ) {
                                    Text(preset.label, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                AlertInjectorCard(
                    selectedSiteId = selectedSiteId,
                    fakeRepo = fakeRepo,
                    activeAlerts = activeReport?.alerts.orEmpty(),
                    onStatus = onStatus,
                )
            }

            // Right column: Live BMW-styled weather preview + current/daily editors.
            Column(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WeatherPreviewCard(report = activeReport, displayUnit = displayUnit)

                if (fakeRepo != null && activeReport != null) {
                    CurrentConditionsEditorCard(
                        report = activeReport,
                        onUpdate = { transform ->
                            fakeRepo.updateReport(selectedSiteId, transform)
                            onStatus("Updated current conditions for $selectedSiteId")
                        },
                    )
                    DailyForecastEditorCard(
                        report = activeReport,
                        onUpdate = { transform ->
                            fakeRepo.updateReport(selectedSiteId, transform)
                            onStatus("Updated daily forecast for $selectedSiteId")
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun WeatherPreviewCard(
        report: CityWeatherReport?,
        displayUnit: WeatherTemperatureUnit,
    ) {
        NestingCard {
            NestingCardHeader("Live HMI Weather Card Preview")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(BMW_CARD_BG)
                    .border(1.dp, BMW_BORDER, RoundedCornerShape(8.dp))
                    .padding(14.dp),
            ) {
                if (report == null) {
                    Text("No weather report loaded.", color = Color.White)
                } else {
                    val cc = report.current
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Alerts banner(s)
                        report.alerts.forEach { alert ->
                            val bg = when {
                                alert.type.equals("warning", ignoreCase = true) -> ALERT_WARNING_BG
                                alert.type.equals("watch", ignoreCase = true) -> ALERT_WATCH_BG
                                else -> ALERT_STATEMENT_BG
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(bg)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${alert.type.uppercase()}: ${alert.headline}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                WeatherIconGraphic(
                                    iconCode = cc?.iconCode,
                                    modifier = Modifier.size(64.dp),
                                )
                                Column {
                                    Text(
                                        text = "${report.city.name}${report.city.province?.let { ", $it" }.orEmpty()}",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                    )
                                    Text(
                                        text = cc?.conditionText?.ifBlank { EnvCanadaIconMapper.describe(cc.iconCode) } ?: "Unknown",
                                        color = Color(0xFFBBDEFB),
                                        fontSize = 14.sp,
                                    )
                                    val codeTag = cc?.iconCode?.let { "%02d".format(it) } ?: "--"
                                    val cacheTag = if (report.fromCache) "CACHED" else "FRESH"
                                    Text(
                                        text = "Site: ${report.city.siteId}  |  Icon: $codeTag  |  $cacheTag @ ${TIME_FMT.format(report.fetchedAt)}",
                                        color = Color(0xFF90CAF9),
                                        fontSize = 11.sp,
                                    )
                                }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = cc?.temperatureC?.let { displayUnit.format(it) } ?: "--",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 30.sp,
                                )
                                cc?.feelsLikeC?.let { feels ->
                                    Text(
                                        text = "Feels ${displayUnit.format(feels)}",
                                        color = Color(0xFFFFE082),
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }

                        // Detail metrics row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val windStr = buildString {
                                append(cc?.windDirection ?: "")
                                if (cc?.windKmh != null) {
                                    if (isNotEmpty()) append(" ")
                                    append("${cc.windKmh} km/h")
                                }
                                if (cc?.windGustKmh != null) append(" (G${cc.windGustKmh})")
                            }.ifBlank { "--" }
                            val humStr = cc?.humidityPercent?.let { "$it%" } ?: "--"
                            val presStr = cc?.pressureKpa?.let {
                                val t = cc.pressureTendency?.let { tend -> " $tend" }.orEmpty()
                                "%.1f kPa%s".format(it, t)
                            } ?: "--"
                            val visStr = cc?.visibilityKm?.let { "%.1f km".format(it) } ?: "--"

                            MetricPill("Wind", windStr)
                            MetricPill("Humidity", humStr)
                            MetricPill("Pressure", presStr)
                            MetricPill("Visibility", visStr)
                        }

                        // Forecast strip
                        if (report.dailyForecasts.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                report.dailyForecasts.take(4).forEach { period ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(BMW_TILE_BG)
                                            .padding(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = period.name,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        WeatherIconGraphic(iconCode = period.iconCode, modifier = Modifier.size(32.dp))
                                        val hl = if (period.isHigh) "H" else "L"
                                        val tStr = period.temperatureC?.let { displayUnit.format(it.toDouble()) } ?: "--"
                                        Text(
                                            text = "$hl $tStr",
                                            color = if (period.isHigh) Color(0xFFFFCA28) else Color(0xFF81D4FA),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                        )
                                        period.precipProbabilityPercent?.let { pop ->
                                            Text("PoP $pop%", color = Color(0xFF80DEEA), fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun MetricPill(label: String, value: String) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(BMW_TILE_BG)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(label, color = Color(0xFF90CAF9), fontSize = 10.sp)
            Text(value, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        }
    }

    @Composable
    private fun CurrentConditionsEditorCard(
        report: CityWeatherReport,
        onUpdate: ((CityWeatherReport) -> CityWeatherReport) -> Unit,
    ) {
        val cc = report.current ?: CurrentConditions()
        NestingCard {
            NestingCardHeader("Current Conditions Editor")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StepperControl(
                    label = "Temp (°C)",
                    valueText = "${cc.temperatureC?.roundToInt() ?: 0}°C",
                    onDecrement = {
                        onUpdate { r ->
                            val c = r.current ?: CurrentConditions()
                            r.copy(current = c.copy(temperatureC = (c.temperatureC ?: 0.0) - 1.0))
                        }
                    },
                    onIncrement = {
                        onUpdate { r ->
                            val c = r.current ?: CurrentConditions()
                            r.copy(current = c.copy(temperatureC = (c.temperatureC ?: 0.0) + 1.0))
                        }
                    },
                )
                StepperControl(
                    label = "Wind (km/h)",
                    valueText = "${cc.windKmh ?: 0}",
                    onDecrement = {
                        onUpdate { r ->
                            val c = r.current ?: CurrentConditions()
                            r.copy(current = c.copy(windKmh = ((c.windKmh ?: 0) - 5).coerceAtLeast(0)))
                        }
                    },
                    onIncrement = {
                        onUpdate { r ->
                            val c = r.current ?: CurrentConditions()
                            r.copy(current = c.copy(windKmh = (c.windKmh ?: 0) + 5))
                        }
                    },
                )
                StepperControl(
                    label = "Humidity (%)",
                    valueText = "${cc.humidityPercent ?: 50}%",
                    onDecrement = {
                        onUpdate { r ->
                            val c = r.current ?: CurrentConditions()
                            r.copy(current = c.copy(humidityPercent = ((c.humidityPercent ?: 50) - 5).coerceAtLeast(0)))
                        }
                    },
                    onIncrement = {
                        onUpdate { r ->
                            val c = r.current ?: CurrentConditions()
                            r.copy(current = c.copy(humidityPercent = ((c.humidityPercent ?: 50) + 5).coerceAtMost(100)))
                        }
                    },
                )
                StepperControl(
                    label = "EC Icon (00–48)",
                    valueText = "%02d".format(cc.iconCode ?: 0),
                    onDecrement = {
                        onUpdate { r ->
                            val c = r.current ?: CurrentConditions()
                            val next = ((c.iconCode ?: 0) + 48) % 49
                            r.copy(current = c.copy(iconCode = next, conditionText = EnvCanadaIconMapper.describe(next)))
                        }
                    },
                    onIncrement = {
                        onUpdate { r ->
                            val c = r.current ?: CurrentConditions()
                            val next = ((c.iconCode ?: 0) + 1) % 49
                            r.copy(current = c.copy(iconCode = next, conditionText = EnvCanadaIconMapper.describe(next)))
                        }
                    },
                )
            }
        }
    }

    @Composable
    private fun DailyForecastEditorCard(
        report: CityWeatherReport,
        onUpdate: ((CityWeatherReport) -> CityWeatherReport) -> Unit,
    ) {
        NestingCard {
            NestingCardHeader("Per-Day Forecast Editor")
            if (report.dailyForecasts.isEmpty()) {
                Text("No forecast periods in report.", fontSize = 12.sp, color = Color.Gray)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    report.dailyForecasts.take(4).forEachIndexed { idx, period ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFFF1F5F9))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(BMW_CARD_BG),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WeatherIconGraphic(iconCode = period.iconCode, modifier = Modifier.size(24.dp))
                                }
                                Text(
                                    text = "${period.name} (${if (period.isHigh) "High" else "Low"})",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.width(130.dp),
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StepperControl(
                                    label = "Temp",
                                    valueText = "${period.temperatureC ?: 0}°C",
                                    onDecrement = {
                                        onUpdate { r ->
                                            val updated = r.dailyForecasts.mapIndexed { i, p ->
                                                if (i == idx) p.copy(temperatureC = (p.temperatureC ?: 0) - 1) else p
                                            }
                                            r.copy(dailyForecasts = updated)
                                        }
                                    },
                                    onIncrement = {
                                        onUpdate { r ->
                                            val updated = r.dailyForecasts.mapIndexed { i, p ->
                                                if (i == idx) p.copy(temperatureC = (p.temperatureC ?: 0) + 1) else p
                                            }
                                            r.copy(dailyForecasts = updated)
                                        }
                                    },
                                )
                                StepperControl(
                                    label = "Icon",
                                    valueText = "%02d".format(period.iconCode ?: 0),
                                    onDecrement = {
                                        onUpdate { r ->
                                            val updated = r.dailyForecasts.mapIndexed { i, p ->
                                                if (i == idx) {
                                                    val next = ((p.iconCode ?: 0) + 48) % 49
                                                    p.copy(iconCode = next, summary = EnvCanadaIconMapper.describe(next))
                                                } else p
                                            }
                                            r.copy(dailyForecasts = updated)
                                        }
                                    },
                                    onIncrement = {
                                        onUpdate { r ->
                                            val updated = r.dailyForecasts.mapIndexed { i, p ->
                                                if (i == idx) {
                                                    val next = ((p.iconCode ?: 0) + 1) % 49
                                                    p.copy(iconCode = next, summary = EnvCanadaIconMapper.describe(next))
                                                } else p
                                            }
                                            r.copy(dailyForecasts = updated)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun AlertInjectorCard(
        selectedSiteId: String,
        fakeRepo: FakeWeatherRepository?,
        activeAlerts: List<WeatherAlert>,
        onStatus: (String) -> Unit,
    ) {
        var customHeadline by remember { mutableStateOf("Freezing Rain Warning in effect") }
        NestingCard {
            NestingCardHeader("Weather Alert Injector (Active: ${activeAlerts.size})")
            if (fakeRepo == null) {
                Text("Alert injection requires FakeWeatherRepository.", fontSize = 12.sp, color = Color.Gray)
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        colors = ButtonDefaults.buttonColors(backgroundColor = ALERT_WARNING_BG, contentColor = Color.White),
                        onClick = {
                            fakeRepo.updateReport(selectedSiteId) { r ->
                                r.copy(
                                    alerts = listOf(
                                        WeatherAlert(
                                            type = "warning",
                                            priority = "urgent",
                                            headline = "Winter Storm Warning in effect",
                                            description = "Heavy snow and reduced visibility expected.",
                                            issuedAt = Instant.now(),
                                        )
                                    )
                                )
                            }
                            onStatus("Injected Warning alert on $selectedSiteId")
                        },
                    ) { Text("Inject Warning", fontSize = 12.sp) }

                    Button(
                        colors = ButtonDefaults.buttonColors(backgroundColor = ALERT_WATCH_BG, contentColor = Color.White),
                        onClick = {
                            fakeRepo.updateReport(selectedSiteId) { r ->
                                r.copy(
                                    alerts = listOf(
                                        WeatherAlert(
                                            type = "watch",
                                            priority = "high",
                                            headline = "Severe Thunderstorm Watch in effect",
                                            description = "Conditions favourable for severe thunderstorms.",
                                            issuedAt = Instant.now(),
                                        )
                                    )
                                )
                            }
                            onStatus("Injected Watch alert on $selectedSiteId")
                        },
                    ) { Text("Inject Watch", fontSize = 12.sp) }

                    OutlinedButton(
                        onClick = {
                            fakeRepo.updateReport(selectedSiteId) { r -> r.copy(alerts = emptyList()) }
                            onStatus("Cleared alerts on $selectedSiteId")
                        },
                    ) { Text("Clear Alerts", fontSize = 12.sp) }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = customHeadline,
                        onValueChange = { customHeadline = it },
                        label = { Text("Custom Alert Headline") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = {
                        val text = customHeadline.trim()
                        if (text.isNotEmpty()) {
                            fakeRepo.updateReport(selectedSiteId) { r ->
                                r.copy(
                                    alerts = r.alerts + WeatherAlert(
                                        type = "statement",
                                        priority = "medium",
                                        headline = text,
                                        issuedAt = Instant.now(),
                                    )
                                )
                            }
                            onStatus("Added custom alert on $selectedSiteId")
                        }
                    }) { Text("Add") }
                }
            }
        }
    }

    @Composable
    private fun StepperControl(
        label: String,
        valueText: String,
        onDecrement: () -> Unit,
        onIncrement: () -> Unit,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 11.sp, color = Color.DarkGray)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(
                    onClick = onDecrement,
                    modifier = Modifier.size(width = 36.dp, height = 30.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) { Text("-") }
                Text(
                    text = valueText,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.width(42.dp),
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = onIncrement,
                    modifier = Modifier.size(width = 36.dp, height = 30.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) { Text("+") }
            }
        }
    }

    @Composable
    private fun IconGalleryTab(
        selectedSiteId: String,
        activeIconCode: Int?,
        fakeRepo: FakeWeatherRepository?,
        onPickIcon: (EnvCanadaIconMapper.IconDescriptor) -> Unit,
    ) {
        val codes = EnvCanadaIconMapper.ALL_CODES
        val columns = 7
        NestingCard {
            NestingCardHeader("Environment Canada Icon Gallery (00–48) — ${codes.size} codes")
            Text(
                text = if (fakeRepo != null) {
                    "Click any Environment Canada icon tile to apply it to $selectedSiteId."
                } else {
                    "Showing all 49 Environment Canada icon codes rendered against the dark BMW surface."
                },
                fontSize = 12.sp,
                color = Color.DarkGray,
            )
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                codes.chunked(columns).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowItems.forEach { desc ->
                            val isActive = desc.code == activeIconCode
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(BMW_CARD_BG)
                                    .border(
                                        width = if (isActive) 2.dp else 1.dp,
                                        color = if (isActive) Color(0xFFFFCA28) else BMW_BORDER,
                                        shape = RoundedCornerShape(6.dp),
                                    )
                                    .clickable { onPickIcon(desc) }
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = desc.formattedCode,
                                    color = if (isActive) Color(0xFFFFCA28) else Color(0xFF90CAF9),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                )
                                WeatherIconGraphic(
                                    iconCode = desc.code,
                                    modifier = Modifier.size(34.dp),
                                )
                                Text(
                                    text = desc.description,
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 12.sp,
                                )
                            }
                        }
                        repeat(columns - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
