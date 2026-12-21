package ca.stefanm.ibus.gui.apps.weather.impl.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import javax.inject.Inject

/**
 * Scrollable list of theme-native weather cards for every saved city in [MultiCityListRepo] (#173).
 * Clicking any city card opens its full forecast side pane (`Set as Favourite`, `Refresh City`,
 * hourly/daily forecast, and active alerts).
 */
@ScreenDoc(
    screenName = "MultiCityWeatherListScreen",
    description = "Scrollable list of weather cards for all saved Environment Canada cities (#173)",
    navigatesTo = [
        ScreenDoc.NavigateTo(WeatherSevenDayForecastScreen::class, linkDescription = "7-Day Forecast"),
        ScreenDoc.NavigateTo(MultiCityListEditorScreen::class, linkDescription = "Edit Cities"),
    ]
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class MultiCityWeatherListScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val multiCityListRepo: MultiCityListRepo,
    private val weatherRepository: WeatherRepository,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "MultiCityWeatherListScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = MultiCityWeatherListScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val cities by multiCityListRepo.cities.collectAsState()
        val defaultSiteId by multiCityListRepo.defaultCitySiteId.collectAsState()
        val reports by weatherRepository.reports.collectAsState()
        val scope = rememberCoroutineScope()
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val compact = machineType == MachineType.CARDPUTER_ZERO

        LaunchedEffect(cities) {
            if (cities.isNotEmpty()) {
                weatherRepository.refreshAll(cities.map { it.normalizedSiteId })
            }
        }

        val rows: List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit> =
            buildList {
                if (cities.isEmpty()) {
                    add(
                        TextMenuItem(
                            title = "No saved cities. Use Edit Cities to add one.",
                            isSelectable = false,
                            onClicked = {},
                        ).toDynamicLambda()
                    )
                } else {
                    cities.forEachIndexed { index, city ->
                        val report = reports[city.normalizedSiteId]
                        val isFav = city.normalizedSiteId == defaultSiteId
                        add { allocatedIndex, currentIndex ->
                            val theme = ThemeWrapper.ThemeHandle.current
                            Column(modifier = Modifier.fillMaxWidth()) {
                                WeatherCityCard(
                                    city = city,
                                    report = report,
                                    isFavourite = isFav,
                                    isSelected = allocatedIndex == currentIndex,
                                    compact = compact,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        openCityForecastSidePane(
                                            modalMenuService = modalMenuService,
                                            multiCityListRepo = multiCityListRepo,
                                            weatherRepository = weatherRepository,
                                            notificationHub = notificationHub,
                                            scope = scope,
                                            city = city,
                                            report = report,
                                            isFavourite = isFav,
                                            tag = TAG,
                                            navigationNodeTraverser = navigationNodeTraverser,
                                        )
                                    },
                                )
                                if (index < cities.lastIndex) {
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

                add(
                    TextMenuItem(
                        title = "Edit Cities...",
                        onClicked = {
                            navigationNodeTraverser.navigateToNode(MultiCityListEditorScreen::class.java)
                        },
                    ).toDynamicLambda()
                )
            }

        key(cities.map { it.normalizedSiteId }) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreenCustomViews(
                header = "All Weather Cities",
                prependGoBackEntry = true,
                items = rows,
            )
        }
    }
}
