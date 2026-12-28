package ca.stefanm.ibus.gui.apps.archiver

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenResult
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
import ca.stefanm.ibus.gui.apps.fileManager.impl.settings.FileManagerSettings
import ca.stefanm.ibus.gui.apps.fileManager.impl.settings.FileManagerSettingsOverridesRepo
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import java.io.File
import javax.inject.Inject

/**
 * Standalone entry screen for the File Archiver / Compressor app (#260).
 *
 * Lets the user compress a file or folder into `.zip` / `.tar.gz` / `.tar.bz2` / `.tar.xz` / `.tar`,
 * extract an archive, or inspect an archive's contents without extracting.
 */
@ScreenDoc(
    screenName = "ArchiverHomeScreen",
    description = "Home screen for the File Archiver & Compressor app; compresses files/folders and extracts or inspects archives (#260)",
    navigatesTo = [
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "Pick File, Folder, or Archive"),
        ScreenDoc.NavigateTo(ArchiveCompressScreen::class, linkDescription = "Compress File or Folder"),
        ScreenDoc.NavigateTo(ArchiveExtractScreen::class, linkDescription = "Extract Archive"),
        ScreenDoc.NavigateTo(ArchiveInspectScreen::class, linkDescription = "Inspect Archive"),
    ]
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class ArchiverHomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ArchiverHomeScreen"

        internal fun defaultBrowseDirectory(): File {
            val configured = File(FileManagerSettingsOverridesRepo.config[FileManagerSettings.defaultBrowseFolder])
            return if (configured.isDirectory) configured else File(System.getProperty("user.home") ?: "/")
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ArchiverHomeScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val items = listOf(
            TextMenuItem(
                title = "Compress Folder...",
                onClicked = {
                    val dir = defaultBrowseDirectory()
                    navigationNodeTraverser.navigateToNodeWithParameters(
                        FileManagerScreen::class.java,
                        FileManagerScreenOpenParameters(
                            openMode = OpenMode.SELECT_FOLDER_LOCATION,
                            baseDirectory = dir,
                            openDirectory = dir,
                            fileFilter = Filter.FoldersOnly,
                            onResult = { result ->
                                if (result is FileManagerScreenResult.FileManagerScreenResultForSelectFolder.FolderSelected) {
                                    ArchiveCompressScreen.openForSource(
                                        navigationNodeTraverser,
                                        ArchiveCompressScreen.ArchiveCompressScreenParams(source = result.directory),
                                    )
                                }
                            },
                        ),
                    )
                },
            ),
            TextMenuItem(
                title = "Compress File...",
                onClicked = {
                    val dir = defaultBrowseDirectory()
                    navigationNodeTraverser.navigateToNodeWithParameters(
                        FileManagerScreen::class.java,
                        FileManagerScreenOpenParameters(
                            openMode = OpenMode.SELECT_FILE,
                            baseDirectory = dir,
                            openDirectory = dir,
                            fileFilter = Filter.AllFilesAndFolders,
                            onResult = { result ->
                                if (result is FileManagerScreenResult.FileManagerScreenResultForSelectFile.FileSelected) {
                                    ArchiveCompressScreen.openForSource(
                                        navigationNodeTraverser,
                                        ArchiveCompressScreen.ArchiveCompressScreenParams(source = result.file),
                                    )
                                }
                            },
                        ),
                    )
                },
            ),
            TextMenuItem(
                title = "Extract Archive...",
                onClicked = {
                    val dir = defaultBrowseDirectory()
                    navigationNodeTraverser.navigateToNodeWithParameters(
                        FileManagerScreen::class.java,
                        FileManagerScreenOpenParameters(
                            openMode = OpenMode.SELECT_FILE,
                            baseDirectory = dir,
                            openDirectory = dir,
                            fileFilter = Filter.Archives,
                            onResult = { result ->
                                if (result is FileManagerScreenResult.FileManagerScreenResultForSelectFile.FileSelected) {
                                    ArchiveExtractScreen.openForArchive(
                                        navigationNodeTraverser,
                                        ArchiveExtractScreen.ArchiveExtractScreenParams(
                                            archiveFile = result.file,
                                            displayName = result.file.name,
                                        ),
                                    )
                                }
                            },
                        ),
                    )
                },
            ),
            TextMenuItem(
                title = "Inspect Archive...",
                onClicked = {
                    val dir = defaultBrowseDirectory()
                    navigationNodeTraverser.navigateToNodeWithParameters(
                        FileManagerScreen::class.java,
                        FileManagerScreenOpenParameters(
                            openMode = OpenMode.SELECT_FILE,
                            baseDirectory = dir,
                            openDirectory = dir,
                            fileFilter = Filter.Archives,
                            onResult = { result ->
                                if (result is FileManagerScreenResult.FileManagerScreenResultForSelectFile.FileSelected) {
                                    ArchiveInspectScreen.openForArchive(
                                        navigationNodeTraverser,
                                        ArchiveInspectScreen.ArchiveInspectScreenParams(
                                            archiveFile = result.file,
                                            displayName = result.file.name,
                                        ),
                                    )
                                }
                            },
                        ),
                    )
                },
            ),
            TextMenuItem(
                title = "Go Back",
                onClicked = { navigationNodeTraverser.goBack() },
            ),
        )

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "File Archiver",
            prependGoBackEntry = false,
            items = items,
        )
    }
}
