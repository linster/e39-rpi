package ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Sends any [ActionSubject.ActionFile] (photo, video, PDF, or file) to a user-chosen Matrix room.
 */
class MatrixSendFileActionHandler @Inject constructor(
    private val mediaTransfer: MatrixMediaTransfer,
    private val mimeTools: MimeTools,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val coroutineScope: CoroutineScope,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    override val id: String = "matrixChat.sendFile"
    override val verb: ActionVerb = ActionVerb.SEND
    override val recipient: ActionRecipient = ActionRecipient.MATRIX_CHAT
    override val priority: Int = 80

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean =
        mediaTransfer.hasLoggedInAccount()

    override fun labelTyped(subject: ActionSubject.ActionFile): String =
        when (ActionFileTypes.resolve(subject, mimeTools)) {
            FileType.Picture -> "Send Photo to Chat..."
            FileType.Movie -> "Send Video to Chat..."
            else -> "Send to Matrix Chat..."
        }

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult {
        val rooms = mediaTransfer.listRooms()
        if (rooms.isEmpty()) {
            return ActionResult.Cancelled("No Matrix rooms available")
        }
        showRoomPicker(
            title = "Send to Matrix Room",
            subtitle = subject.displayName,
            tag = "MatrixSendFileActionHandler:pickRoom",
            rooms = rooms,
            modalMenuService = modalMenuService,
            onRoomChosen = { room ->
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.MESSAGE_CIRCLE,
                        "Matrix Chat",
                        "Sending ${subject.displayName} to ${room.roomName}...",
                    )
                )
                coroutineScope.launch(Dispatchers.IO) {
                    val fileResult = subject.materializeToFile()
                    val sendResult = fileResult.fold(
                        onSuccess = { file ->
                            mediaTransfer.sendFileToRoom(
                                accountId = room.accountId,
                                roomId = room.roomId,
                                file = file,
                                displayName = subject.displayName,
                                mimeTypeHint = subject.mimeTypeHint,
                            )
                        },
                        onFailure = { Result.failure(it) },
                    )
                    sendResult.fold(
                        onSuccess = {
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.MESSAGE_CIRCLE,
                                    "Sent to ${room.roomName}",
                                    subject.displayName,
                                )
                            )
                        },
                        onFailure = { err ->
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.ALERT_TRIANGLE,
                                    "Matrix Send Failed",
                                    err.message ?: "Could not send ${subject.displayName}",
                                )
                            )
                        },
                    )
                }
            },
        )
        return ActionResult.Handled
    }
}

/**
 * Sends any [ActionSubject.LocationSubject] as an `m.location` (`geo:lat,lon`) message
 * to a user-chosen Matrix room.
 */
class MatrixSendLocationActionHandler @Inject constructor(
    private val mediaTransfer: MatrixMediaTransfer,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val coroutineScope: CoroutineScope,
) : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {

    override val id: String = "matrixChat.sendLocation"
    override val verb: ActionVerb = ActionVerb.SEND
    override val recipient: ActionRecipient = ActionRecipient.MATRIX_CHAT
    override val priority: Int = 75

    override fun canHandleTyped(subject: ActionSubject.LocationSubject): Boolean =
        mediaTransfer.hasLoggedInAccount()

    override fun labelTyped(subject: ActionSubject.LocationSubject): String = "Send Location to Chat..."

    override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult {
        val location: LatLng = subject.resolveLocation().getOrElse { err ->
            return ActionResult.Failed(err.message ?: "Could not resolve location", err)
        }
        val rooms = mediaTransfer.listRooms()
        if (rooms.isEmpty()) {
            return ActionResult.Cancelled("No Matrix rooms available")
        }
        showRoomPicker(
            title = "Send Location",
            subtitle = subject.displayName,
            tag = "MatrixSendLocationActionHandler:pickRoom",
            rooms = rooms,
            modalMenuService = modalMenuService,
            onRoomChosen = { room ->
                coroutineScope.launch(Dispatchers.IO) {
                    mediaTransfer.sendLocationToRoom(
                        accountId = room.accountId,
                        roomId = room.roomId,
                        subject = subject,
                        location = location,
                    ).fold(
                        onSuccess = {
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.MESSAGE_CIRCLE,
                                    "Sent to ${room.roomName}",
                                    subject.displayName,
                                )
                            )
                        },
                        onFailure = { err ->
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.ALERT_TRIANGLE,
                                    "Matrix Send Failed",
                                    err.message ?: "Could not send location",
                                )
                            )
                        },
                    )
                }
            },
        )
        return ActionResult.Handled
    }
}

private fun showRoomPicker(
    title: String,
    subtitle: String,
    tag: String,
    rooms: List<MatrixMediaTransfer.MatrixRoomOption>,
    modalMenuService: ModalMenuService,
    onRoomChosen: (MatrixMediaTransfer.MatrixRoomOption) -> Unit,
) {
    modalMenuService.showSidePaneOverlay(darkenBackground = true) {
        SidePanelMenu.SmoothScrollSidePanelMenu(
            title = title,
            tag = tag,
            onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
            text = @Composable {
                InfoLabel(subtitle)
            },
            buttons = rooms.map { room ->
                TextMenuItem(
                    title = room.displayLabel,
                    onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        onRoomChosen(room)
                    },
                )
            },
        )
    }
}
