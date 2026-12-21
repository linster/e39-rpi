package ca.stefanm.ibus.gui.apps.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.views.HomeThreeDayStrip
import ca.stefanm.ibus.gui.apps.weather.impl.views.MultiCityListEditorScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.MultiCityWeatherListScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherAppSettingsScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherCardFormatting
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherCityCard
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherSevenDayForecastScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.openCityForecastSidePane
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.map.location.LocationRepository
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject

/**
 * Weather App home screen showing a clickable theme-native card for the favourite city,
 * a dense 3-day outlook strip, and a 2-column HMI action menu linking to
 * [MultiCityWeatherListScreen], [MultiCityListEditorScreen], and [WeatherAppSettingsScreen] (#173).
 */
@ScreenDoc(
    screenName = "WeatherAppHomeScreen",
    description = "Home screen for the weather app showing the favourite city card, 3-day outlook, and links to city list, editor, and settings (#173)",
    navigatesTo = [
        ScreenDoc.NavigateTo(WeatherSevenDayForecastScreen::class, linkDescription = "7-Day Forecast"),
        ScreenDoc.NavigateTo(MultiCityWeatherListScreen::class, linkDescription = "All Cities"),
        ScreenDoc.NavigateTo(MultiCityListEditorScreen::class, linkDescription = "Edit Cities"),
        ScreenDoc.NavigateTo(WeatherAppSettingsScreen::class, linkDescription = "Settings"),
    ]
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class WeatherAppHomeScreen @Inject constructor(
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val multiCityListRepo: MultiCityListRepo,
    private val weatherRepository: WeatherRepository,
    private val locationRepository: LocationRepository,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "WeatherAppHomeScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = WeatherAppHomeScreen::class.java

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = {
        val cities by multiCityListRepo.cities.collectAsState()
        val defaultSiteId by multiCityListRepo.defaultCitySiteId.collectAsState()
        val followGps by multiCityListRepo.followGpsDefault.collectAsState()
        val gpsPosition by locationRepository.getPositionStateFlow().collectAsState()
        val reports by weatherRepository.reports.collectAsState()
        val lastSyncError by weatherRepository.lastSyncError.collectAsState()

        val scope = rememberCoroutineScope()
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val compact = machineType == MachineType.CARDPUTER_ZERO
        val theme = ThemeWrapper.ThemeHandle.current

        var nearestGpsCity by remember { mutableStateOf<WeatherCity?>(null) }

        LaunchedEffect(followGps, gpsPosition) {
            if (followGps && gpsPosition != null) {
                nearestGpsCity = weatherRepository.findNearestCity(
                    gpsPosition!!.latitude,
                    gpsPosition!!.longitude,
                ).getOrNull()
            } else if (!followGps) {
                nearestGpsCity = null
            }
        }

        val favouriteCity = multiCityListRepo.effectiveFavouriteCity(nearestGpsCity)
        val isGpsResolved = followGps && nearestGpsCity != null
        val favouriteReport = favouriteCity?.let { reports[it.normalizedSiteId] }

        LaunchedEffect(cities, favouriteCity?.normalizedSiteId) {
            val ids = buildList {
                favouriteCity?.let { add(it.normalizedSiteId) }
                cities.forEach { add(it.normalizedSiteId) }
            }.distinct()
            if (ids.isNotEmpty()) {
                weatherRepository.refreshAll(ids)
            }
        }

        val knobState = setupListener(
            knobListenerService = MenuWindowKnobListener.current,
            logger = logger,
            tag = TAG,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.colors.menuBackground),
        ) {
            BmwSingleLineHeader("Weather")

            // Optional 1-line alert or sync-error status banner (matching MusicPlayerScreen)
            val topAlert = favouriteReport?.alerts?.firstOrNull()
            when {
                topAlert != null -> {
                    val isWarning = WeatherCardFormatting.isWarningAlert(topAlert)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isWarning) theme.statusChipColors.criticalBg
                                else theme.statusChipColors.warningBg
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "! ${topAlert.headline.uppercase()}",
                            color = if (isWarning) theme.statusChipColors.criticalFg
                            else theme.statusChipColors.warningFg,
                            fontSize = theme.smallItem.fontSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                lastSyncError != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(theme.colors.sideMenuBorder)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "Weather sync: $lastSyncError",
                            color = theme.colors.textMenuColorAccent,
                            fontSize = theme.smallItem.fontSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Favourite City Card + 3-Day Mini Forecast Strip
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
            ) {
                if (favouriteCity != null) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        WeatherCityCard(
                            city = favouriteCity,
                            report = favouriteReport,
                            isFavourite = true,
                            isGpsResolved = isGpsResolved,
                            isSelected = allocatedIndex == currentIndex,
                            compact = compact,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                openCityForecastSidePane(
                                    modalMenuService = modalMenuService,
                                    multiCityListRepo = multiCityListRepo,
                                    weatherRepository = weatherRepository,
                                    notificationHub = notificationHub,
                                    scope = scope,
                                    city = favouriteCity,
                                    report = favouriteReport,
                                    isFavourite = favouriteCity.normalizedSiteId == defaultSiteId && !isGpsResolved,
                                    tag = TAG,
                                    navigationNodeTraverser = navigationNodeTraverser,
                                )
                            },
                        )
                    }
                    HomeThreeDayStrip(
                        report = favouriteReport,
                        compact = compact,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "No cities saved. Select Edit Cities or Settings to add one.",
                            color = theme.colors.textMenuColorAccent,
                            fontSize = theme.smallItem.fontSize,
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f, fill = false))
            }

            // Bottom 2-column HMI action menu on shared knobState
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(0.5f)) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            label = "Go Back",
                            chipOrientation = ItemChipOrientation.W,
                            isSelected = allocatedIndex == currentIndex,
                            isSmallSize = compact,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                navigationNodeTraverser.goBack()
                            },
                        )
                    }
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            label = "All Cities (${cities.size})",
                            chipOrientation = ItemChipOrientation.W,
                            isSelected = allocatedIndex == currentIndex,
                            isSmallSize = compact,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                navigationNodeTraverser.navigateToNode(MultiCityWeatherListScreen::class.java)
                            },
                        )
                    }
                }
                Column(modifier = Modifier.weight(0.5f)) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            label = "Edit Cities",
                            chipOrientation = ItemChipOrientation.E,
                            isSelected = allocatedIndex == currentIndex,
                            isSmallSize = compact,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                navigationNodeTraverser.navigateToNode(MultiCityListEditorScreen::class.java)
                            },
                        )
                    }
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            label = "Settings",
                            chipOrientation = ItemChipOrientation.E,
                            isSelected = allocatedIndex == currentIndex,
                            isSmallSize = compact,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                navigationNodeTraverser.navigateToNode(WeatherAppSettingsScreen::class.java)
                            },
                        )
                    }
                }
            }
        }
    }
}
