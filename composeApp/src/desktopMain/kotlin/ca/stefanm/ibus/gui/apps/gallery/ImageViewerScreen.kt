package ca.stefanm.ibus.gui.apps.gallery

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonPriority
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.gallery.impl.GalleryPhotoHelper
import ca.stefanm.ibus.gui.apps.gallery.impl.ImageViewerToolbars
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.poi.PoiRepository
import ca.stefanm.ibus.gui.map.widget.MapScale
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
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.javadocmd.simplelatlng.LatLng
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
    description = "Displays a single image, slideshow slide, or async paged photo sequence full-bleed with memory-safe decoding, toggleable toolbar overlay, info bar, and metadata side pane",
    navigatesTo = [
        ScreenDoc.NavigateTo(MapScreen::class, linkDescription = "Show on Map"),
        ScreenDoc.NavigateTo(VideoPlayerScreen::class, linkDescription = "Play Video"),
    ]
)
@ScreenDoc.RequiresParameters(
    parameterType = ImageViewerScreen.ImageViewerScreenOpenParameters::class,
    reason = "Needs the image File, bytes, slideshow entry, or paged photo sequence to display",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("imageViewerPhotoInfo")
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
    private val actionRouter: ActionRouter,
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

        fun openForSequence(
            navigationNodeTraverser: NavigationNodeTraverser,
            parameters: ImageViewerScreenOpenParameters.PagedSequence
        ) {
            if (parameters.count <= 0) return
            navigationNodeTraverser.navigateToNodeWithParameters(
                ImageViewerScreen::class.java,
                parameters
            )
        }
    }

    /** Generic metadata descriptor for an item in [ImageViewerScreenOpenParameters.PagedSequence]. */
    data class PhotoItemMetadata(
        val title: String,
        val infoBarText: String,
        val detailLines: List<String> = emptyList(),
        val location: LatLng? = null,
        val mapSubtitle: String? = null,
        /** True when this sequence item is a video whose static preview thumbnail is shown (#285). */
        val isVideo: Boolean = false,
        /** Optional compact duration label (e.g. `"0:18"`) shown on the Play Video badge. */
        val videoDurationLabel: String? = null,
        /** Optional knob/click action that launches video playback for this item (#285). */
        val onPlayVideo: (() -> Unit)? = null,
    )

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

        /**
         * Generic paged sequence of async-loaded photos (e.g. Immich library/album, Matrix gallery)
         * with Prev/Next navigation, optional placeholder bitmap, background prefetch, bottom
         * info bar, and detailed metadata side pane.
         */
        data class PagedSequence(
            val count: Int,
            val initialIndex: Int = 0,
            val sourceTitle: String = "",
            val showInfoByDefault: Boolean = true,
            val getCachedPlaceholder: (index: Int) -> ImageBitmap? = { null },
            val loadImageBitmap: suspend (index: Int) -> ImageBitmap?,
            val prefetch: (suspend (index: Int) -> Unit)? = null,
            val metadataAt: (index: Int) -> PhotoItemMetadata,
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

        if (openParameters is ImageViewerScreenOpenParameters.PagedSequence && openParameters.count <= 0) {
            LaunchedEffect(Unit) { navigationNodeTraverser.goBack() }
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
            is ImageViewerScreenOpenParameters.PagedSequence -> null
        }

        val pagedParams = openParameters as? ImageViewerScreenOpenParameters.PagedSequence
        var pagedIndex by remember(pagedParams) {
            mutableIntStateOf(
                if (pagedParams != null) pagedParams.initialIndex.coerceIn(0, pagedParams.count - 1) else 0
            )
        }
        val pagedHasPrev = pagedParams != null && pagedIndex > 0
        val pagedHasNext = pagedParams != null && pagedIndex < pagedParams.count - 1
        val pagedMetadata = pagedParams?.metadataAt?.invoke(pagedIndex)

        // Start full-bleed (chrome hidden) on WIDE TV displays so photos shine immediately;
        // press knob or click to reveal controls.
        var overlayVisible by remember(openParameters, displayMetrics.layoutClass) {
            mutableStateOf(displayMetrics.layoutClass != DisplayLayoutClass.WIDE)
        }
        var showInfo by remember(openParameters) {
            mutableStateOf(pagedParams?.showInfoByDefault ?: false)
        }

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

        // Async bitmap loader + adjacent prefetch for PagedSequence.
        var pagedBitmap by remember(pagedParams, pagedIndex) {
            mutableStateOf<ImageBitmap?>(pagedParams?.getCachedPlaceholder?.invoke(pagedIndex))
        }
        var pagedLoading by remember(pagedParams, pagedIndex) {
            mutableStateOf(pagedParams != null && pagedBitmap == null)
        }
        LaunchedEffect(pagedParams, pagedIndex) {
            if (pagedParams != null) {
                val loaded = pagedParams.loadImageBitmap(pagedIndex)
                if (loaded != null) {
                    pagedBitmap = loaded
                }
                pagedLoading = false

                pagedParams.prefetch?.let { prefetcher ->
                    if (pagedIndex + 1 < pagedParams.count) {
                        launch { prefetcher(pagedIndex + 1) }
                    }
                    if (pagedIndex - 1 >= 0) {
                        launch { prefetcher(pagedIndex - 1) }
                    }
                }
            }
        }

        val coroutineScope = rememberCoroutineScope()

        // Claim steering-wheel/radio Prev/NextTrack through TrackButtonArbiter while viewing
        // a slideshow or paged sequence with chrome hidden so background MPD/Bluetooth does not skip tracks.
        RegisterTrackButtonHandler(
            arbiter = trackButtonArbiter,
            name = TAG,
            priority = TrackButtonPriority.FOREGROUND_APP,
            enabled = !overlayVisible && (
                openParameters is ImageViewerScreenOpenParameters.SlideShow ||
                    openParameters is ImageViewerScreenOpenParameters.PagedSequence
                ),
            onNext = {
                when (openParameters) {
                    is ImageViewerScreenOpenParameters.SlideShow -> {
                        if (openParameters.hasNext()) {
                            coroutineScope.launch { openParameters.onImageNavigateForward(false) }
                        }
                    }
                    is ImageViewerScreenOpenParameters.PagedSequence -> {
                        if (pagedIndex < openParameters.count - 1) pagedIndex++
                    }
                    else -> {}
                }
            },
            onPrev = {
                when (openParameters) {
                    is ImageViewerScreenOpenParameters.SlideShow -> {
                        if (openParameters.hasPrev()) {
                            coroutineScope.launch { openParameters.onImageNavigateBackward() }
                        }
                    }
                    is ImageViewerScreenOpenParameters.PagedSequence -> {
                        if (pagedIndex > 0) pagedIndex--
                    }
                    else -> {}
                }
            },
        )

        // When chrome is hidden (TV presentation): knob press reveals toolbar, Menu exits,
        // and in SlideShow / PagedSequence mode knob turns step Next/Prev.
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
                            when (openParameters) {
                                is ImageViewerScreenOpenParameters.SlideShow -> {
                                    if (event.direction == InputEvent.NavKnobTurned.Direction.RIGHT) {
                                        if (openParameters.hasNext()) openParameters.onImageNavigateForward(false)
                                    } else {
                                        if (openParameters.hasPrev()) openParameters.onImageNavigateBackward()
                                    }
                                }
                                is ImageViewerScreenOpenParameters.PagedSequence -> {
                                    if (event.direction == InputEvent.NavKnobTurned.Direction.RIGHT) {
                                        if (pagedIndex < openParameters.count - 1) pagedIndex++
                                    } else {
                                        if (pagedIndex > 0) pagedIndex--
                                    }
                                }
                                else -> {}
                            }
                        }
                        else -> {}
                    }
                }
            }
        }

        fun photoLocationSubject(meta: PhotoItemMetadata, loc: LatLng): ActionSubject.LocationWithName =
            ActionSubject.LocationWithName(
                location = loc,
                name = meta.title,
                subtitle = meta.mapSubtitle,
            )

        fun openPhotoMapPreviewSidePane(
            meta: PhotoItemMetadata,
            loc: LatLng,
            onReturnToInfo: () -> Unit,
        ) {
            val photoPoi = PoiRepository.Poi(
                name = meta.title,
                location = loc,
                icon = PoiRepository.Poi.PoiIcon.ColoredCircle(color = Color.Magenta),
                isVisible = true,
            )
            val locationSubject = photoLocationSubject(meta, loc)
            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.LatLngDetailSidePanelMenu(
                    title = meta.title,
                    poi = photoPoi,
                    centerCrossHairsVisible = true,
                    mapScale = MapScale.METERS_400,
                    buttons = listOf(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = { onReturnToInfo() },
                        ),
                        TextMenuItem(
                            title = "Show on Map",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                actionRouter.launch(
                                    subject = locationSubject,
                                    verb = ActionVerb.VIEW,
                                    recipient = ActionRecipient.MAP,
                                )
                            },
                        ),
                    ),
                )
            }
        }

        @ScreenDoc.SubScreen(
            screenName = "imageViewerPhotoInfo",
            paneDescription = "Photo details side pane showing full-width metadata, Map Preview (LatLngDetailSidePanelMenu) & location actions when GPS coordinates are present, and Hide/Show Info Bar",
        )
        fun openPhotoInfoSidePane(meta: PhotoItemMetadata) {
            val loc = meta.location
            val buttons = buildList {
                meta.onPlayVideo?.let { playVideo ->
                    add(
                        TextMenuItem(
                            title = "▶ Play Video",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                playVideo()
                            },
                        )
                    )
                }
                if (loc != null) {
                    add(
                        TextMenuItem(
                            title = "Map Preview...",
                            onClicked = {
                                openPhotoMapPreviewSidePane(
                                    meta = meta,
                                    loc = loc,
                                    onReturnToInfo = { openPhotoInfoSidePane(meta) },
                                )
                            },
                        )
                    )
                    val locationSubject = photoLocationSubject(meta, loc)
                    actionRouter.availableActions(locationSubject).forEach { action ->
                        add(
                            TextMenuItem(
                                title = action.label,
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    action.invoke()
                                },
                            )
                        )
                    }
                }
                add(
                    TextMenuItem(
                        title = if (showInfo) "Hide Info Bar" else "Show Info Bar",
                        onClicked = {
                            showInfo = !showInfo
                            modalMenuService.closeSidePaneOverlay(true)
                        },
                    )
                )
            }

            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Photo Info",
                    tag = "$TAG:Info",
                    onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                    text = {
                        InfoLabel(meta.title, FontWeight.Bold)
                        meta.detailLines.forEach { line -> InfoLabel(line) }
                    },
                    buttons = buttons,
                )
            }
        }

        val platformContext = LocalPlatformContext.current
        val theme = ThemeWrapper.ThemeHandle.current

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable { overlayVisible = !overlayVisible },
            contentAlignment = Alignment.Center,
        ) {
            if (pagedParams != null) {
                val bmp = pagedBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = pagedMetadata?.title ?: "Image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = if (pagedLoading) "Loading preview..." else "Preview unavailable",
                        color = theme.colors.textMenuColorAccent,
                        fontSize = theme.bigItem.fontSize,
                    )
                }
                if (pagedMetadata?.isVideo == true) {
                    val playLabel = buildString {
                        append("▶ Play Video")
                        pagedMetadata.videoDurationLabel?.takeIf { it.isNotBlank() }?.let {
                            append(" (")
                            append(it)
                            append(")")
                        }
                    }
                    val playAction = pagedMetadata.onPlayVideo
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .border(1.dp, theme.colors.selectedColor, RoundedCornerShape(6.dp))
                            .then(if (playAction != null) Modifier.clickable { playAction() } else Modifier)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = playLabel,
                            color = Color.White,
                            fontSize = theme.smallItem.fontSize,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else {
                val modelData: Any = when (openParameters) {
                    is ImageViewerScreenOpenParameters.SingleBytes -> openParameters.bytes
                    is ImageViewerScreenOpenParameters.SingleFile -> openParameters.image
                    is ImageViewerScreenOpenParameters.SlideShow -> openParameters.image
                    is ImageViewerScreenOpenParameters.PagedSequence -> Unit
                }
                val imageRequest = remember(modelData, decodeWidth, decodeHeight) {
                    ImageRequest.Builder(platformContext)
                        .data(modelData)
                        .size(decodeWidth, decodeHeight)
                        .build()
                }
                AsyncImage(
                    modifier = Modifier.fillMaxSize(),
                    model = imageRequest,
                    contentScale = ContentScale.Fit,
                    contentDescription = activeFile?.name ?: "Image",
                )
            }

            when {
                openParameters is ImageViewerScreenOpenParameters.SlideShow -> {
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
                }
                pagedParams != null && overlayVisible -> {
                    val playVideoAction = pagedMetadata?.onPlayVideo
                    key(pagedHasPrev, pagedHasNext, playVideoAction != null) {
                        val knobState = setupListener(knobListenerServiceMain, logger, TAG)
                        Box(Modifier.align(Alignment.TopCenter)) {
                            ImageViewerToolbars.PagedToolbar(
                                knobState = knobState,
                                hasPrev = pagedHasPrev,
                                hasNext = pagedHasNext,
                                onPrev = { if (pagedIndex > 0) pagedIndex-- },
                                onNext = { if (pagedIndex < pagedParams.count - 1) pagedIndex++ },
                                onExit = { navigationNodeTraverser.goBack() },
                                showInfo = showInfo,
                                onInfoClicked = {
                                    val meta = pagedParams.metadataAt(pagedIndex)
                                    if (!showInfo) {
                                        showInfo = true
                                    } else if (meta.detailLines.isNotEmpty()) {
                                        openPhotoInfoSidePane(meta)
                                    } else {
                                        showInfo = false
                                    }
                                },
                                onHideOverlay = { overlayVisible = false },
                                onPlayVideo = playVideoAction,
                            )
                        }
                    }
                }
                overlayVisible -> {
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
            }

            if (showInfo) {
                val infoCaption: String? = when {
                    pagedParams != null && pagedMetadata != null -> {
                        val prefix = buildString {
                            if (pagedParams.sourceTitle.isNotBlank()) {
                                append(pagedParams.sourceTitle)
                                append(" · ")
                            }
                            append("${pagedIndex + 1}/${pagedParams.count}")
                        }
                        if (pagedMetadata.infoBarText.isNotBlank()) {
                            "$prefix · ${pagedMetadata.infoBarText}"
                        } else {
                            prefix
                        }
                    }
                    activeFile != null -> GalleryPhotoHelper.formatPhotoInfo(
                        file = activeFile,
                        dimensions = photoDimensions,
                    )
                    else -> null
                }
                if (infoCaption != null) {
                    ImageViewerToolbars.PhotoInfoBar(
                        infoText = infoCaption,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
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
