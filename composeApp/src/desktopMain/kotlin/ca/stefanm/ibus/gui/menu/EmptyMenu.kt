package ca.stefanm.ibus.gui.menu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.gui.docs.MainMenusScreenDocPartition
import ca.stefanm.ibus.gui.map.poi.CreateOrEditPoiScreen
import ca.stefanm.ibus.gui.map.poi.PoiManagerScreen
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiKeyboard
import ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiRoot
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeLaunchMode
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeSession
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeWelcomeScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationModule
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import javax.inject.Inject

//This is an empty menu that depends on a knob scroll listener so
//that the root menu that needs one works well.
@ScreenDoc(
    screenName = "EmptyMenu",
    description = "The GUI entrypoint. Launches OOBE on first boot, then goes to BMWMainMenu",
    navigatesTo = [
        ScreenDoc.NavigateTo(OobeWelcomeScreen::class, linkDescription = "First-boot OOBE"),
        ScreenDoc.NavigateTo(BMWMainMenu::class, linkDescription = "Auto-redirect on launch"),
    ]
)
@MainMenusScreenDocPartition
@AutoDiscover
class EmptyMenu @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = EmptyMenu::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        FullScreenMenu.TwoColumnFillFromTop(
            leftItems = listOf(MenuItem.SPACER, MenuItem.SPACER),
            rightItems = listOf(MenuItem.SPACER, MenuItem.SPACER)
        )

        LaunchedEffect(true) {
            if (!configurationStorage.config[E39Config.OobeConfig.completed]) {
                OobeWelcomeScreen.open(navigationNodeTraverser, OobeSession(OobeLaunchMode.FIRST_BOOT))
            } else {
                navigationNodeTraverser.navigateToNode(BMWMainMenu::class.java)
            }
        }
    }
}