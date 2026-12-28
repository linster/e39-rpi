package ca.stefanm.ibus.gui.apps.videoPlayer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenFileSelectionResultHelper
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenResult
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.fileManager.impl.settings.FileManagerSettings
import ca.stefanm.ibus.gui.apps.fileManager.impl.settings.FileManagerSettingsOverridesRepo
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylistRepository
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylistResumeStore
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.HalfScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.resources.Res
import ca.stefanm.ibus.resources.snoot_video_banner
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import java.io.File
import javax.inject.Inject

@ScreenDoc(
    screenName = "VideoPlayerAppHomeScreen",
    description = "Home screen for the video player app; opens single videos, folder playlists, .m3u playlists, and the playlist editor (#8)",
    navigatesTo = [
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "Open File / Folder / Playlist Picker"),
        ScreenDoc.NavigateTo(VideoPlayerScreen::class, linkDescription = "Play selected video or playlist"),
        ScreenDoc.NavigateTo(VideoPlaylistEditorScreen::class, linkDescription = "Manage saved playlists"),
        ScreenDoc.NavigateTo(VideoTranscodeScreen::class, linkDescription = "Shrink large video"),
    ]
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class VideoPlayerAppHomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val logger: Logger,
    private val fileSelectionResultHelper: FileManagerScreenFileSelectionResultHelper,
    private val actionRouter: ActionRouter,
    private val mimeTools: MimeTools,
    private val playlistRepository: VideoPlaylistRepository,
    private val resumeStore: VideoPlaylistResumeStore,
    private val notificationHub: NotificationHub,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = VideoPlayerAppHomeScreen::class.java

    private fun defaultVideoDirectory(): File {
        val configured = File(FileManagerSettingsOverridesRepo.config[FileManagerSettings.defaultBrowseFolder])
        return if (configured.isDirectory) configured else File("/home/stefan/BMW/fileManTest/")
    }

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = { params ->
        val coroutineScope = rememberCoroutineScope()

        fun launchVideoOrPlaylistFile(file: File) {
            coroutineScope.launch {
                actionRouter.launch(
                    subject = ActionSubject.FileManagerFile(
                        file = file,
                        allowModify = FileManagerSettingsOverridesRepo.config[FileManagerSettings.allowFilesystemModification],
                    ),
                    verb = ActionVerb.VIEW,
                    recipient = ActionRecipient.VIDEO_PLAYER,
                )
            }
        }

        fun launchFolderAsPlaylist(folder: File) {
            val playlist = playlistRepository.buildFolderPlaylist(folder, mimeTools)
            if (playlist.items.isEmpty()) {
                notificationHub.postNotificationBackground(
                    Notification(
                        image = Notification.NotificationImage.ALERT_TRIANGLE,
                        topText = "No Videos Found",
                        contentText = "${folder.name} contains no playable video files",
                    )
                )
                return
            }
            val (resumed, initialSliderPos) = resumeStore.applyResume(playlist)
            VideoPlayerScreen.openWithPlaylist(
                navigationNodeTraverser = navigationNodeTraverser,
                playlist = resumed,
                initialSliderPos = initialSliderPos,
            )
        }

        // Preserve legacy IncomingResult handling if any caller still uses openForFileSelection without onResult.
        val selectedFile = fileSelectionResultHelper.parseSelectedFile(params)
        LaunchedEffect(selectedFile) {
            if (selectedFile != null) {
                navigationNodeTraverser.consumeIncomingResult()
                launchVideoOrPlaylistFile(selectedFile)
            }
        }

        Column(
            Modifier.fillMaxSize()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
        ) {
            BmwSingleLineHeader("Video Player")

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(Res.drawable.snoot_video_banner),
                    contentDescription = "Snoot and Pudgy watching a projected Starry Night movie",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            HalfScreenMenu.BottomHalfTwoColumn(
                modifier = Modifier.fillMaxWidth(),
                leftItems = listOf(
                    TextMenuItem(
                        "Go Back",
                        onClicked = { navigationNodeTraverser.goBack() }
                    ),
                    TextMenuItem(
                        "Playlists...",
                        onClicked = {
                            VideoPlaylistEditorScreen.openPlaylistsManager(navigationNodeTraverser)
                        }
                    ),
                ),
                rightItems = listOf(
                    TextMenuItem(
                        "Open Video File...",
                        onClicked = {
                            val dir = defaultVideoDirectory()
                            navigationNodeTraverser.navigateToNodeWithParameters(
                                FileManagerScreen::class.java,
                                FileManagerScreenOpenParameters(
                                    openMode = OpenMode.SELECT_FILE,
                                    baseDirectory = dir,
                                    openDirectory = dir,
                                    fileFilter = Filter.Videos,
                                    onResult = { result ->
                                        if (result is FileManagerScreenResult.FileManagerScreenResultForSelectFile.FileSelected) {
                                            launchVideoOrPlaylistFile(result.file)
                                        }
                                    },
                                ),
                            )
                        }
                    ),
                    TextMenuItem(
                        "Play Folder...",
                        onClicked = {
                            val dir = defaultVideoDirectory()
                            navigationNodeTraverser.navigateToNodeWithParameters(
                                FileManagerScreen::class.java,
                                FileManagerScreenOpenParameters(
                                    openMode = OpenMode.SELECT_FOLDER_LOCATION,
                                    baseDirectory = dir,
                                    openDirectory = dir,
                                    fileFilter = Filter.Videos,
                                    onResult = { result ->
                                        if (result is FileManagerScreenResult.FileManagerScreenResultForSelectFolder.FolderSelected) {
                                            launchFolderAsPlaylist(result.directory)
                                        }
                                    },
                                ),
                            )
                        }
                    ),
                    TextMenuItem(
                        "Open Playlist...",
                        onClicked = {
                            val dir = defaultVideoDirectory()
                            navigationNodeTraverser.navigateToNodeWithParameters(
                                FileManagerScreen::class.java,
                                FileManagerScreenOpenParameters(
                                    openMode = OpenMode.SELECT_FILE,
                                    baseDirectory = dir,
                                    openDirectory = dir,
                                    fileFilter = Filter.Playlists,
                                    onResult = { result ->
                                        if (result is FileManagerScreenResult.FileManagerScreenResultForSelectFile.FileSelected) {
                                            launchVideoOrPlaylistFile(result.file)
                                        }
                                    },
                                ),
                            )
                        }
                    ),
                )
            )
        }
    }
}
