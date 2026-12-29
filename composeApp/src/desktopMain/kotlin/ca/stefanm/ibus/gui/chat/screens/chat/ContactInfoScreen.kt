package ca.stefanm.ibus.gui.chat.screens.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.chat.screens.chat.RoomInfoScreen.RoomInfoScreenParameters
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.HalfScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.flowOf
import de.connect2x.trixnity.client.store.RoomUser
import de.connect2x.trixnity.client.store.avatarUrl
import de.connect2x.trixnity.client.store.membership
import de.connect2x.trixnity.client.user
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import javax.inject.Inject

@ScreenDoc(
    screenName = "ContactInfoScreen",
    description = "Shows info about a contact"
)
@ScreenDoc.RequiresParameters(
    parameterType = ContactInfoScreen.ContactInfoScreenParameters::class,
    reason = "Needs the Matrix personId and roomId to load member details",
)
@ScreenDoc.AllowsGoBack
@MatrixChatScreenDocPartition
@AutoDiscover
class ContactInfoScreen @Inject constructor(
    private val matrixService: MatrixService,
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ContactInfoScreen"

        fun openForRoomAndPerson(
            navigationNodeTraverser: NavigationNodeTraverser,
            roomId: RoomId,
            personId: UserId,
            accountId: MatrixAccountId? = null,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ContactInfoScreen::class.java,
                ContactInfoScreenParameters(roomId, personId, accountId),
            )
        }
    }

    data class ContactInfoScreenParameters(
        val roomId: RoomId,
        val personId: UserId,
        val accountId: MatrixAccountId? = null,
    )

    override val thisClass: Class<out NavigationNode<Nothing>> = ContactInfoScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { params ->
        val input = params?.requestParameters as? ContactInfoScreenParameters
        val personId = input?.personId
        val roomId = input?.roomId
        val accountId = input?.accountId ?: matrixService.primaryAccountId()
        if (personId == null || roomId == null) {
            logger.w(TAG, "PersonId or RoomId was null (personId=$personId, roomId=$roomId)")
            navigationNodeTraverser.goBack()
        } else {
            val client = accountId?.let { matrixService.getMatrixClient(it) }
                ?: matrixService.getMatrixClient()
            val person = client
                ?.user
                ?.getById(roomId, personId)
                ?.collectAsState(null) ?: flowOf<RoomUser?>(null).collectAsState(null)

            person.value?.let { PersonInfo(it) }
        }
    }

    @Composable fun PersonInfo(person : RoomUser) {

        Column(modifier = Modifier.fillMaxSize()) {

            BmwSingleLineHeader("User Info: ${person.name}")

            //person.avatarUrl

            HalfScreenMenu.OneColumn(alignment = Alignment.End, items = listOf(
                TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() })
            ))
        }
    }
}