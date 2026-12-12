package ca.stefanm.ibus.gui.chat.screens.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@ScreenDoc(
    screenName = "RoomSelectorScreen",
    description = "List all the rooms on the server and allow the user to select one.",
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
        data class RoomSelected(val roomId: RoomId) : RoomSelectorResult()
        data class DmSelected(val roomId: RoomId) : RoomSelectorResult()
    }

    override val thisClass: Class<out NavigationNode<RoomSelectorResult>>
        get() = RoomSelectorScreen::class.java

    data class DisplayedRoom(
        val roomName: String,
        val unreadMessageCount: Long,
        val roomId: RoomId,
        val underlyingRoom: Room
    )

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val client = matrixService.getMatrixClient()
        val roomsFlow = remember(client) {
            client
                ?.room
                ?.getAll()
                ?.flattenValues()
                ?.map { roomList ->
                    roomList
                        .sortedWith(
                            compareByDescending<Room> { it.lastRelevantEventTimestamp?.toEpochMilliseconds() ?: Long.MIN_VALUE }
                                .thenBy { displayNameFor(it).lowercase() }
                        )
                        .map { room ->
                            DisplayedRoom(
                                roomId = room.roomId,
                                roomName = displayNameFor(room),
                                unreadMessageCount = 0L,
                                underlyingRoom = room
                            )
                        }
                }
                ?: flowOf(emptyList())
        }
        val rooms = roomsFlow.collectAsState(emptyList())

        val items: List<MenuItem> = buildList {
            add(
                TextMenuItem(
                    title = "Cancel Selection",
                    onClicked = {
                        navigationNodeTraverser.setResultAndGoBack(
                            this@RoomSelectorScreen,
                            RoomSelectorResult.NoSelection
                        )
                    }
                )
            )
            rooms.value.forEach { displayedRoom ->
                add(
                    TextMenuItem(
                        title = displayedRoom.roomName,
                        onClicked = { showSelectionMenu(displayedRoom) }
                    )
                )
            }
        }

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Select a Room",
            prependGoBackEntry = false,
            items = items,
        )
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
    fun showSelectionMenu(displayedRoom: DisplayedRoom) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Room Selection",
                @Composable {
                    """
                        Name: ${displayedRoom.roomName}
                        Unread message count: ${displayedRoom.unreadMessageCount}
                    """.trimIndent().split('\n').forEach { InfoLabel(it) }
                },
                listOf(
                    TextMenuItem("Select Room", onClicked = {
                        navigationNodeTraverser.setResultAndGoBack(
                            this,
                            if (displayedRoom.underlyingRoom.isDirect) {
                                RoomSelectorResult.DmSelected(displayedRoom.roomId)
                            } else {
                                RoomSelectorResult.RoomSelected(displayedRoom.roomId)
                            }
                        )
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                    TextMenuItem("More info...", onClicked = {
                        RoomInfoScreen.openForRoomId(navigationNodeTraverser, displayedRoom.roomId)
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
