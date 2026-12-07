package ca.stefanm.ibus.gui.networkSetup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.gui.networkSetup.debug.ui.DummyConnectionListScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.ActivateConnectionScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetDevicesUseCaseDebugScreen
import ca.stefanm.ibus.gui.networkSetup.debug.ui.NetworkManagerDebugLaunchpad
import ca.stefanm.ibus.gui.networkSetup.ui.SetHostnameScreen
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.EditConnectionScreen
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.NetworkScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject

@ScreenDoc(
    screenName = "NetworkSetupMenu",
    description = "The root menu for the network-manager based setup",
    navigatesTo = [
        ScreenDoc.NavigateTo(EditConnectionScreen::class, linkDescription = "Edit a connection"),
        ScreenDoc.NavigateTo(ActivateConnectionScreen::class, linkDescription = "Activate a connection"),
        ScreenDoc.NavigateTo(SetHostnameScreen::class, linkDescription = "Set system hostname"),
        ScreenDoc.NavigateTo(NetworkManagerDebugLaunchpad::class, linkDescription = "Debug"),
    ]
)
@ScreenDoc.AllowsGoRoot
@NetworkScreenDocPartition
@AutoDiscover
class NetworkSetupMenu @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val logger: Logger
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = NetworkSetupMenu::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = {
        Column(Modifier.fillMaxSize()) {
            BmwSingleLineHeader("Network Setup (Network Manager)")

            FullScreenMenu.TwoColumnFillFromCorners(
                nw = listOf(

                ),
                ne = listOf(
                    TextMenuItem(
                        "Edit a connection",
                        onClicked = {
                            navigationNodeTraverser.navigateToNode(EditConnectionScreen::class.java)
                        }
                    ),
                    TextMenuItem(
                        "Activate a connection",
                        onClicked = {
                            navigationNodeTraverser.navigateToNode(ActivateConnectionScreen::class.java)
                        }
                    ),
                    TextMenuItem(
                        "Set system hostname",
                        onClicked = { navigationNodeTraverser.navigateToNode(SetHostnameScreen::class.java)}
                    )
                    ),
                sw = listOf(
                    TextMenuItem(
                        "Go Back",
                        onClicked = {
                            navigationNodeTraverser.navigateToRoot()
                        }
                    )
                ),
                se = listOf(
                    TextMenuItem(
                        "Debug Launchpad",
                        onClicked = {
                            navigationNodeTraverser.navigateToNode(NetworkManagerDebugLaunchpad::class.java)
                        }
                    ),
                )
            )

        }
    }
}