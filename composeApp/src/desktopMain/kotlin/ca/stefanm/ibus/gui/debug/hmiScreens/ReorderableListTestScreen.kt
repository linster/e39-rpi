package ca.stefanm.ibus.gui.debug.hmiScreens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.DebugScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ReorderableListItemLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ReorderableListScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "ReorderableListTestScreen",
    description = "Standalone debug screen exercising ReorderableListScreen with scrollable sample items (#172)",
    navigatesTo = []
)
@ScreenDoc.AllowsGoBack
@DebugScreenDocPartition
@AutoDiscover
class ReorderableListTestScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ReorderableListTestScreen"
        val INITIAL_ITEMS = listOf(
            "Alpha",
            "Bravo",
            "Charlie",
            "Delta",
            "Echo",
            "Foxtrot",
            "Golf",
            "Hotel",
        )
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ReorderableListTestScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val context = SmoothScroll.MenuWindowSmoothScrollContext(TAG)
        var sampleItems by remember { mutableStateOf(INITIAL_ITEMS) }
        var nextCustomNumber by remember { mutableStateOf(1) }

        ReorderableListScreen(
            header = "Reorderable List Test",
            smoothScrollContext = context,
            inputItems = sampleItems,
            inputItemViewFactory = { item -> ReorderableListItemLabel(title = item) },
            onNewlyOrderedInputItems = { reordered -> sampleItems = reordered },
            onBackSelected = { navigationNodeTraverser.goBack() },
            newItemOptionProvider = {
                TextMenuItem("Add sample item...", onClicked = {
                    sampleItems = sampleItems + "Custom $nextCustomNumber"
                    nextCustomNumber += 1
                })
            },
        )
    }
}
