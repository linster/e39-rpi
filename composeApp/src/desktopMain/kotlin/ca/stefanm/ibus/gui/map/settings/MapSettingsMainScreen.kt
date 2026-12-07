package ca.stefanm.ibus.gui.map.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.MapScreenDocPartition
import ca.stefanm.ibus.gui.map.settings.MapCenterSettingsScreen
import ca.stefanm.ibus.gui.map.settings.MapTileDownloaderScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "MapSettingsMainScreen",
    description = "Main settings menu for map tiles, GPS, backend, default center, and guidance instructions",
    navigatesTo = [
        ScreenDoc.NavigateTo(MapTileSourceScreen::class, linkDescription = "Map Tile Source"),
        ScreenDoc.NavigateTo(MapTileDownloaderScreen::class, linkDescription = "Download Map Tiles"),
        ScreenDoc.NavigateTo(MapCenterSettingsScreen::class, linkDescription = "Set Default Center"),
        ScreenDoc.NavigateTo(MapFollowGpsSettingsScreen::class, linkDescription = "Follow GPS"),
        ScreenDoc.NavigateTo(GpsSettingsScreen::class, linkDescription = "GPS"),
        ScreenDoc.NavigateTo(MapsBackendSettingsScreen::class, linkDescription = "Maps Backend"),
        ScreenDoc.NavigateTo(GuidanceInstructionSettingsScreen::class, linkDescription = "Guidance Instructions"),
    ]
)
@ScreenDoc.AllowsGoBack
@MapScreenDocPartition
@AutoDiscover
class MapSettingsMainScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "MapSettingsMainScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = MapSettingsMainScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {

        val context = SmoothScroll.MenuWindowSmoothScrollContext()

        with(context) {
            OneColumnSmoothScreen(
                header = "Map Settings",
                prependGoBackEntry = true,
                items = listOf(
                    "Map Tile Source" to { navigateToNode(MapTileSourceScreen::class.java) },
                    "Download Map Tiles" to { navigateToNode(MapTileDownloaderScreen::class.java) },
                    "Set Default Center" to { navigateToNode(MapCenterSettingsScreen::class.java) },
                    "Follow GPS" to { navigateToNode(MapFollowGpsSettingsScreen::class.java) },
                    "GPS" to { navigateToNode(GpsSettingsScreen::class.java) },
                    "Maps Backend" to { navigateToNode(MapsBackendSettingsScreen::class.java) },
                    "Guidance Instructions" to { navigateToNode(GuidanceInstructionSettingsScreen::class.java) }
                )
            )
        }
    }
}