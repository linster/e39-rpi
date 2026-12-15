package ca.stefanm.ibus.gui.chat.screens.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.service.AccountRoomRef
import ca.stefanm.ibus.gui.chat.service.MatrixAccountFormatting
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.client.flattenValues
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.client.store.Room
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@ScreenDoc(
    screenName = "RoomSelectorScreen",
    description = "List all rooms across logged-in Matrix servers and allow the user to select one.",
    navigatesTo = [
        ScreenDoc.NavigateTo(RoomInfoScreen::class, linkDescription = "More info...")
    ]
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@ScreenDoc.OpensSubScreen("roomSelectionMenu")
@MatrixChatScreenDocPartition
@AutoDiscover
class RoomSelectorScreen @Inject constructor(
    private val logger: Logger,
    private val matrixService: MatrixService,
    private val modalMenuService: ModalMenuService,
    private val navigationNodeTraverser: NavigationNodeTraverser
) : NavigationNode<RoomSelectorScreen.RoomSelectorResult> {

    companion object {
        const val TAG = "RoomSelectorScreen"
    }

    sealed class RoomSelectorResult {
        object NoSelection : RoomSelectorResult()
        data class RoomSelected(val accountId: MatrixAccountId, val roomId: RoomId) : RoomSelectorResult()
        data class DmSelected(val accountId: MatrixAccountId, val roomId: RoomId) : RoomSelectorResult()
    }

    override val thisClass: Class<out NavigationNode<RoomSelectorResult>>
        get() = RoomSelectorScreen::class.java

    data class DisplayedRoom(
        val accountId: MatrixAccountId,
        val serverBadge: String,
        val roomName: String,
        val unreadMessageCount: Long,
        val roomId: RoomId,
        val underlyingRoom: Room,
    )

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val accounts by matrixService.accounts.collectAsState()
        val loggedInAccounts = accounts.filter { it.isLoggedIn }
        val multiAccount = loggedInAccounts.size > 1
        var selectedFilterAccountId by remember { mutableStateOf<MatrixAccountId?>(null) }

        // Clear stale filter if that account was logged out.
        if (selectedFilterAccountId != null && loggedInAccounts.none { it.id == selectedFilterAccountId }) {
            selectedFilterAccountId = null
        }

        val clients = remember(loggedInAccounts) {
            matrixService.getLoggedInClients()
        }

        val roomsFlow = remember(clients, loggedInAccounts) {
            val perAccountFlows = loggedInAccounts.mapNotNull { summary ->
                val client = clients[summary.id] ?: return@mapNotNull null
                client.room.getAll().flattenValues().map { roomList ->
                    roomList.map { room ->
                        DisplayedRoom(
                            accountId = summary.id,
                            serverBadge = summary.serverBadge,
                            roomId = room.roomId,
                            roomName = displayNameFor(room),
                            unreadMessageCount = 0L,
                            underlyingRoom = room,
                        )
                    }
                }
            }
            if (perAccountFlows.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(perAccountFlows) { lists ->
                    lists.asList().flatten().sortedWith(
                        compareByDescending<DisplayedRoom> {
                            it.underlyingRoom.lastRelevantEventTimestamp?.toEpochMilliseconds() ?: Long.MIN_VALUE
                        }.thenBy { it.roomName.lowercase() }
                            .thenBy { it.serverBadge.lowercase() }
                    )
                }
            }
        }
        val allRooms by roomsFlow.collectAsState(emptyList())
        val visibleRooms = if (selectedFilterAccountId == null) {
            allRooms
        } else {
            allRooms.filter { it.accountId == selectedFilterAccountId }
        }

        val items: List<MenuItem> = buildList {
            add(
                TextMenuItem(
                    title = "Cancel Selection",
                    onClicked = {
                        navigationNodeTraverser.setResultAndGoBack(
                            this@RoomSelectorScreen,
                            RoomSelectorResult.NoSelection,
                        )
                    }
                )
            )
            if (multiAccount) {
                val filterLabel = selectedFilterAccountId?.let { id ->
                    loggedInAccounts.firstOrNull { it.id == id }?.serverBadge
                } ?: "All (${loggedInAccounts.size})"
                add(
                    TextMenuItem(
                        title = "Server: $filterLabel",
                        onClicked = {
                            val order: List<MatrixAccountId?> = listOf(null) + loggedInAccounts.map { it.id }
                            val nextIdx = (order.indexOf(selectedFilterAccountId) + 1) % order.size
                            selectedFilterAccountId = order[nextIdx]
                        }
                    )
                )
            }
            visibleRooms.forEach { displayedRoom ->
                val label = MatrixAccountFormatting.formatRoomRowLabel(
                    roomName = displayedRoom.roomName,
                    serverBadge = displayedRoom.serverBadge,
                    multiAccount = multiAccount && selectedFilterAccountId == null,
                )
                add(
                    TextMenuItem(
                        title = label,
                        onClicked = { showSelectionMenu(displayedRoom, multiAccount) },
                    )
                )
            }
        }

        key(items.size, selectedFilterAccountId) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Select a Room",
                prependGoBackEntry = false,
                items = items,
            )
        }
    }

    private fun displayNameFor(room: Room): String {
        val explicit = room.name?.explicitName?.takeIf { it.isNotBlank() }
        if (explicit != null) return explicit
        val heroes = room.name?.heroes.orEmpty()
        if (heroes.isNotEmpty()) return heroes.joinToString(", ") { it.full }
        return room.roomId.full
    }

    @ScreenDoc.SubScreen(
        screenName = "roomSelectionMenu",
        paneDescription = "Side pane with room summary: Select Room, More info..., or Go Back"
    )
    fun showSelectionMenu(displayedRoom: DisplayedRoom, multiAccount: Boolean = false) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Room Selection",
                @Composable {
                    InfoLabel("Name: ${displayedRoom.roomName}")
                    if (multiAccount) {
                        InfoLabel("Server: ${displayedRoom.serverBadge}")
                    }
                    InfoLabel("Unread message count: ${displayedRoom.unreadMessageCount}")
                },
                listOf(
                    TextMenuItem("Select Room", onClicked = {
                        navigationNodeTraverser.setResultAndGoBack(
                            this,
                            if (displayedRoom.underlyingRoom.isDirect) {
                                RoomSelectorResult.DmSelected(displayedRoom.accountId, displayedRoom.roomId)
                            } else {
                                RoomSelectorResult.RoomSelected(displayedRoom.accountId, displayedRoom.roomId)
                            }
                        )
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                    TextMenuItem("More info...", onClicked = {
                        RoomInfoScreen.openForRoom(
                            navigationNodeTraverser,
                            AccountRoomRef(displayedRoom.accountId, displayedRoom.roomId),
                        )
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                    TextMenuItem("Go Back", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                    })
                )
            )
        }
    }
}
