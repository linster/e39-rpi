package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.networkSetup.activateConnection.dbus.GetConnectionListUseCase
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.ActivateConnectionScreen
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.catch
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobeWifiScreen",
    description = "Out-of-Box Experience (OOBE): Optional Wi-Fi connection setup step (#194)",
    navigatesTo = [
        ScreenDoc.NavigateTo(ActivateConnectionScreen::class, linkDescription = "Configure Wi-Fi"),
        ScreenDoc.NavigateTo(OobeTimezoneScreen::class, linkDescription = "Continue / Skip"),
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
class OobeWifiScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val getConnectionListUseCase: GetConnectionListUseCase,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobeWifiScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobeWifiScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)

        var nmAvailable by remember { mutableStateOf(true) }
        val connectionItems by remember {
            getConnectionListUseCase.getConnectionItems().catch { err ->
                logger.w(TAG, "Unable to read NetworkManager connections during OOBE: ${err.message}")
                nmAvailable = false
                emit(emptyList())
            }
        }.collectAsState(emptyList())

        val statusLine = OobeFlow.formatWifiStatus(connectionItems, nmAvailable)

        fun goNext() {
            navigationNodeTraverser.navigateToNodeWithParameters(OobeFlow.nextAfterWifi(), session)
        }

        val items: List<MenuItem> = listOf(
            TextMenuItem(title = statusLine, isSelectable = false, onClicked = {}),
            TextMenuItem(
                title = "Configure Wi-Fi...",
                onClicked = {
                    // Navigate straight to ActivateConnectionScreen (not NetworkSetupMenu, whose
                    // "Go Back" calls navigateToRoot() and would exit the OOBE wizard).
                    navigationNodeTraverser.navigateToNode(ActivateConnectionScreen::class.java)
                }
            ),
            TextMenuItem(title = "Continue", onClicked = { goNext() }),
            TextMenuItem(title = "Skip", onClicked = { goNext() }),
            TextMenuItem(title = "Back", onClicked = { navigationNodeTraverser.goBack() }),
        )

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Wi-Fi Setup",
            prependGoBackEntry = false,
            items = items,
        )
    }
}
