package ca.stefanm.ibus.gui.chat.screens.setup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@ScreenDoc(
    screenName = "ChatSetupMenuRoot",
    description = "The main menu for the matrix chat client settings",
    navigatesTo = [
        ScreenDoc.NavigateTo(MatrixAccountsScreen::class, linkDescription = "Accounts"),
        ScreenDoc.NavigateTo(LoginScreen::class, linkDescription = "Add Server / Account"),
        ScreenDoc.NavigateTo(NotificationPreferencesScreen::class, linkDescription = "Notifications"),
        ScreenDoc.NavigateTo(VerificationSetupScreen::class, linkDescription = "Verification"),
    ]
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("serviceControl")
@MatrixChatScreenDocPartition
@AutoDiscover
class ChatSetupMenuRoot @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val matrixService: MatrixService,
    private val notificationHub: NotificationHub,
    private val modalMenuService: ModalMenuService
) : NavigationNode<Nothing> {
    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ChatSetupMenuRoot::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val accounts by matrixService.accounts.collectAsState()
        val scope = rememberCoroutineScope()
        val accountsLabel = if (accounts.isEmpty()) "Accounts..." else "Accounts (${accounts.size})..."

        Column(modifier = Modifier.fillMaxSize()) {
            BmwSingleLineHeader("Matrix Chat Settings")

            FullScreenMenu.OneColumn(listOf(
                TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() }),
                TextMenuItem(accountsLabel, onClicked = {
                    navigationNodeTraverser.navigateToNode(MatrixAccountsScreen::class.java)
                }),
                TextMenuItem("Add Server / Account...", onClicked = {
                    LoginScreen.openAddAccount(navigationNodeTraverser)
                }),
                TextMenuItem("Matrix Service", onClicked = {
                    showServiceSidePane(scope)
                }),
                TextMenuItem("Notifications", onClicked = {
                    navigationNodeTraverser.navigateToNode(NotificationPreferencesScreen::class.java)
                }),
                TextMenuItem("Verification", onClicked = {
                    if (accounts.size > 1) {
                        navigationNodeTraverser.navigateToNode(MatrixAccountsScreen::class.java)
                    } else {
                        val primary = matrixService.primaryAccountId()
                        if (primary != null) {
                            VerificationSetupScreen.openForAccount(navigationNodeTraverser, primary)
                        } else {
                            navigationNodeTraverser.navigateToNode(VerificationSetupScreen::class.java)
                        }
                    }
                }),
            ))
        }
    }

    @ScreenDoc.SubScreen(
        screenName = "serviceControl",
        paneDescription = "Side pane to start/stop all Matrix accounts or logout all"
    )
    private fun showServiceSidePane(scope: CoroutineScope) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Matrix Service (All)",
                @Composable {
                    InfoLabel("Start or stop all configured Matrix accounts.")
                    InfoLabel("Use Accounts... for per-server controls.")
                },
                listOf(
                    TextMenuItem("Start All", onClicked = {
                        matrixService.start()
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                    TextMenuItem("Stop All", onClicked = {
                        matrixService.stop()
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                    TextMenuItem("Logout All", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            matrixService.logout()
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.MESSAGE_CIRCLE,
                                    "Matrix Service",
                                    "Logged out of all accounts",
                                )
                            )
                        }
                    }),
                    TextMenuItem("Go Back", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                )
            )
        }
    }
}
