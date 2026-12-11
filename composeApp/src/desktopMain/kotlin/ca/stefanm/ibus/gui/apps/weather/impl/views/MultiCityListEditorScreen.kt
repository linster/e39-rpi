package ca.stefanm.ibus.gui.apps.weather.impl.views

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ReorderableListItemLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ReorderableListScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "MultiCityListEditorScreen",
    description = "Weather app multi-city list reorder screen"
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class MultiCityListEditorScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val multiCityListRepo: MultiCityListRepo,
) : NavigationNode<MultiCityListEditorScreen.Result> {

    companion object {
        const val TAG = "MultiCityListEditorScreen"
    }

    interface CityItem {
        /** For example: "Ottawa" or "Kanata" */
        fun cityDisplayName(): String

        /** For example: (Environment Canada: ON-118) */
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
        val cities by multiCityListRepo.getMultiCityList().collectAsState()

        ReorderableListScreen(
            header = "Re-order Weather Cities",
            smoothScrollContext = context,
            inputItems = cities,
            onNewlyOrderedInputItems = { reordered ->
                multiCityListRepo.updateCityList(reordered)
            },
            inputItemViewFactory = { item ->
                ReorderableListItemLabel(
                    title = item.cityDisplayName(),
                    subtitle = item.cityDetail(),
                )
            },
            onBackSelected = { changesMade ->
                val result = if (changesMade) Result.NewOrderRequested else Result.NoChangesRequested
                navigationNodeTraverser.setResultAndGoBack(MultiCityListEditorScreen::class.java, result)
            },
            newItemOptionProvider = {
                TextMenuItem("Add city...", onClicked = {
                    navigationNodeTraverser.setResultAndGoBack(
                        MultiCityListEditorScreen::class.java,
                        Result.InsertionRequested,
                    )
                })
            },
        )
    }
}
