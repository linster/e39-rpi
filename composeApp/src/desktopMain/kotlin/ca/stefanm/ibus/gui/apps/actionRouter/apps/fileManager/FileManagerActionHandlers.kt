package ca.stefanm.ibus.gui.apps.actionRouter.apps.fileManager

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenResult
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.io.FileSystem
import org.apache.commons.io.FileUtils
import org.apache.commons.io.FilenameUtils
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

            val cleanName = sanitizeTargetFileName(preferredName, sourceFile.name)
            val target = resolveNonCollidingTarget(destinationFolder, cleanName)
            val canonicalFolder = destinationFolder.canonicalFile
            if (target.canonicalFile.parentFile != canonicalFolder) {
                throw IOException("Refusing to write outside destination folder: ${target.path}")
            }

            FileUtils.copyFile(sourceFile, target)
            target
        }

        internal fun sanitizeTargetFileName(preferredName: String, fallbackName: String): String {
            val candidate = FilenameUtils.getName(preferredName.trim())
                .ifBlank { FilenameUtils.getName(fallbackName.trim()) }
                .ifBlank { "saved_file" }
            val legal = FileSystem.getCurrent().toLegalFileName(candidate, '_').trim()
            return if (legal.isEmpty() || legal == "." || legal == "..") "saved_file" else legal
        }

        internal fun resolveNonCollidingTarget(folder: File, fileName: String): File {
            val initial = File(folder, fileName)
            if (!initial.exists()) return initial

            val baseName = FilenameUtils.getBaseName(fileName)
            val extension = FilenameUtils.getExtension(fileName)
            val extSuffix = if (extension.isNotEmpty()) ".$extension" else ""

            var index = 1
            while (true) {
                val candidate = File(folder, "$baseName ($index)$extSuffix")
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
        val selection = CompletableDeferred<FileManagerScreenResult>()
        navigationNodeTraverser.navigateToNodeWithParameters(
            FileManagerScreen::class.java,
            FileManagerScreenOpenParameters(
                openMode = OpenMode.SELECT_FOLDER_LOCATION,
                fileFilter = Filter.FoldersOnly,
                onResult = { result -> selection.complete(result) },
            ),
        )

        val folderResult = selection.await()
        val destinationFolder = when (folderResult) {
            is FileManagerScreenResult.FileManagerScreenResultForSelectFolder.FolderSelected ->
                folderResult.directory
            else -> return ActionResult.Cancelled()
        }

        return withContext(Dispatchers.IO) {
            val copyResult = subject.materializeToFile().fold(
                onSuccess = { sourceFile ->
                    copyIntoFolder(
                        sourceFile = sourceFile,
                        destinationFolder = destinationFolder,
                        preferredName = subject.displayName,
                    )
                },
                onFailure = { Result.failure(it) },
            )
            copyResult.fold(
                onSuccess = { saved ->
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.NONE,
                            "Saved to ${destinationFolder.name}",
                            saved.name,
                        )
                    )
                    ActionResult.Handled
                },
                onFailure = { err ->
                    logger.w(TAG, "Failed to save '${subject.displayName}' to ${destinationFolder.path}: ${err.message}")
                    ActionResult.Failed(
                        message = err.message ?: "Could not save ${subject.displayName}",
                        cause = err,
                    )
                },
            )
        }
    }
}
