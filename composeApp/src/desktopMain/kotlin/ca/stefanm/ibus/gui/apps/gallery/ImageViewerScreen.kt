package ca.stefanm.ibus.gui.apps.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.layout.ContentScale
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonPriority
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.gallery.impl.GalleryPhotoHelper
import ca.stefanm.ibus.gui.apps.gallery.impl.ImageViewerToolbars
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.RegisterTrackButtonHandler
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Named
import kotlin.time.Duration

@ScreenDoc(
    screenName = "ImageViewerScreen",
    description = "Displays a single image or slideshow slide full-bleed with memory-safe decoding, toggleable toolbar overlay, and metadata info",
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
    private val bottomBarController: BottomBarController,
    private val trackButtonArbiter: TrackButtonArbiter,
) : NavigationNode<Nothing> {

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
            parameters: ImageViewerScreenOpenParameters.SlideShow
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ImageViewerScreen::class.java,
                parameters
            )
        }
    }

    sealed interface ImageViewerScreenOpenParameters {
        /** Open one file in the image viewer. */
        data class SingleFile(
            val image: File
        ) : ImageViewerScreenOpenParameters

        /** Image bytes are provided in the args (no file saved). */
        data class SingleBytes(
            val bytes: ByteArray
        ) : ImageViewerScreenOpenParameters {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (javaClass != other?.javaClass) return false
                other as SingleBytes
                return bytes.contentEquals(other.bytes)
            }

            override fun hashCode(): Int = bytes.contentHashCode()
        }

        /** Image is opened as part of `SlideshowService`. */
        data class SlideShow(
            val image: File,
            val hasNext: () -> Boolean,
            val hasPrev: () -> Boolean,
            val onImageNavigateForward: (requestFromAutoAdvance: Boolean) -> Unit = {},
            val onImageNavigateBackward: () -> Unit = {},
            val onEndSlideshowRequested: () -> Unit = {},
            val wasStartedWithAutoAdvance: Boolean,
            val advanceAfterDuration: Duration,
            val onPauseAutoAdvanceRequested: () -> Unit = {},
            val onResumeAutoAdvanceRequested: () -> Unit = {}
        ) : ImageViewerScreenOpenParameters
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ImageViewerScreen::class.java

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = content@{ params ->

        if (params == null) {
            notificationHub.postNotificationBackground(
                Notification(
                    topText = "No image selected",
                    contentText = "You must select a picture to view"
                )
            )
            navigationNodeTraverser.goBack()
            return@content
        }

        val openParameters = params.requestParameters as? ImageViewerScreenOpenParameters
        if (openParameters == null) {
            logger.w(TAG, "Invalid parameters given")
            return@content
        }

        val displayMetrics = LocalDisplayMetrics.current
        val (decodeWidth, decodeHeight) = remember(displayMetrics.targetWidthPx, displayMetrics.targetHeightPx) {
            GalleryPhotoHelper.targetDecodeSizePx(displayMetrics)
        }

        val activeFile: File? = when (openParameters) {
            is ImageViewerScreenOpenParameters.SingleFile -> openParameters.image
            is ImageViewerScreenOpenParameters.SlideShow -> openParameters.image
            is ImageViewerScreenOpenParameters.SingleBytes -> null
        }

        // Start full-bleed (chrome hidden) on WIDE TV displays so photos shine immediately;
        // press knob or click to reveal controls.
        var overlayVisible by remember(openParameters, displayMetrics.layoutClass) {
            mutableStateOf(displayMetrics.layoutClass != DisplayLayoutClass.WIDE)
        }
        var showInfo by remember(openParameters) { mutableStateOf(false) }

        if (openParameters !is ImageViewerScreenOpenParameters.SlideShow) {
            bottomBarController.HideBottomPanelWhileInComposition()
        }

        var photoDimensions by remember(activeFile) { mutableStateOf<Pair<Int, Int>?>(null) }
        LaunchedEffect(activeFile, showInfo) {
            photoDimensions = if (showInfo && activeFile != null) {
                withContext(Dispatchers.IO) { GalleryPhotoHelper.readImageDimensions(activeFile) }
            } else {
                null
            }
        }

        val coroutineScope = rememberCoroutineScope()

        // Claim steering-wheel/radio Prev/NextTrack through TrackButtonArbiter while viewing
        // a slideshow with chrome hidden so background MPD/Bluetooth does not also skip tracks.
        RegisterTrackButtonHandler(
            arbiter = trackButtonArbiter,
            name = TAG,
            priority = TrackButtonPriority.FOREGROUND_APP,
            enabled = !overlayVisible && openParameters is ImageViewerScreenOpenParameters.SlideShow,
            onNext = {
                if (openParameters is ImageViewerScreenOpenParameters.SlideShow && openParameters.hasNext()) {
                    coroutineScope.launch { openParameters.onImageNavigateForward(false) }
                }
            },
            onPrev = {
                if (openParameters is ImageViewerScreenOpenParameters.SlideShow && openParameters.hasPrev()) {
                    coroutineScope.launch { openParameters.onImageNavigateBackward() }
                }
            },
        )

        // When chrome is hidden (TV presentation): knob press reveals toolbar, Menu exits,
        // and in SlideShow mode knob turns delegate to SlideshowService.
        // filterEvents = false is required so BMBTMenuPressed reaches this collector.
        LaunchedEffect(overlayVisible, openParameters) {
            if (!overlayVisible) {
                knobListenerServiceMain.knobTurnEvents(filterEvents = false).collect { event ->
                    when (event) {
                        is InputEvent.NavKnobPressed -> overlayVisible = true
                        is InputEvent.BMBTMenuPressed -> {
                            if (openParameters is ImageViewerScreenOpenParameters.SlideShow) {
                                openParameters.onEndSlideshowRequested()
                            } else {
                                navigationNodeTraverser.goBack()
                            }
                        }
                        is InputEvent.NavKnobTurned -> {
                            if (openParameters is ImageViewerScreenOpenParameters.SlideShow) {
                                if (event.direction == InputEvent.NavKnobTurned.Direction.RIGHT) {
                                    if (openParameters.hasNext()) openParameters.onImageNavigateForward(false)
                                } else {
                                    if (openParameters.hasPrev()) openParameters.onImageNavigateBackward()
                                }
                            }
                        }
                        else -> {}
                    }
                }
            }
        }

        val platformContext = LocalPlatformContext.current
        val modelData: Any = when (openParameters) {
            is ImageViewerScreenOpenParameters.SingleBytes -> openParameters.bytes
            is ImageViewerScreenOpenParameters.SingleFile -> openParameters.image
            is ImageViewerScreenOpenParameters.SlideShow -> openParameters.image
        }
        val imageRequest = remember(modelData, decodeWidth, decodeHeight) {
            ImageRequest.Builder(platformContext)
                .data(modelData)
                .size(decodeWidth, decodeHeight)
                .build()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable { overlayVisible = !overlayVisible },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                modifier = Modifier.fillMaxSize(),
                model = imageRequest,
                contentScale = ContentScale.Fit,
                contentDescription = activeFile?.name ?: "Image",
            )

            if (openParameters is ImageViewerScreenOpenParameters.SlideShow) {
                var isSlideshowRunning by remember(openParameters) {
                    mutableStateOf(openParameters.wasStartedWithAutoAdvance)
                }

                LaunchedEffect(isSlideshowRunning, openParameters.image) {
                    if (isSlideshowRunning) {
                        delay(openParameters.advanceAfterDuration)
                        openParameters.onImageNavigateForward(true)
                    }
                }

                if (overlayVisible) {
                    val knobState = setupListener(knobListenerServiceMain, logger, TAG)
                    Box(Modifier.align(Alignment.TopCenter)) {
                        ImageViewerToolbars.SlideShowToolbar(
                            knobState = knobState,
                            params = openParameters.copy(
                                onPauseAutoAdvanceRequested = {
                                    openParameters.onPauseAutoAdvanceRequested()
                                    isSlideshowRunning = false
                                },
                                onResumeAutoAdvanceRequested = {
                                    openParameters.onResumeAutoAdvanceRequested()
                                    isSlideshowRunning = true
                                }
                            ),
                            onHideOverlay = { overlayVisible = false },
                        )
                    }
                }
            } else if (overlayVisible) {
                val knobState = setupListener(knobListenerServiceMain, logger, TAG)
                Box(Modifier.align(Alignment.TopCenter)) {
                    ImageViewerToolbars.SingleToolbar(
                        knobState = knobState,
                        onExit = { navigationNodeTraverser.goBack() },
                        showInfo = showInfo,
                        onToggleInfo = if (activeFile != null) {
                            { showInfo = !showInfo }
                        } else null,
                        onHideOverlay = { overlayVisible = false },
                    )
                }
            }

            if (showInfo && activeFile != null) {
                val caption = GalleryPhotoHelper.formatPhotoInfo(
                    file = activeFile,
                    dimensions = photoDimensions,
                )
                ImageViewerToolbars.PhotoInfoBar(
                    infoText = caption,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    @Composable
    fun GrossSlideshowViewerStub(openParameters: ImageViewerScreenOpenParameters) {
        if (openParameters is ImageViewerScreenOpenParameters.SlideShow) {
            FullScreenMenu.OneColumn(
                listOf(
                    TextMenuItem("Empty item", onClicked = {}),
                    TextMenuItem("Filename: ${openParameters.image}", isSelectable = false, onClicked = {}),
                    TextMenuItem("Navigate Forward...", onClicked = { openParameters.onImageNavigateForward(false) }),
                    TextMenuItem("Navigate backward...", onClicked = { openParameters.onImageNavigateBackward() }),
                    TextMenuItem("End Slideshow", onClicked = { openParameters.onEndSlideshowRequested() }),
                    TextMenuItem("Pause Auto Advance", onClicked = { openParameters.onPauseAutoAdvanceRequested() }),
                    TextMenuItem("Resume Auto Advance", onClicked = { openParameters.onResumeAutoAdvanceRequested() }),
                )
            )
        }
    }
}
