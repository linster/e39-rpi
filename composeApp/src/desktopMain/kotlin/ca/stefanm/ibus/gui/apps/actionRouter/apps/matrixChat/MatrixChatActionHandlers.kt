package ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.actions.awaitSidePaneSelection
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Sends any [ActionSubject.ActionFile] (photo, video, PDF, or file) to a user-chosen Matrix room.
 */
class MatrixSendFileActionHandler @Inject constructor(
    private val mediaTransfer: MatrixMediaTransfer,
    private val mimeTools: MimeTools,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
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
        val room = pickRoom(
            title = "Send to Matrix Room",
            subtitle = subject.displayName,
            tag = "MatrixSendFileActionHandler:pickRoom",
            rooms = rooms,
            modalMenuService = modalMenuService,
        ) ?: return ActionResult.Cancelled()

        notificationHub.postNotificationBackground(
            Notification(
                Notification.NotificationImage.MESSAGE_CIRCLE,
                "Matrix Chat",
                "Sending ${subject.displayName} to ${room.roomName}...",
            )
        )

        return withContext(Dispatchers.IO) {
            val sendResult = subject.materializeToFile().fold(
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
                    ActionResult.Handled
                },
                onFailure = { err ->
                    ActionResult.Failed(
                        message = err.message ?: "Could not send ${subject.displayName}",
                        cause = err,
                    )
                },
            )
        }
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
        val room = pickRoom(
            title = "Send Location",
            subtitle = subject.displayName,
            tag = "MatrixSendLocationActionHandler:pickRoom",
            rooms = rooms,
            modalMenuService = modalMenuService,
        ) ?: return ActionResult.Cancelled()

        return withContext(Dispatchers.IO) {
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
                    ActionResult.Handled
                },
                onFailure = { err ->
                    ActionResult.Failed(
                        message = err.message ?: "Could not send location",
                        cause = err,
                    )
                },
            )
        }
    }
}

private suspend fun pickRoom(
    title: String,
    subtitle: String,
    tag: String,
    rooms: List<MatrixMediaTransfer.MatrixRoomOption>,
    modalMenuService: ModalMenuService,
): MatrixMediaTransfer.MatrixRoomOption? =
    awaitSidePaneSelection(modalMenuService) { onSelected, onCancelled ->
        @Composable {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = title,
                tag = tag,
                onGoBack = onCancelled,
                text = @Composable {
                    InfoLabel(subtitle)
                },
                buttons = rooms.map { room ->
                    TextMenuItem(
                        title = room.displayLabel,
                        onClicked = { onSelected(room) },
                    )
                },
            )
        }
    }
