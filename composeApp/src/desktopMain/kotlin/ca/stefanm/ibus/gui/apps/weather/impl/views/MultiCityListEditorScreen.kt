package ca.stefanm.ibus.gui.apps.weather.impl.views

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ReorderableListItemLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ReorderableListScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "MultiCityListEditorScreen",
    description = "Weather app persistent reorderable multi-city list editor (#172, #173)"
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class MultiCityListEditorScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val multiCityListRepo: MultiCityListRepo,
    private val weatherRepository: WeatherRepository,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
) : NavigationNode<MultiCityListEditorScreen.Result> {

    companion object {
        const val TAG = "MultiCityListEditorScreen"
    }

    interface CityItem {
        /** For example: "Ottawa" or "Kanata" */
        fun cityDisplayName(): String

        /** For example: "Environment Canada: ON-118" */
        fun cityDetail(): String
    }

    /** Output parameters from the screen */
    sealed interface Result {
        object NoChangesRequested : Result
        object NewOrderRequested : Result
        object InsertionRequested : Result
    }

    override val thisClass: Class<out NavigationNode<Result>>
        get() = MultiCityListEditorScreen::class.java

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = {
        val context = SmoothScroll.MenuWindowSmoothScrollContext(TAG)
        val cities by multiCityListRepo.cities.collectAsState()
        val defaultSiteId by multiCityListRepo.defaultCitySiteId.collectAsState()
        val scope = rememberCoroutineScope()

        ReorderableListScreen(
            header = "Re-order Weather Cities",
            smoothScrollContext = context,
            inputItems = cities,
            onNewlyOrderedInputItems = { reordered ->
                multiCityListRepo.reorderCities(reordered)
            },
            inputItemViewFactory = { item ->
                val isFav = item.normalizedSiteId == defaultSiteId
                ReorderableListItemLabel(
                    title = if (isFav) "★ ${item.cityDisplayName()}" else item.cityDisplayName(),
                    subtitle = item.cityDetail(),
                )
            },
            onBackSelected = { changesMade ->
                val result = if (changesMade) Result.NewOrderRequested else Result.NoChangesRequested
                navigationNodeTraverser.setResultAndGoBack(MultiCityListEditorScreen::class.java, result)
            },
            newItemOptionProvider = {
                TextMenuItem("Add city...", onClicked = {
                    openSearchAndAddCityKeyboard(
                        modalMenuService = modalMenuService,
                        weatherRepository = weatherRepository,
                        multiCityListRepo = multiCityListRepo,
                        notificationHub = notificationHub,
                        scope = scope,
                        tag = TAG,
                    )
                })
            },
        )
    }
}
