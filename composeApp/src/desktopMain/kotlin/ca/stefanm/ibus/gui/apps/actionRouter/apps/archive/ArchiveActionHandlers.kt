package ca.stefanm.ibus.gui.apps.actionRouter.apps.archive

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.archiver.ArchiveCompressScreen
import ca.stefanm.ibus.gui.apps.archiver.ArchiveExtractScreen
import ca.stefanm.ibus.gui.apps.archiver.ArchiveInspectScreen
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchivePaths
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import javax.inject.Inject

/**
 * Opens any supported local or remote archive in [ArchiveInspectScreen] to browse entries
 * without extracting (#260).
 */
class ArchiveInspectActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    override val id: String = "archive.inspect"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.ARCHIVE_EXTRACTOR
    override val priority: Int = 100

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean =
        ActionFileTypes.resolve(subject, mimeTools) == FileType.Archive &&
            ArchivePaths.isSupportedForExtract(subject.displayName, subject.mimeTypeHint)

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "View Archive Contents..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                ArchiveInspectScreen.openForArchive(
                    navigationNodeTraverser,
                    ArchiveInspectScreen.ArchiveInspectScreenParams(
                        archiveFile = file,
                        displayName = subject.displayName,
                        mimeTypeHint = subject.mimeTypeHint,
                        preferDefaultBrowseDir = subject !is ActionSubject.FileManagerFile,
                    ),
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not open archive", err)
            },
        )
}

/**
 * Opens [ArchiveExtractScreen] for any supported local or remote archive file (#260).
 */
class ArchiveExtractActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    override val id: String = "archive.extract"
    override val verb: ActionVerb = ActionVerb.TRANSFORM
    override val recipient: ActionRecipient = ActionRecipient.ARCHIVE_EXTRACTOR
    override val priority: Int = 95

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean =
        ActionFileTypes.resolve(subject, mimeTools) == FileType.Archive &&
            ArchivePaths.isSupportedForExtract(subject.displayName, subject.mimeTypeHint)

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Extract Archive..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                ArchiveExtractScreen.openForArchive(
                    navigationNodeTraverser,
                    ArchiveExtractScreen.ArchiveExtractScreenParams(
                        archiveFile = file,
                        displayName = subject.displayName,
                        mimeTypeHint = subject.mimeTypeHint,
                        preferDefaultBrowseDir = subject !is ActionSubject.FileManagerFile,
                    ),
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not extract archive", err)
            },
        )
}

/**
 * Compresses a local non-archive file into a new archive via [ArchiveCompressScreen] (#260).
 */
class ArchiveCompressFileActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.FileManagerFile>(ActionSubject.FileManagerFile::class.java) {

    override val id: String = "archive.compress.file"
    override val verb: ActionVerb = ActionVerb.TRANSFORM
    override val recipient: ActionRecipient = ActionRecipient.ARCHIVE_COMPRESSOR
    override val priority: Int = 80

    override fun canHandleTyped(subject: ActionSubject.FileManagerFile): Boolean {
        if (!subject.file.isFile || !subject.file.canRead()) return false
        return ActionFileTypes.resolve(subject, mimeTools) != FileType.Archive
    }

    override fun labelTyped(subject: ActionSubject.FileManagerFile): String = "Compress File..."

    override suspend fun handleTyped(subject: ActionSubject.FileManagerFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                ArchiveCompressScreen.openForSource(
                    navigationNodeTraverser,
                    ArchiveCompressScreen.ArchiveCompressScreenParams(source = file),
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not open archiver", err)
            },
        )
}

/**
 * Compresses a local folder ([ActionSubject.FolderSubject]) into a new archive via
 * [ArchiveCompressScreen] (#260).
 */
class ArchiveCompressFolderActionHandler @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.FolderSubject>(ActionSubject.FolderSubject::class.java) {

    override val id: String = "archive.compress.folder"
    override val verb: ActionVerb = ActionVerb.TRANSFORM
    override val recipient: ActionRecipient = ActionRecipient.ARCHIVE_COMPRESSOR
    override val priority: Int = 90

    override fun canHandleTyped(subject: ActionSubject.FolderSubject): Boolean =
        subject.folder.isDirectory && subject.folder.canRead()

    override fun labelTyped(subject: ActionSubject.FolderSubject): String = "Compress Folder..."

    override suspend fun handleTyped(subject: ActionSubject.FolderSubject): ActionResult {
        if (!subject.folder.isDirectory || !subject.folder.canRead()) {
            return ActionResult.Failed("Folder is not readable: ${subject.displayName}")
        }
        ArchiveCompressScreen.openForSource(
            navigationNodeTraverser,
            ArchiveCompressScreen.ArchiveCompressScreenParams(source = subject.folder),
        )
        return ActionResult.Handled
    }
}
