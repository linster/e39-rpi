package ca.stefanm.ibus.gui.chat.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.MostRecentStorage
import ca.stefanm.ibus.gui.chat.screens.chat.RoomSelectorScreen
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.ChatRoomScreen
import ca.stefanm.ibus.gui.chat.screens.setup.ChatSetupMenuRoot
import ca.stefanm.ibus.gui.chat.screens.setup.LoginScreen
import ca.stefanm.ibus.gui.chat.service.AccountRoomRef
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "ChatAppHomeScreen",
    description = "The main menu for the matrix chat client",
    navigatesTo = [
        ScreenDoc.NavigateTo(LoginScreen::class, linkDescription = "If not logged in"),
        ScreenDoc.NavigateTo(ChatRoomScreen::class, linkDescription = "Most recent room / DM"),
        ScreenDoc.NavigateTo(RoomSelectorScreen::class, linkDescription = "Select room"),
        ScreenDoc.NavigateTo(ChatSetupMenuRoot::class, linkDescription = "Settings"),
    ]
)
@ScreenDoc.AllowsGoRoot
@ScreenDoc.AllowsGoBack
@MatrixChatScreenDocPartition
@AutoDiscover
class ChatAppHomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val matrixService: MatrixService,
    private val mostRecentStorage: MostRecentStorage,
    private val notificationHub: NotificationHub
) : NavigationNode<Nothing> {
    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ChatAppHomeScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { params ->
        val accounts by matrixService.accounts.collectAsState()
        val loggedInCount = accounts.count { it.isLoggedIn }

        LaunchedEffect(Unit) {
            if (!matrixService.hasAnyLoggedInAccount()) {
                navigationNodeTraverser.navigateToNode(LoginScreen::class.java)
            }
        }

        // Save account-scoped room selection returned from RoomSelectorScreen.
        LaunchedEffect(params) {
            if (params != null && params.resultFrom == RoomSelectorScreen::class.java) {
                when (val selectionResult = params.result as? RoomSelectorScreen.RoomSelectorResult) {
                    is RoomSelectorScreen.RoomSelectorResult.DmSelected -> {
                        mostRecentStorage.saveMostRecentDm(AccountRoomRef(selectionResult.accountId, selectionResult.roomId))
                    }
                    is RoomSelectorScreen.RoomSelectorResult.RoomSelected -> {
                        mostRecentStorage.saveMostRecentRoom(AccountRoomRef(selectionResult.accountId, selectionResult.roomId))
                    }
                    else -> {}
                }
                navigationNodeTraverser.consumeIncomingResult()
            }
        }

        val headerTitle = if (loggedInCount > 1) "Matrix Chat ($loggedInCount servers)" else "Matrix Chat"

        Column(modifier = Modifier.fillMaxSize()) {
            BmwSingleLineHeader(headerTitle)

            FullScreenMenu.TwoColumnFillFromCorners(
                nw = listOf(
                    TextMenuItem(
                        "Enter most recent room",
                        onClicked = {
                            val ref = mostRecentStorage.loadMostRecentRoom(matrixService.primaryAccountId())
                            if (ref != null && matrixService.getMatrixClient(ref.accountId) != null) {
                                ChatRoomScreen.openForRoom(navigationNodeTraverser, ref)
                            } else {
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.MESSAGE_CIRCLE,
                                        "Matrix Chat",
                                        "Cannot load room, please select one",
                                    )
                                )
                            }
                        }
                    ),
                    TextMenuItem(
                        "Enter most recent DM",
                        onClicked = {
                            val ref = mostRecentStorage.loadMostRecentDm(matrixService.primaryAccountId())
                            if (ref != null && matrixService.getMatrixClient(ref.accountId) != null) {
                                ChatRoomScreen.openForRoom(navigationNodeTraverser, ref)
                            } else {
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.MESSAGE_CIRCLE,
                                        "Matrix Chat",
                                        "Cannot load DM, please select one",
                                    )
                                )
                            }
                        }
                    )
                ),
                ne = listOf(
                    TextMenuItem(
                        "View Rooms",
                        onClicked = {
                            navigationNodeTraverser.navigateToNode(RoomSelectorScreen::class.java)
                        }
                    ),
                    TextMenuItem(
                        "View Contacts",
                        onClicked = {}
                    )
                ),
                sw = listOf(
                    TextMenuItem(
                        "Settings",
                        onClicked = { navigationNodeTraverser.navigateToNode(ChatSetupMenuRoot::class.java) }
                    ),
                    TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.navigateToRoot() })
                ),
                se = emptyList(),
            )
        }
    }
}
