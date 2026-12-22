package ca.stefanm.ibus.gui.apps.weather.impl.views

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.font.FontWeight
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.SavedWeatherCity
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.map.location.LocationRepository
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreenResult
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@ScreenDoc(
    screenName = "WeatherAppSettingsScreen",
    description = "Settings for the weather app: default forecast, add/delete/re-order cities, pick stations on map, and manual weather refresh (#173, #213)",
    navigatesTo = [
        ScreenDoc.NavigateTo(MultiCityListEditorScreen::class, linkDescription = "Re-order Multi-City List"),
        ScreenDoc.NavigateTo(MapScreen::class, linkDescription = "Pick city on Map"),
    ]
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class WeatherAppSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val multiCityListRepo: MultiCityListRepo,
    private val weatherRepository: WeatherRepository,
    private val locationRepository: LocationRepository,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "WeatherAppSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = WeatherAppSettingsScreen::class.java

    @Volatile
    private var pendingMapPickAction: WeatherMapPickAction? = null

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = { incoming ->
        val cities by multiCityListRepo.cities.collectAsState()
        val defaultSiteId by multiCityListRepo.defaultCitySiteId.collectAsState()
        val followGps by multiCityListRepo.followGpsDefault.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(incoming) {
            if (incoming?.resultFrom == MapScreen::class.java) {
                val action = pendingMapPickAction ?: WeatherMapPickAction.ADD_CITY
                pendingMapPickAction = null
                val point = (incoming.result as? MapScreenResult.PointSelectedResult)?.point
                if (point != null) {
                    WeatherMapPickerHelper.applyMapPickedLocation(
                        location = point,
                        action = action,
                        weatherRepository = weatherRepository,
                        multiCityListRepo = multiCityListRepo,
                        notificationHub = notificationHub,
                    )
                }
            }
        }

        val defaultCityLabel = when {
            followGps -> "Follow GPS"
            else -> cities.firstOrNull { it.normalizedSiteId == defaultSiteId }?.displayName ?: "None"
        }

        val context = SmoothScroll.MenuWindowSmoothScrollContext(TAG)
        context.OneColumnSmoothScreen(
            header = "Weather App Settings",
            items = listOf(
                "Select Default Forecast ($defaultCityLabel)" to {
                    openSelectDefaultForecastPane(cities, defaultSiteId, followGps, scope)
                },
                "Add to Multi-City List" to {
                    openAddCityOptionsPane(scope)
                },
                "Delete from Multi-City List" to {
                    openDeleteCityListPane(cities)
                },
                "Re-order Multi-City List" to {
                    navigationNodeTraverser.navigateToNode(MultiCityListEditorScreen::class.java)
                },
                "Fetch fresh weather" to {
                    scope.launch {
                        val ids = cities.map { it.normalizedSiteId }
                        if (ids.isEmpty()) {
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.ALERT_CIRCLE,
                                    "No saved weather cities",
                                )
                            )
                            return@launch
                        }
                        weatherRepository.refreshAll(ids, forceNetwork = true).fold(
                            onSuccess = {
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.NONE,
                                        "Weather refreshed",
                                        "Updated ${ids.size} ${if (ids.size == 1) "city" else "cities"}",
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
            ),
        )
    }

    private fun openSelectDefaultForecastPane(
        cities: List<SavedWeatherCity>,
        defaultSiteId: String?,
        followGps: Boolean,
        scope: CoroutineScope,
    ) {
        val buttons: List<MenuItem> = buildList {
            add(
                TextMenuItem(
                    title = if (followGps) "★ Follow GPS location" else "Follow GPS location",
                    onClicked = {
                        multiCityListRepo.setFollowGpsDefault(true)
                        modalMenuService.closeSidePaneOverlay(true)
                        notificationHub.postNotificationBackground(
                            Notification(
                                Notification.NotificationImage.NONE,
                                "Default forecast: Follow GPS",
                            )
                        )
                    },
                )
            )
            add(
                TextMenuItem(
                    title = "Pick on Map...",
                    onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        WeatherMapPickerHelper.launchWeatherCityMapPicker(
                            scope = scope,
                            weatherRepository = weatherRepository,
                            multiCityListRepo = multiCityListRepo,
                            gpsPosition = locationRepository.getPositionStateFlow().value,
                            navigationNodeTraverser = navigationNodeTraverser,
                            notificationHub = notificationHub,
                            onLaunched = { pendingMapPickAction = WeatherMapPickAction.SET_DEFAULT },
                        )
                    },
                )
            )
            cities.forEach { city ->
                val selected = !followGps && city.normalizedSiteId == defaultSiteId
                add(
                    TextMenuItem(
                        title = if (selected) "★ ${city.displayName} (${city.normalizedSiteId.uppercase()})"
                        else "${city.displayName} (${city.normalizedSiteId.uppercase()})",
                        onClicked = {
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
                )
            }
        }

        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Default Forecast",
                tag = "$TAG:DefaultForecast",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("Choose favourite city for Home screen", FontWeight.Bold) },
                buttons = buttons,
            )
        }
    }

    private fun openAddCityOptionsPane(scope: CoroutineScope) {
        val gpsPos = locationRepository.getPositionStateFlow().value
        val buttons: List<MenuItem> = listOf(
            TextMenuItem(
                title = "Search by city name...",
                onClicked = {
                    modalMenuService.closeSidePaneOverlay(true)
                    openSearchAndAddCityKeyboard(
                        modalMenuService = modalMenuService,
                        weatherRepository = weatherRepository,
                        multiCityListRepo = multiCityListRepo,
                        notificationHub = notificationHub,
                        scope = scope,
                        tag = TAG,
                    )
                },
            ),
            TextMenuItem(
                title = "Pick on Map...",
                onClicked = {
                    modalMenuService.closeSidePaneOverlay(true)
                    WeatherMapPickerHelper.launchWeatherCityMapPicker(
                        scope = scope,
                        weatherRepository = weatherRepository,
                        multiCityListRepo = multiCityListRepo,
                        gpsPosition = locationRepository.getPositionStateFlow().value,
                        navigationNodeTraverser = navigationNodeTraverser,
                        notificationHub = notificationHub,
                        onLaunched = { pendingMapPickAction = WeatherMapPickAction.ADD_CITY },
                    )
                },
            ),
            TextMenuItem(
                title = if (gpsPos != null) "Add nearest to GPS" else "Add nearest to GPS (no fix)",
                onClicked = {
                    modalMenuService.closeSidePaneOverlay(true)
                    val pos = locationRepository.getPositionStateFlow().value
                    if (pos == null) {
                        notificationHub.postNotificationBackground(
                            Notification(
                                Notification.NotificationImage.ALERT_CIRCLE,
                                "No GPS fix available",
                            )
                        )
                        return@TextMenuItem
                    }
                    scope.launch {
                        weatherRepository.findNearestCity(pos.latitude, pos.longitude).fold(
                            onSuccess = { nearest ->
                                if (nearest == null) {
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.ALERT_CIRCLE,
                                            "No nearby weather station found",
                                        )
                                    )
                                    return@fold
                                }
                                val saved = SavedWeatherCity.fromWeatherCity(nearest)
                                val added = multiCityListRepo.addCity(saved)
                                if (added) {
                                    weatherRepository.refreshCity(saved.normalizedSiteId)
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
                            onFailure = { err ->
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.ALERT_TRIANGLE,
                                        "Nearest city lookup failed",
                                        err.message ?: "Error",
                                    )
                                )
                            },
                        )
                    }
                },
            ),
        )

        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Add Weather City",
                tag = "$TAG:AddCity",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("Add an Environment Canada station", FontWeight.Bold) },
                buttons = buttons,
            )
        }
    }

    private fun openDeleteCityListPane(cities: List<SavedWeatherCity>) {
        val buttons: List<MenuItem> = if (cities.isEmpty()) {
            listOf(TextMenuItem(title = "No saved cities to remove", isSelectable = false, onClicked = {}))
        } else {
            cities.map { city ->
                TextMenuItem(
                    title = "${city.displayName} (${city.normalizedSiteId.uppercase()})",
                    onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        openConfirmDeletePane(city)
                    },
                )
            }
        }

        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Delete Weather City",
                tag = "$TAG:DeleteCity",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("Select a city to remove", FontWeight.Bold) },
                buttons = buttons,
            )
        }
    }

    private fun openConfirmDeletePane(city: SavedWeatherCity) {
        // Cancel-default confirmation side pane: "Go Back" / "Cancel" is focused first.
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Confirm Delete",
                tag = "$TAG:ConfirmDelete",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    InfoLabel("Remove ${city.displayName}?", FontWeight.Bold)
                    InfoLabel(city.cityDetail())
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Cancel",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    ),
                    TextMenuItem(
                        title = "Remove ${city.displayName}",
                        onClicked = {
                            multiCityListRepo.removeCity(city.normalizedSiteId)
                            modalMenuService.closeSidePaneOverlay(true)
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.NONE,
                                    "Removed ${city.displayName}",
                                )
                            )
                        },
                    ),
                ),
            )
        }
    }
}
