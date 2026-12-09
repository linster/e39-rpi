package ca.stefanm.ibus.gui.apps.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.gui.apps.gallery.impl.GalleryPhotoHelper
import ca.stefanm.ibus.gui.apps.gallery.impl.ImageViewerToolbars
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import java.io.File
import javax.inject.Inject
import javax.inject.Named
import kotlin.time.Duration

@ScreenDoc(
    screenName = "ImageViewerScreen",
    description = "Displays a single image or slideshow image with zoom controls and metadata",
    navigatesTo = []
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class ImageViewerScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,

    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val notificationHub: NotificationHub,
    private val modalMenuService: ModalMenuService,
    private val bottomBarController: BottomBarController
) : NavigationNode<Nothing> {

    // Just show one image with some zoom controls, information, etc.
    // Can be called from the slide show app

    companion object {
        const val TAG = "ImageViewerScreen"

        fun openForBrowse(
            navigationNodeTraverser: NavigationNodeTraverser,
            file: File
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ImageViewerScreen::class.java,
                ImageViewerScreenOpenParameters.SingleFile(
                    image = file
                )
            )
        }
        fun openForImageInSlideShow(
            navigationNodeTraverser: NavigationNodeTraverser,
            parameters : ImageViewerScreenOpenParameters.SlideShow
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ImageViewerScreen::class.java,
                parameters
            )
        }
    }

    sealed interface ImageViewerScreenOpenParameters {
        /* Open one file in the image viewer */
        data class SingleFile(
            val image : File
        ) : ImageViewerScreenOpenParameters

        /* Image bytes are provided in the args (no file saved) */
        data class SingleBytes(
            val bytes : ByteArray
        ) : ImageViewerScreenOpenParameters {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (javaClass != other?.javaClass) return false

                other as SingleBytes

                if (!bytes.contentEquals(other.bytes)) return false

                return true
            }

            override fun hashCode(): Int {
                return bytes.contentHashCode()
            }
        }

        /* Image is opened part of a slideshow */
        data class SlideShow(
            val image : File,
            val hasNext : () -> Boolean,
            val hasPrev : () -> Boolean,
            val onImageNavigateForward : (requestFromAutoAdvance : Boolean) -> Unit = {},
            val onImageNavigateBackward : () -> Unit = {},
            val onEndSlideshowRequested : () -> Unit = {},
            /** Don't allow a slideshow that wasn't started with a slide duration to resume auto advance */
            val wasStartedWithAutoAdvance : Boolean,
            val advanceAfterDuration : Duration,
            // Also call these so the bottom bar is updated.
            val onPauseAutoAdvanceRequested : () -> Unit = {},
            val onResumeAutoAdvanceRequested : () -> Unit = {}
        ) : ImageViewerScreenOpenParameters
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ImageViewerScreen::class.java

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = content@ { params ->

        if (params == null) {
            notificationHub.postNotificationBackground(Notification(
                topText = "No image selected",
                contentText = "You must select a picture to view"
            ))
            navigationNodeTraverser.goBack()
            return@content
        }

        val openParameters = params.requestParameters as? ImageViewerScreenOpenParameters
        if (openParameters == null) {
            logger.w(TAG, "Invalid parameters given")
            return@content
        }

        val knobState =setupListener(
            knobListenerServiceMain,
            logger,
            TAG
        )

        Column(
            Modifier.fillMaxSize().background(Color.Black)
        ) {
            if (openParameters is ImageViewerScreenOpenParameters.SlideShow) {
                var isSlideshowRunning by remember { mutableStateOf(openParameters.wasStartedWithAutoAdvance) }

                LaunchedEffect( isSlideshowRunning) {
                    if (isSlideshowRunning) {
                        delay(openParameters.advanceAfterDuration)
                        openParameters.onImageNavigateForward(true)
                    }
                }

                ImageViewerToolbars.SlideShowToolbar(
                    knobState,
                    openParameters.copy(
                        onPauseAutoAdvanceRequested = {
                            openParameters.onPauseAutoAdvanceRequested()
                            isSlideshowRunning = false
                        },
                        onResumeAutoAdvanceRequested = {
                            openParameters.onResumeAutoAdvanceRequested()
                            isSlideshowRunning = true
                        }
                    )
                )
            } else {
                ImageViewerToolbars.SingleToolbar(
                    knobState,
                    onExit = {
                        navigationNodeTraverser.goBack()
                    }
                )
            }

            if (openParameters !is ImageViewerScreenOpenParameters.SlideShow) {
                bottomBarController.HideBottomPanelWhileInComposition()
            }

            val displayMetrics = LocalDisplayMetrics.current
            val (decodeW, decodeH) = remember(displayMetrics.targetWidthPx, displayMetrics.targetHeightPx) {
                GalleryPhotoHelper.targetDecodeSizePx(displayMetrics)
            }
            val platformContext = LocalPlatformContext.current
            val modelData: Any = when (openParameters) {
                is ImageViewerScreenOpenParameters.SingleBytes -> openParameters.bytes
                is ImageViewerScreenOpenParameters.SingleFile -> openParameters.image
                is ImageViewerScreenOpenParameters.SlideShow -> openParameters.image
            }
            val imageRequest = remember(modelData, decodeW, decodeH) {
                ImageRequest.Builder(platformContext)
                    .data(modelData)
                    .size(decodeW, decodeH)
                    .build()
            }

            AsyncImage(
                modifier = Modifier.weight(2F, true).align(Alignment.CenterHorizontally),
                model = imageRequest,
                contentDescription = openParameters.toString()
            )
        }

    }

    //This was just for prototyping the slideshow service.
    @Composable
    fun GrossSlideshowViewerStub(openParameters: ImageViewerScreenOpenParameters) {
        if (openParameters is ImageViewerScreenOpenParameters.SlideShow) {
            //Quick and dirty draw some buttons
            FullScreenMenu.OneColumn(
                listOf(
                    TextMenuItem(
                        "Empty item", //Hack because legacy menus break if the first item isn't clickable
                        onClicked = {}
                    ),
                    TextMenuItem(
                        "Filename: ${openParameters.image}",
                        isSelectable = false,
                        onClicked = {}
                    ),
                    TextMenuItem(
                        "Navigate Forward...",
                        onClicked = { openParameters.onImageNavigateForward(false) }
                    ),
                    TextMenuItem(
                        "Navigate backward...",
                        onClicked = { openParameters.onImageNavigateBackward() }
                    ),
                    TextMenuItem(
                        "End Slideshow",
                        onClicked = { openParameters.onEndSlideshowRequested() }
                    ),
                    TextMenuItem(
                        "Pause Auto Advance",
                        onClicked = { openParameters.onPauseAutoAdvanceRequested() }
                    ),
                    TextMenuItem(
                        "Resume Auto Advance",
                        onClicked = { openParameters.onResumeAutoAdvanceRequested() }
                    )
                )
            )
        }

    }
}