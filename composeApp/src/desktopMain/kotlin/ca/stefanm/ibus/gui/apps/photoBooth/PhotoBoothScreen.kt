package ca.stefanm.ibus.gui.apps.photoBooth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen
import ca.stefanm.ibus.gui.apps.gallery.PhotoCollectionGridScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichSettingsScreen
import ca.stefanm.ibus.gui.apps.photoBooth.repo.BurstModeOption
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CameraDeviceInfo
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CameraRepository
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CameraResolutionPreset
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CameraSessionState
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CapturedPhotoBatch
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CountdownTimerOption
import ca.stefanm.ibus.gui.apps.photoBooth.repo.V4l2CameraTools
import ca.stefanm.ibus.gui.docs.PhotoBoothScreenDocPartition
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenBlankInhibitor
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.immich.ImmichSettingsRepository
import ca.stefanm.ibus.lib.immich.ImmichUploadQueue
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.imageio.ImageIO
import javax.inject.Inject
import javax.inject.Named

/**
 * 100% knob-controlled (no touchscreen required) Photo Booth camera app backed by Kotlin Kamera
 * (`CameraRepository`), with automatic exposure & autofocus, countdown timer, burst strips, and
 * post-capture Keep/Retake/Delete review (#231).
 */
@ScreenDoc(
    screenName = "PhotoBoothScreen",
    description = "Knob-controlled camera and photo booth viewfinder with auto-focus, auto-exposure, countdown timer, post-capture review, and Immich upload (#231, #232)",
    navigatesTo = [
        ScreenDoc.NavigateTo(PhotoCollectionGridScreen::class, linkDescription = "Open Photo Booth Grid"),
        ScreenDoc.NavigateTo(AutoSlideshowScreen::class, linkDescription = "Play Photo Booth Slideshow"),
        ScreenDoc.NavigateTo(ImmichSettingsScreen::class, linkDescription = "Configure Immich Upload Settings"),
    ]
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("photoBoothOptions")
@PhotoBoothScreenDocPartition
@AutoDiscover
class PhotoBoothScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
    private val cameraRepository: CameraRepository,
    private val immichSettingsRepository: ImmichSettingsRepository,
    private val immichUploadQueue: ImmichUploadQueue,
    private val bottomBarController: BottomBarController,
    private val screenTimeoutController: ScreenTimeoutController,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val actionRouter: ActionRouter,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerService: KnobListenerService,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "PhotoBoothScreen"
        private const val SHUTTER_FLASH_MS = 120L
        private const val BURST_INTER_SHOT_DELAY_MS = 650L

        /**
         * Builds an [ActionSubject.ImageCollection] of all Photo Booth captures in [saveDir]
         * (plus any unsaved [reviewBatchFiles]), newest first, or `null` when empty (#255).
         */
        fun buildPhotoCollection(
            saveDir: File,
            reviewBatchFiles: List<File> = emptyList(),
        ): ActionSubject.ImageCollection? {
            val seen = LinkedHashSet<String>()
            val ordered = buildList {
                reviewBatchFiles.asReversed().forEach { f ->
                    if (f.isFile && f.canRead() && seen.add(f.absolutePath)) add(f)
                }
                V4l2CameraTools.listPhotosInDirectory(saveDir).forEach { f ->
                    if (seen.add(f.absolutePath)) add(f)
                }
            }
            if (ordered.isEmpty()) return null
            return ActionSubject.ImageCollection(
                title = "Photo Booth",
                subtitle = saveDir.absolutePath,
                items = ordered.map { ActionSubject.FileManagerFile(file = it, allowModify = true) },
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = PhotoBoothScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        bottomBarController.HideBottomPanelWhileInComposition()

        DisposableEffect(Unit) {
            val inhibit = screenTimeoutController.acquireInhibit(ScreenBlankInhibitor.PhotoBooth)
            onDispose { inhibit.close() }
        }

        val sessionState by cameraRepository.sessionState.collectAsState()
        val activeDevice by cameraRepository.activeDevice.collectAsState()
        val activeResolution by cameraRepository.resolution.collectAsState()
        val mirrorPreview by cameraRepository.mirrorPreview.collectAsState()
        val immichSettings by immichSettingsRepository.settings.collectAsState()
        val pendingImmichUploads by immichUploadQueue.pending.collectAsState()

        val saveDir = remember {
            V4l2CameraTools.resolveSaveDirectory(
                configurationStorage.config[E39Config.PhotoBoothConfig.saveDirectory]
            )
        }

        var timerOption by remember {
            mutableStateOf(
                CountdownTimerOption.fromSeconds(
                    configurationStorage.config[E39Config.PhotoBoothConfig.countdownSeconds]
                )
            )
        }
        var burstOption by remember {
            mutableStateOf(
                BurstModeOption.fromShots(
                    configurationStorage.config[E39Config.PhotoBoothConfig.burstCount]
                )
            )
        }
        var countdownRemaining by remember { mutableStateOf<Int?>(null) }
        var burstProgress by remember { mutableStateOf<String?>(null) }
        var shutterFlashVisible by remember { mutableStateOf(false) }
        var captureJob by remember { mutableStateOf<Job?>(null) }
        var reviewBatch by remember { mutableStateOf<CapturedPhotoBatch?>(null) }
        var reviewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

        val scope = rememberCoroutineScope()

        // Start camera preview on entry and guarantee camera release on disposal.
        LaunchedEffect(Unit) {
            cameraRepository.startPreview()
        }
        DisposableEffect(Unit) {
            onDispose {
                captureJob?.cancel()
                captureJob = null
                // Release hardware camera off-composition so the webcam LED turns off immediately.
                CoroutineScope(Dispatchers.IO).launch {
                    cameraRepository.stopPreview()
                }
            }
        }

        // Decode latest captured JPEG for post-capture review.
        LaunchedEffect(reviewBatch) {
            val file = reviewBatch?.latest
            reviewBitmap = if (file != null && file.isFile) {
                withContext(Dispatchers.IO) {
                    runCatching { ImageIO.read(file)?.toComposeImageBitmap() }.getOrNull()
                }
            } else {
                null
            }
        }

        // Menu / Escape cancels active countdown or exits cleanly.
        LaunchedEffect(Unit) {
            knobListenerService.knobTurnEvents(filterEvents = false).collect { event ->
                if (event is InputEvent.BMBTMenuPressed && modalMenuService.sidePaneOverlay.value.ui == null) {
                    if (captureJob?.isActive == true) {
                        captureJob?.cancel()
                    } else if (reviewBatch != null) {
                        reviewBatch = null
                    } else {
                        scope.launch {
                            cameraRepository.stopPreview()
                            navigationNodeTraverser.goBack()
                        }
                    }
                }
            }
        }

        fun launchCaptureSequence() {
            if (captureJob?.isActive == true) return
            if (sessionState !is CameraSessionState.Streaming) {
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.ALERT_TRIANGLE,
                        "Camera Not Ready",
                        "Wait for preview or check camera device.",
                    )
                )
                return
            }

            captureJob = scope.launch {
                val captured = mutableListOf<File>()
                try {
                    val totalShots = burstOption.shots
                    for (shotIdx in 1..totalShots) {
                        if (totalShots > 1) {
                            burstProgress = "Shot $shotIdx / $totalShots"
                        }
                        val seconds = if (shotIdx == 1) timerOption.seconds else minOf(timerOption.seconds, 3)
                        for (rem in seconds downTo 1) {
                            countdownRemaining = rem
                            delay(1_000L)
                        }
                        countdownRemaining = null

                        shutterFlashVisible = true
                        val target = V4l2CameraTools.generatePhotoFile(
                            directory = saveDir,
                            burstIndex = if (totalShots > 1) shotIdx else null,
                        )
                        val res = cameraRepository.capturePhoto(target)
                        delay(SHUTTER_FLASH_MS)
                        shutterFlashVisible = false

                        res.fold(
                            onSuccess = { saved -> captured.add(saved) },
                            onFailure = { err ->
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.ALERT_TRIANGLE,
                                        "Capture Failed",
                                        err.message ?: "Unknown error",
                                    )
                                )
                                return@launch
                            },
                        )

                        if (shotIdx < totalShots && timerOption.seconds == 0) {
                            delay(BURST_INTER_SHOT_DELAY_MS)
                        }
                    }

                    if (captured.isNotEmpty()) {
                        reviewBatch = CapturedPhotoBatch(captured.toList())
                    }
                } catch (_: CancellationException) {
                    countdownRemaining = null
                    shutterFlashVisible = false
                } finally {
                    countdownRemaining = null
                    burstProgress = null
                    shutterFlashVisible = false
                    captureJob = null
                }
            }
        }

        fun enqueueImmichUpload(files: List<File>, titlePrefix: String = "Immich") {
            // Run on an off-composition scope so leaving PhotoBoothScreen never aborts an active upload.
            CoroutineScope(Dispatchers.IO).launch {
                val summary = immichUploadQueue.uploadNowOrEnqueue(files)
                val icon = if (summary.failed > 0 || summary.queuedForRetry > 0) {
                    Notification.NotificationImage.ALERT_TRIANGLE
                } else {
                    Notification.NotificationImage.NONE
                }
                notificationHub.postNotificationBackground(
                    Notification(icon, titlePrefix, summary.toStatusMessage())
                )
            }
        }

        fun openLatestInGallery() {
            val collection = buildPhotoCollection(saveDir, reviewBatch?.files.orEmpty())
            if (collection == null) {
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.ALERT_CIRCLE,
                        "Photo Booth",
                        "No photos captured yet.",
                    )
                )
                return
            }
            scope.launch {
                cameraRepository.stopPreview()
                actionRouter.dispatch(
                    subject = collection,
                    verb = ActionVerb.VIEW,
                    recipient = ActionRecipient.IMAGE_VIEWER,
                )
            }
        }

        @ScreenDoc.SubScreen(
            screenName = "photoBoothOptions",
            paneDescription = "Options side pane for burst mode, resolution, mirror preview, camera device selection, AF/AE refocus, and photo grid/slideshow",
        )
        fun openOptionsSidePane() {
            val devices = cameraRepository.listDevices()
            val photoCollection = buildPhotoCollection(saveDir, reviewBatch?.files.orEmpty())
            val collectionActions = photoCollection?.let { actionRouter.availableActions(it) }.orEmpty()
            val buttons = buildList {
                collectionActions.forEach { action ->
                    add(
                        TextMenuItem(
                            title = action.label,
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                scope.launch {
                                    cameraRepository.stopPreview()
                                    action.invoke()
                                }
                            },
                        )
                    )
                }
                add(
                    TextMenuItem(
                        title = "Mode: ${burstOption.label}",
                        onClicked = {
                            val next = burstOption.next()
                            burstOption = next
                            configurationStorage.config[E39Config.PhotoBoothConfig.burstCount] = next.shots
                            modalMenuService.closeSidePaneOverlay(true)
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = "Resolution: ${activeResolution.label}",
                        onClicked = {
                            val nextRes = activeResolution.next()
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch { cameraRepository.startPreview(resolution = nextRes) }
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = "Mirror: ${if (mirrorPreview) "On" else "Off"}",
                        onClicked = {
                            val nextMirror = !mirrorPreview
                            configurationStorage.config[E39Config.PhotoBoothConfig.mirrorPreview] = nextMirror
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch { cameraRepository.startPreview(mirror = nextMirror) }
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = "Refocus / Reset AE",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch {
                                cameraRepository.triggerRefocus().fold(
                                    onSuccess = { msg ->
                                        notificationHub.postNotificationBackground(
                                            Notification(Notification.NotificationImage.NONE, "Camera AE/AF", msg)
                                        )
                                    },
                                    onFailure = { err ->
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.ALERT_TRIANGLE,
                                                "Refocus Failed",
                                                err.message ?: "Error",
                                            )
                                        )
                                    },
                                )
                            }
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = "Immich Settings...",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch {
                                cameraRepository.stopPreview()
                                navigationNodeTraverser.navigateToNode(ImmichSettingsScreen::class.java)
                            }
                        },
                    )
                )
                if (pendingImmichUploads.isNotEmpty()) {
                    add(
                        TextMenuItem(
                            title = "Retry Pending Uploads (${pendingImmichUploads.size})",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                CoroutineScope(Dispatchers.IO).launch {
                                    val summary = immichUploadQueue.retryPendingUploads()
                                    val icon = if (summary.failed > 0 || summary.queuedForRetry > 0) {
                                        Notification.NotificationImage.ALERT_TRIANGLE
                                    } else {
                                        Notification.NotificationImage.NONE
                                    }
                                    notificationHub.postNotificationBackground(
                                        Notification(icon, "Immich Queue", summary.toStatusMessage())
                                    )
                                }
                            },
                        )
                    )
                }
                if (devices.size > 1) {
                    devices.forEach { dev: CameraDeviceInfo ->
                        val isCurrent = dev.path == activeDevice?.path
                        val label = if (isCurrent) "★ ${dev.shortLabel}" else "Cam: ${dev.shortLabel}"
                        add(
                            TextMenuItem(
                                title = label,
                                onClicked = {
                                    configurationStorage.config[E39Config.PhotoBoothConfig.preferredDevicePath] = dev.path
                                    modalMenuService.closeSidePaneOverlay(true)
                                    scope.launch { cameraRepository.startPreview(devicePath = dev.path) }
                                },
                            )
                        )
                    }
                }
            }

            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Photo Booth Options",
                    tag = "$TAG:Options",
                    onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                    text = {
                        activeDevice?.let { InfoLabel(it.shortLabel, FontWeight.Bold) }
                        InfoLabel("Save: ${saveDir.absolutePath}")
                    },
                    buttons = buttons,
                )
            }
        }

        val theme = ThemeWrapper.ThemeHandle.current
        val inReview = reviewBatch != null

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            val compact = maxWidth < 360.dp
            val wide = maxWidth >= 550.dp
            // 1. Main viewfinder or captured-photo review image (isolated child scope so live
            //    preview frame updates do not recompose the bottom knob bar or overlays).
            if (inReview) {
                val snap = reviewBitmap
                if (snap != null) {
                    Image(
                        bitmap = snap,
                        contentDescription = "Captured Photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CameraStatusFallback(
                        sessionState = sessionState,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                LiveViewfinderLayer(
                    cameraRepository = cameraRepository,
                    sessionState = sessionState,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // 2. Top compact status overlay
            TopStatusStrip(
                sessionState = sessionState,
                reviewBatch = reviewBatch,
                burstProgress = burstProgress,
                compact = compact,
                modifier = Modifier.align(Alignment.TopCenter),
            )

            // 3. Large centered countdown digits
            countdownRemaining?.let { secs ->
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0xAA000000))
                        .border(2.dp, theme.colors.selectedColor)
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = secs.toString(),
                        color = Color.White,
                        fontSize = if (compact) 36.sp else 52.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // 4. Brief shutter flash
            if (shutterFlashVisible) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xDDFFFFFF))
                )
            }

            // 5. Bottom 100%-knob-driven control bar (resets focus cleanly between Live and Review)
            key(inReview, captureJob?.isActive == true, immichSettings.isConfigured) {
                val knobState = setupListener(
                    knobListenerService = MenuWindowKnobListener.current,
                    logger = logger,
                    tag = if (inReview) "$TAG:Review" else "$TAG:Live",
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                theme.centerGradientWithEdgeHighlight.backgroundGradientColorList
                            )
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (inReview) {
                        val batch = reviewBatch!!
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Keep",
                                isSmallSize = true,
                                isSelected = allocatedIndex == currentIndex,
                                chipOrientation = ItemChipOrientation.S,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    val count = batch.files.size
                                    if (immichSettings.isConfigured && immichSettings.autoUploadPhotoBooth) {
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.NONE,
                                                if (count == 1) "Saved · Uploading..." else "$count Saved · Uploading...",
                                                batch.latest.name,
                                            )
                                        )
                                        enqueueImmichUpload(batch.files, titlePrefix = "Immich Auto-Upload")
                                    } else {
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.NONE,
                                                if (count == 1) "Photo Saved" else "$count Photos Saved",
                                                batch.latest.name,
                                            )
                                        )
                                    }
                                    reviewBatch = null
                                },
                            )
                        }
                        if (immichSettings.isConfigured) {
                            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                                MenuItem(
                                    boxModifier = Modifier.weight(1f),
                                    label = if (wide) "Upload Immich" else "Upload",
                                    isSmallSize = true,
                                    isSelected = allocatedIndex == currentIndex,
                                    chipOrientation = ItemChipOrientation.S,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        reviewBatch = null
                                        enqueueImmichUpload(batch.files, titlePrefix = "Immich Upload")
                                    },
                                )
                            }
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Retake",
                                isSmallSize = true,
                                isSelected = allocatedIndex == currentIndex,
                                chipOrientation = ItemChipOrientation.S,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    batch.files.forEach { runCatching { it.delete() } }
                                    reviewBatch = null
                                    launchCaptureSequence()
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Delete",
                                isSmallSize = true,
                                isSelected = allocatedIndex == currentIndex,
                                chipOrientation = ItemChipOrientation.S,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    batch.files.forEach { runCatching { it.delete() } }
                                    reviewBatch = null
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.NONE,
                                            "Photo Deleted",
                                        )
                                    )
                                },
                            )
                        }
                    } else {
                        val isCapturing = captureJob?.isActive == true
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            val snapLabel = when {
                                isCapturing -> "Cancel"
                                burstOption.shots > 1 -> if (compact) "Snap×${burstOption.shots}" else "Snap (${burstOption.shots})"
                                else -> "Snap"
                            }
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = snapLabel,
                                isSmallSize = true,
                                isSelected = allocatedIndex == currentIndex,
                                chipOrientation = ItemChipOrientation.S,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    if (isCapturing) {
                                        captureJob?.cancel()
                                    } else {
                                        launchCaptureSequence()
                                    }
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            val timerLabel = when {
                                compact -> timerOption.shortLabel
                                wide -> "Timer: ${timerOption.shortLabel}"
                                else -> "T:${timerOption.shortLabel}"
                            }
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = timerLabel,
                                isSmallSize = true,
                                isSelected = allocatedIndex == currentIndex,
                                chipOrientation = ItemChipOrientation.S,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    val next = timerOption.next()
                                    timerOption = next
                                    configurationStorage.config[E39Config.PhotoBoothConfig.countdownSeconds] = next.seconds
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = if (wide) "Gallery" else "Pics",
                                isSmallSize = true,
                                isSelected = allocatedIndex == currentIndex,
                                chipOrientation = ItemChipOrientation.S,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    openLatestInGallery()
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = if (wide) "Options" else "Opts",
                                isSmallSize = true,
                                isSelected = allocatedIndex == currentIndex,
                                chipOrientation = ItemChipOrientation.S,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    openOptionsSidePane()
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Back",
                                isSmallSize = true,
                                isSelected = allocatedIndex == currentIndex,
                                chipOrientation = ItemChipOrientation.S,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    captureJob?.cancel()
                                    scope.launch {
                                        cameraRepository.stopPreview()
                                        navigationNodeTraverser.goBack()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopStatusStrip(
    sessionState: CameraSessionState,
    reviewBatch: CapturedPhotoBatch?,
    burstProgress: String?,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val leftText = when {
        reviewBatch != null -> {
            val count = reviewBatch.files.size
            if (count == 1) "REVIEW: ${reviewBatch.latest.name}" else "REVIEW: $count PHOTOS"
        }
        burstProgress != null -> "PHOTO BOOTH · $burstProgress"
        sessionState is CameraSessionState.Streaming -> sessionState.device.shortLabel
        sessionState is CameraSessionState.Starting -> "Starting camera..."
        sessionState is CameraSessionState.NoCamera -> "No camera"
        sessionState is CameraSessionState.Error -> "Camera error"
        else -> "Photo Booth"
    }
    val rightText = when {
        reviewBatch != null -> "${(reviewBatch.latest.length() / 1024L).coerceAtLeast(1L)} KB"
        sessionState is CameraSessionState.Streaming -> buildString {
            if (!compact) {
                append(sessionState.resolution.label)
                append(" · ")
            }
            if (sessionState.autoExposureEnabled) append("AE")
            if (sessionState.autoExposureEnabled && sessionState.autoFocusEnabled) append("/")
            if (sessionState.autoFocusEnabled) append("AF")
        }
        else -> ""
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0x99000000))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = leftText,
            color = Color.White,
            fontSize = theme.smallItem.fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (rightText.isNotEmpty()) {
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text(
                text = rightText,
                color = theme.colors.textMenuColorAccent,
                fontSize = theme.smallItem.fontSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LiveViewfinderLayer(
    cameraRepository: CameraRepository,
    sessionState: CameraSessionState,
    modifier: Modifier = Modifier,
) {
    val frame by cameraRepository.previewFrame.collectAsState()
    if (frame != null) {
        Image(
            bitmap = frame!!,
            contentDescription = "Live Camera Viewfinder",
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        CameraStatusFallback(
            sessionState = sessionState,
            modifier = modifier,
        )
    }
}

@Composable
private fun CameraStatusFallback(
    sessionState: CameraSessionState,
    modifier: Modifier = Modifier,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val (headline, detail) = when (sessionState) {
        CameraSessionState.Idle,
        is CameraSessionState.Starting -> "Opening Camera..." to (
            (sessionState as? CameraSessionState.Starting)?.device?.shortLabel ?: "Initializing V4L2 viewfinder"
        )
        is CameraSessionState.Streaming -> "Warming Up Sensor..." to sessionState.device.shortLabel
        is CameraSessionState.NoCamera -> "No Camera Detected" to sessionState.message
        is CameraSessionState.Error -> "Camera Error" to sessionState.message
    }

    Box(
        modifier = modifier.background(theme.colors.menuBackground),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = headline,
                color = theme.colors.TEXT_WHITE,
                fontSize = theme.bigItem.fontSize,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = detail,
                color = theme.colors.textMenuColorAccent,
                fontSize = theme.smallItem.fontSize,
                textAlign = TextAlign.Center,
            )
        }
    }
}
