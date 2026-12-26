package ca.stefanm.ibus.gui.apps.actionRouter.apps.immich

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
import ca.stefanm.ibus.lib.immich.ImmichAlbumSummary
import ca.stefanm.ibus.lib.immich.ImmichClient
import ca.stefanm.ibus.lib.immich.ImmichSettingsRepository
import ca.stefanm.ibus.lib.immich.ImmichUploadQueue
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Uploads any photo or video [ActionSubject.ActionFile] (local FileManager file, Matrix media, etc.)
 * to Immich via [ImmichUploadQueue] after letting the user pick a target album or library-only upload.
 */
class ImmichUploadActionHandler @Inject constructor(
    private val immichClient: ImmichClient,
    private val settingsRepository: ImmichSettingsRepository,
    private val uploadQueue: ImmichUploadQueue,
    private val mimeTools: MimeTools,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val coroutineScope: CoroutineScope,
    private val logger: Logger,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    companion object {
        private const val TAG = "ImmichUploadHandler"
    }

    override val id: String = "immich.uploadFile"
    override val verb: ActionVerb = ActionVerb.UPLOAD
    override val recipient: ActionRecipient = ActionRecipient.IMMICH
    override val priority: Int = 85

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean {
        if (subject is ActionSubject.ImmichAssetFile) return false
        if (!settingsRepository.settings.value.isConfigured) return false
        val fileType = ActionFileTypes.resolve(subject, mimeTools)
        return fileType == FileType.Picture || fileType == FileType.Movie
    }

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Upload to Immich..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult {
        if (!settingsRepository.settings.value.isConfigured) {
            return ActionResult.Cancelled("Immich is not configured")
        }

        val albums: List<ImmichAlbumSummary> = immichClient.listAlbums().getOrElse { err ->
            logger.w(TAG, "Could not fetch Immich albums (offering default/library-only): ${err.message}")
            emptyList()
        }
        val defaultAlbum = settingsRepository.settings.value.defaultAlbumName.trim().takeIf { it.isNotEmpty() }

        showAlbumPicker(
            subject = subject,
            defaultAlbum = defaultAlbum,
            albums = albums,
        )
        return ActionResult.Handled
    }

    private fun showAlbumPicker(
        subject: ActionSubject.ActionFile,
        defaultAlbum: String?,
        albums: List<ImmichAlbumSummary>,
    ) {
        val choices = buildList<Pair<String, String?>> {
            if (defaultAlbum != null) {
                add("Default Album ($defaultAlbum)" to defaultAlbum)
            }
            add("Library Only (No Album)" to null)
            albums
                .filter { it.albumName.isNotBlank() && !it.albumName.equals(defaultAlbum, ignoreCase = true) }
                .sortedBy { it.albumName.lowercase() }
                .forEach { album ->
                    add(album.albumName to album.albumName)
                }
        }

        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Upload to Immich",
                tag = "ImmichUploadActionHandler:pickAlbum",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = @Composable {
                    InfoLabel(subject.displayName)
                },
                buttons = choices.map { (buttonLabel, albumName) ->
                    TextMenuItem(
                        title = buttonLabel,
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            uploadFile(subject, albumName)
                        },
                    )
                },
            )
        }
    }

    private fun uploadFile(subject: ActionSubject.ActionFile, albumName: String?) {
        notificationHub.postNotificationBackground(
            Notification(
                Notification.NotificationImage.NONE,
                "Immich",
                "Uploading ${subject.displayName}...",
            )
        )
        coroutineScope.launch(Dispatchers.IO) {
            subject.materializeToFile().fold(
                onSuccess = { file ->
                    val summary = uploadQueue.uploadNowOrEnqueue(
                        files = listOf(file),
                        albumName = albumName,
                    )
                    val icon = if (summary.failed > 0) {
                        Notification.NotificationImage.ALERT_TRIANGLE
                    } else {
                        Notification.NotificationImage.NONE
                    }
                    notificationHub.postNotificationBackground(
                        Notification(
                            icon,
                            "Immich",
                            summary.toStatusMessage(),
                        )
                    )
                },
                onFailure = { err ->
                    logger.w(TAG, "Failed to materialize '${subject.displayName}' for Immich upload: ${err.message}")
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.ALERT_TRIANGLE,
                            "Immich Upload Failed",
                            err.message ?: "Could not prepare ${subject.displayName}",
                        )
                    )
                },
            )
        }
    }
}
