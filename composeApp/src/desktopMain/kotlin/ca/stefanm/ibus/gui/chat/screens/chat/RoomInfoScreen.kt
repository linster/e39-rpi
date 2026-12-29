package ca.stefanm.ibus.gui.chat.screens.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.service.AccountRoomRef
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.flattenValues
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.client.store.Room
import de.connect2x.trixnity.client.store.RoomUser
import de.connect2x.trixnity.client.user
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

@ScreenDoc(
    screenName = "RoomInfoScreen",
    description = "Shows detailed info about a particular room",
    navigatesTo = []
)
@ScreenDoc.RequiresParameters(
    parameterType = RoomInfoScreen.RoomInfoScreenParameters::class,
    reason = "Needs the Matrix roomId to inspect room settings and metadata",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@MatrixChatScreenDocPartition
@AutoDiscover
class RoomInfoScreen @Inject constructor(
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val matrixService: MatrixService,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "RoomInfoScreen"

        fun openForRoom(navigationNodeTraverser: NavigationNodeTraverser, ref: AccountRoomRef) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                RoomInfoScreen::class.java,
                RoomInfoScreenParameters(roomId = ref.roomId, accountId = ref.accountId),
            )
        }

        fun openForRoomId(
            navigationNodeTraverser: NavigationNodeTraverser,
            roomId: RoomId,
            accountId: MatrixAccountId? = null,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                RoomInfoScreen::class.java,
                RoomInfoScreenParameters(roomId = roomId, accountId = accountId),
            )
        }
    }

    data class RoomInfoScreenParameters(
        val roomId: RoomId,
        val accountId: MatrixAccountId? = null,
    )

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = RoomInfoScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { params ->
        val input = params?.requestParameters as? RoomInfoScreenParameters
        val roomId = input?.roomId
        val accountId = input?.accountId ?: matrixService.primaryAccountId()
        val client = accountId?.let { matrixService.getMatrixClient(it) } ?: matrixService.getMatrixClient()

        if (roomId == null || client == null) {
            logger.w(TAG, "Room ID or Matrix client was null (roomId=$roomId, accountId=$accountId)")
            navigationNodeTraverser.goBack()
        } else {
            val room = remember(client, roomId) { client.room.getById(roomId) }.collectAsState(null)
            val accountSummary = accountId?.let { matrixService.getAccountSummary(it) }
            room.value?.let {
                RoomInfo(it, client, accountSummary?.identityLabel)
            }
        }
    }

    @Composable
    fun RoomInfo(room: Room, client: MatrixClient, accountLabel: String?) {
        Column(modifier = Modifier.fillMaxSize()) {
            BmwSingleLineHeader("Room: ${room.name?.explicitName ?: room.roomId.full}")

            val userList = remember(client, room.roomId) {
                client.user.getAll(room.roomId).flattenValues().onEach {
                    logger.d(TAG, "Room Member List: ${it.map { user -> user.name }}")
                }
            }.collectAsState(emptyList())

            val items = buildList {
                add(TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() }))
                if (!accountLabel.isNullOrBlank()) {
                    add(TextMenuItem("Account: $accountLabel", isSelectable = false, onClicked = {}))
                }
                add(TextMenuItem("Is DM? : ${room.isDirect}", isSelectable = false, onClicked = {}))
                add(TextMenuItem("Membership Count: ${userList.value.count()}", isSelectable = false, onClicked = {}))
                add(TextMenuItem("Members: ${userList.value.map { it.name }}", isSelectable = false, onClicked = {}))
            }

            key(userList.value.size) {
                FullScreenMenu.OneColumn(items)
            }
        }
    }
}
