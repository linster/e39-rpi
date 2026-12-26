package ca.stefanm.ibus.gui.apps.videoPlayer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenFileSelectionResultHelper
import ca.stefanm.ibus.gui.apps.fileManager.impl.settings.FileManagerSettings
import ca.stefanm.ibus.gui.apps.fileManager.impl.settings.FileManagerSettingsOverridesRepo
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.HalfScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import java.io.File
import javax.inject.Inject

@ScreenDoc(
    screenName = "VideoPlayerAppHomeScreen",
    description = "Home screen for the video player app; opens the file picker and launches video playback",
    navigatesTo = [
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "Open File Picker"),
        ScreenDoc.NavigateTo(VideoPlayerScreen::class, linkDescription = "Play selected video"),
        ScreenDoc.NavigateTo(VideoTranscodeScreen::class, linkDescription = "Shrink large video"),
    ]
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class VideoPlayerAppHomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val logger : Logger,
    private val fileSelectionResultHelper: FileManagerScreenFileSelectionResultHelper,
    private val actionRouter: ActionRouter,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = VideoPlayerAppHomeScreen::class.java

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = { params ->

        val selectedFile = fileSelectionResultHelper.parseSelectedFile(params)

        LaunchedEffect(selectedFile) {
            if (selectedFile != null) {
                navigationNodeTraverser.consumeIncomingResult()
                actionRouter.launch(
                    subject = ActionSubject.FileManagerFile(
                        file = selectedFile,
                        allowModify = FileManagerSettingsOverridesRepo.config[FileManagerSettings.allowFilesystemModification],
                    ),
                    verb = ActionVerb.VIEW,
                    recipient = ActionRecipient.VIDEO_PLAYER,
                )
            }
        }

        Column(
            Modifier.fillMaxSize()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
        ) {

            BmwSingleLineHeader("Video Player")

            HalfScreenMenu.BottomHalfTwoColumn(
                modifier = Modifier.fillMaxHeight(),
                leftItems = listOf(
                    TextMenuItem(
                        "Go Back",
                        onClicked = { navigationNodeTraverser.goBack() }
                    )
                ),
                rightItems = listOf(
                    TextMenuItem(
                        "Open File Picker",
                        onClicked = {
                            FileManagerScreen.openForFileSelection(
                                navigationNodeTraverser,
                                baseDirectory = File("/home/stefan/BMW/fileManTest/"),
                                filter = Filter.Videos
                            )
                        }
                    )

                )
            )
        }



    }
}