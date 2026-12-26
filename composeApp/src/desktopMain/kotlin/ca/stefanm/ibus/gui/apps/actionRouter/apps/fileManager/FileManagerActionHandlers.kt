package ca.stefanm.ibus.gui.apps.actionRouter.apps.fileManager

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * Saves any remote [ActionSubject.ActionFile] (such as a [ActionSubject.MatrixFile] or
 * [ActionSubject.ImmichAssetFile]) into a user-selected local folder via [FileManagerScreen].
 */
class FileManagerSaveActionHandler @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val notificationHub: NotificationHub,
    private val coroutineScope: CoroutineScope,
    private val logger: Logger,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    companion object {
        private const val TAG = "FileManagerSaveHandler"

        /**
         * Copies [sourceFile] into [destinationFolder] using [preferredName], picking a non-colliding
         * filename (`name (1).ext`, `name (2).ext`, ...) if the target already exists.
         */
        fun copyIntoFolder(
            sourceFile: File,
            destinationFolder: File,
            preferredName: String = sourceFile.name,
        ): Result<File> = runCatching {
            if (!sourceFile.isFile || !sourceFile.canRead()) {
                throw IOException("Source file is not readable: ${sourceFile.path}")
            }
            if (!destinationFolder.isDirectory || !destinationFolder.canWrite()) {
                throw IOException("Destination folder is not writable: ${destinationFolder.path}")
            }
            val cleanName = preferredName.trim()
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .ifBlank { sourceFile.name }
                .ifBlank { "saved_file" }

            val target = resolveNonCollidingTarget(destinationFolder, cleanName)
            sourceFile.copyTo(target, overwrite = false)
            target
        }

        internal fun resolveNonCollidingTarget(folder: File, fileName: String): File {
            val initial = File(folder, fileName)
            if (!initial.exists()) return initial

            val dot = fileName.lastIndexOf('.')
            val stem = if (dot > 0) fileName.substring(0, dot) else fileName
            val ext = if (dot > 0) fileName.substring(dot) else ""

            var index = 1
            while (true) {
                val candidate = File(folder, "$stem ($index)$ext")
                if (!candidate.exists()) return candidate
                index++
            }
        }
    }

    override val id: String = "fileManager.save"
    override val verb: ActionVerb = ActionVerb.SAVE
    override val recipient: ActionRecipient = ActionRecipient.FILE_MANAGER
    override val priority: Int = 90

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean =
        subject !is ActionSubject.FileManagerFile

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Save to Folder..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult {
        navigationNodeTraverser.navigateToNodeWithParameters(
            FileManagerScreen::class.java,
            FileManagerScreenOpenParameters(
                openMode = OpenMode.SELECT_FOLDER_LOCATION,
                fileFilter = Filter.FoldersOnly,
                onFolderSelected = { destinationFolder ->
                    saveToFolder(subject, destinationFolder)
                },
            ),
        )
        return ActionResult.Handled
    }

    private fun saveToFolder(subject: ActionSubject.ActionFile, destinationFolder: File) {
        coroutineScope.launch(Dispatchers.IO) {
            val result = subject.materializeToFile().fold(
                onSuccess = { sourceFile ->
                    copyIntoFolder(
                        sourceFile = sourceFile,
                        destinationFolder = destinationFolder,
                        preferredName = subject.displayName,
                    )
                },
                onFailure = { Result.failure(it) },
            )
            result.fold(
                onSuccess = { saved ->
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.NONE,
                            "Saved to ${destinationFolder.name}",
                            saved.name,
                        )
                    )
                },
                onFailure = { err ->
                    logger.w(TAG, "Failed to save '${subject.displayName}' to ${destinationFolder.path}: ${err.message}")
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.ALERT_TRIANGLE,
                            "Save Failed",
                            err.message ?: "Could not save ${subject.displayName}",
                        )
                    )
                },
            )
        }
    }
}
