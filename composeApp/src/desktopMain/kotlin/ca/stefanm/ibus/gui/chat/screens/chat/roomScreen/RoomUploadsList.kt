package ca.stefanm.ibus.gui.chat.screens.chat.roomScreen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import de.connect2x.trixnity.core.model.RoomId
import javax.inject.Inject

//List all the uploads for a room (list of small pictures)
@ScreenDoc(
    screenName = "RoomUploadsList",
    description = "Lists uploaded media/pictures for a Matrix room (WIP)",
    navigatesTo = [
        ScreenDoc.NavigateTo(PictureViewerScreen::class, linkDescription = "View picture (TODO)")
    ]
)
@ScreenDoc.RequiresParameters(
    parameterType = RoomUploadsList.RoomUploadsListScreenParameters::class,
    reason = "Needs the Matrix roomId to list media uploads in that room",
)
@MatrixChatScreenDocPartition
@AutoDiscover
class RoomUploadsList @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = RoomUploadsList::class.java

    companion object {
        const val TAG = "RoomUploadsListScreen"

        fun openForRoomId(
            navigationNodeTraverser: NavigationNodeTraverser,
            roomId: RoomId,
            accountId: MatrixAccountId? = null,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                RoomUploadsList::class.java,
                RoomUploadsListScreenParameters(
                    roomId = roomId,
                    accountId = accountId,
                )
            )
        }
    }


    data class RoomUploadsListScreenParameters(
        val roomId: RoomId,
        val accountId: MatrixAccountId? = null,
    )

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { param ->

        val roomId = (param?.requestParameters as? RoomUploadsListScreenParameters)?.roomId


        val roomName = remember { mutableStateOf("") }

        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            //Fetch the Room name for the roomId
            scope.launch {
                delay(1000)
                roomName.value = roomId?.full ?: "null"
            }
        }


        Column(modifier = Modifier.fillMaxSize()) {

            BmwSingleLineHeader("Room Uploads for: ${roomName.value}")

            //TODO list the room uploads. Click on each, if picture, opens up the picture viewer.
        }
    }
}