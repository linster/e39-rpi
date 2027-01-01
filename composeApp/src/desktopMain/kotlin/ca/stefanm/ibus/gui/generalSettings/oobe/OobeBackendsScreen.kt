package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobeBackendsScreen",
    description = "Out-of-Box Experience (OOBE) Screen 2: CardputerZero selectable PIM & Maps backends (#192)",
    navigatesTo = [
        ScreenDoc.NavigateTo(OobeWifiScreen::class, linkDescription = "Next (Wi-Fi setup)"),
    ]
)
@ScreenDoc.OptionalParameters(
    parameterType = OobeSession::class,
    reason = "Carries active OOBE wizard session state across steps; defaults to a fresh FIRST_BOOT session",
)
@ScreenDoc.AllowsGoBack
@SettingsScreenDocPartition
@OobeScreenDocPartition
@AutoDiscover
class OobeBackendsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobeBackendsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobeBackendsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]

        val items: List<MenuItem> = listOf(
            TextMenuItem(
                title = "This device has PIM (Calendar, Mail, Contacts) and Maps backends.",
                isSelectable = false,
                onClicked = {},
            ),
            TextMenuItem(
                title = "To save memory, only one runs at a time.",
                isSelectable = false,
                onClicked = {},
            ),
            TextMenuItem(
                title = "They switch automatically, or in Settings -> PIM & Maps Backends.",
                isSelectable = false,
                onClicked = {},
            ),
            TextMenuItem(
                title = "Next",
                onClicked = {
                    val next = OobeFlow.nextAfterBackends(machineType)
                    navigationNodeTraverser.navigateToNodeWithParameters(next, session)
                }
            ),
            TextMenuItem(
                title = "Back",
                onClicked = { navigationNodeTraverser.goBack() }
            ),
        )

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "PIM & Maps Backends",
            prependGoBackEntry = false,
            items = items,
        )
    }
}
