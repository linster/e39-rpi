package ca.stefanm.ibus.gui.chat.screens.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.service.MatrixAccountFormatting
import ca.stefanm.ibus.gui.chat.service.MatrixAccountSummary
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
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

/**
 * Multi-server Matrix account management screen (#187).
 * Lists every configured homeserver account with its live login/sync state and offers
 * per-account Start/Stop, Verification, Clear DB/Media, and Logout/Remove actions.
 */
@ScreenDoc(
    screenName = "MatrixAccountsScreen",
    description = "Manage multiple simultaneous Matrix server accounts (add, start/stop, verify, clear cache, logout)",
    navigatesTo = [
        ScreenDoc.NavigateTo(LoginScreen::class, linkDescription = "Add Server / Account"),
        ScreenDoc.NavigateTo(VerificationSetupScreen::class, linkDescription = "Device Verification"),
    ]
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@ScreenDoc.OpensSubScreen("accountActions")
@MatrixChatScreenDocPartition
@AutoDiscover
class MatrixAccountsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val matrixService: MatrixService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "MatrixAccountsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = MatrixAccountsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val accounts by matrixService.accounts.collectAsState()
        val scope = rememberCoroutineScope()

        val items: List<MenuItem> = buildList {
            add(
                TextMenuItem(
                    title = "Add Server / Account...",
                    onClicked = { LoginScreen.openAddAccount(navigationNodeTraverser) },
                )
            )
            if (accounts.isEmpty()) {
                add(
                    TextMenuItem(
                        title = "No Matrix accounts configured",
                        isSelectable = false,
                        onClicked = {},
                    )
                )
            } else {
                accounts.forEach { summary ->
                    add(
                        TextMenuItem(
                            title = MatrixAccountFormatting.formatAccountRow(summary),
                            onClicked = { showAccountActions(summary, scope) },
                        )
                    )
                }
            }
        }

        key(accounts.size) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Matrix Accounts (${accounts.size})",
                prependGoBackEntry = true,
                items = items,
            )
        }
    }

    @ScreenDoc.SubScreen(
        screenName = "accountActions",
        paneDescription = "Per-account Matrix controls: Start/Stop Sync, Verify, Clear Cache/Media, Logout"
    )
    private fun showAccountActions(
        summary: MatrixAccountSummary,
        scope: CoroutineScope,
    ) {
        val label = summary.serverBadge
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = label,
                tag = "MatrixAccountActions_${summary.id.value}",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    InfoLabel(summary.identityLabel)
                    if (summary.homeserverUrl.isNotBlank()) {
                        InfoLabel(summary.homeserverUrl)
                    }
                    InfoLabel("State: ${summary.loginState?.name ?: "OFFLINE"} · Sync: ${summary.syncState?.name ?: "STOPPED"}")
                },
                buttons = buildList {
                    if (summary.running) {
                        add(
                            TextMenuItem("Stop Sync", onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                scope.launch {
                                    matrixService.stop(summary.id)
                                    postAccountNotice(label, "Stopped sync")
                                }
                            })
                        )
                    } else {
                        add(
                            TextMenuItem("Start Sync", onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                scope.launch {
                                    matrixService.start(summary.id)
                                    postAccountNotice(label, "Started sync")
                                }
                            })
                        )
                    }
                    add(
                        TextMenuItem("Device Verification...", onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            VerificationSetupScreen.openForAccount(navigationNodeTraverser, summary.id)
                        })
                    )
                    add(
                        TextMenuItem("Clear Local Database", onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch {
                                matrixService.clearCache(summary.id)
                                postAccountNotice(label, "Cleared cache")
                            }
                        })
                    )
                    add(
                        TextMenuItem("Clear Local Media", onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch {
                                matrixService.clearMediaCache(summary.id)
                                postAccountNotice(label, "Cleared media cache")
                            }
                        })
                    )
                    add(
                        TextMenuItem("Logout & Remove", onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch {
                                matrixService.logout(summary.id)
                                postAccountNotice(label, "Logged out & removed")
                            }
                        })
                    )
                },
            )
        }
    }

    private fun postAccountNotice(serverLabel: String, detail: String) {
        notificationHub.postNotificationBackground(
            Notification(
                Notification.NotificationImage.MESSAGE_CIRCLE,
                "Matrix ($serverLabel)",
                detail,
            )
        )
    }
}
