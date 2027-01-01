package ca.stefanm.ibus.gui.apps.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonPriority
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.gallery.impl.AutoSlideshowLaunchReason
import ca.stefanm.ibus.gui.apps.gallery.impl.GalleryPhotoHelper
import ca.stefanm.ibus.gui.apps.gallery.impl.ImageCollectionSlideLoader
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowMediaItem
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowMediaScanner
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowPlaylistCursor
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowSettingsRepository
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.apps.weather.impl.icons.WeatherIconGraphic
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherTemperatureUnit
import ca.stefanm.ibus.gui.apps.weather.impl.repo.MultiCityListRepo
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.RegisterTrackButtonHandler
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenBlankInhibitor
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.logging.Logger
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Named

/**
 * Full-bleed automatic photo-frame & screensaver slideshow screen (#200).
 *
 * Dynamically watches/rescans configured folders (`SlideshowSettingsRepository`), loops smoothly
 * through images (and optionally videos), gracefully renders a fallback status screen if folders
 * are empty or unmounted, supports subtle clock/date/weather/filename overlays, and honours
 * `ScreenBlankInhibitor.Slideshow`.
 */
@ScreenDoc(
    screenName = "AutoSlideshowScreen",
    description = "Full-bleed automatic photo-frame and idle screensaver slideshow with dynamic folder rescanning, empty-folder fallback, and optional clock/weather/filename overlays (#200).",
    navigatesTo = [
        ScreenDoc.NavigateTo(AutoSlideshowSettingsScreen::class, linkDescription = "Auto-Slideshow Settings"),
        ScreenDoc.NavigateTo(VideoPlayerScreen::class, linkDescription = "Play Video Slide"),
    ],
)
@ScreenDoc.OptionalParameters(
    parameterType = AutoSlideshowScreen.Params::class,
    reason = "Configures launch reason or explicit photo collection/files; defaults to manual slideshow from configured folder",
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class AutoSlideshowScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val settingsRepository: SlideshowSettingsRepository,
    private val screenTimeoutController: ScreenTimeoutController,
    private val bottomBarController: BottomBarController,
    private val trackButtonArbiter: TrackButtonArbiter,
    private val weatherRepository: WeatherRepository,
    private val multiCityListRepo: MultiCityListRepo,
    private val mimeTools: MimeTools,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    data class Params(
        val launchReason: AutoSlideshowLaunchReason = AutoSlideshowLaunchReason.MANUAL,
        /** Optional ad-hoc list of local media files. */
        val fixedFiles: List<File> = emptyList(),
        val fixedTitle: String? = null,
        /** Optional lazy [ActionSubject.ImageCollection] materialized slide-by-slide with prefetch (#255). */
        val collection: ActionSubject.ImageCollection? = null,
    )

    companion object {
        const val TAG = "AutoSlideshowScreen"
        private val CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        private val DATE_FMT = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

        fun open(
            navigationNodeTraverser: NavigationNodeTraverser,
            reason: AutoSlideshowLaunchReason = AutoSlideshowLaunchReason.MANUAL,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                AutoSlideshowScreen::class.java,
                Params(launchReason = reason),
            )
        }

        fun openWithFiles(
            navigationNodeTraverser: NavigationNodeTraverser,
            files: List<File>,
            title: String? = null,
        ) {
            if (files.isEmpty()) return
            navigationNodeTraverser.navigateToNodeWithParameters(
                AutoSlideshowScreen::class.java,
                Params(
                    launchReason = AutoSlideshowLaunchReason.MANUAL,
                    fixedFiles = files,
                    fixedTitle = title,
                ),
            )
        }

        fun openWithCollection(
            navigationNodeTraverser: NavigationNodeTraverser,
            collection: ActionSubject.ImageCollection,
        ) {
            if (collection.isEmpty) return
            navigationNodeTraverser.navigateToNodeWithParameters(
                AutoSlideshowScreen::class.java,
                Params(
                    launchReason = AutoSlideshowLaunchReason.MANUAL,
                    fixedTitle = collection.title,
                    collection = collection,
                ),
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = AutoSlideshowScreen::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = { incoming ->
        val params = incoming?.requestParameters as? Params
        val launchReason = params?.launchReason ?: AutoSlideshowLaunchReason.MANUAL
        val collection = params?.collection?.takeIf { it.isNotEmpty }
        val fixedFiles = params?.fixedFiles.orEmpty()
        val fixedTitle = (collection?.title ?: params?.fixedTitle)?.takeIf { it.isNotBlank() }
        val isScreensaver = launchReason == AutoSlideshowLaunchReason.IDLE_SCREENSAVER
        val settings by settingsRepository.settings.collectAsState()
        val weatherReports by weatherRepository.reports.collectAsState()
        val favouriteCity = multiCityListRepo.effectiveFavouriteCity()
        val weatherReport = favouriteCity?.let { weatherReports[it.normalizedSiteId] }

        val displayMetrics = LocalDisplayMetrics.current
        val compact = displayMetrics.layoutClass == DisplayLayoutClass.COMPACT
        val (decodeWidth, decodeHeight) = remember(displayMetrics.targetWidthPx, displayMetrics.targetHeightPx) {
            GalleryPhotoHelper.targetDecodeSizePx(displayMetrics)
        }

        // Hide bottom bar for full-bleed photo-frame presentation
        bottomBarController.HideBottomPanelWhileInComposition()

        // Respect keepScreenAwake via ScreenBlankInhibitor.Slideshow
        DisposableEffect(settings.keepScreenAwake) {
            screenTimeoutController.setInhibit(ScreenBlankInhibitor.Slideshow, settings.keepScreenAwake)
            onDispose {
                screenTimeoutController.setInhibit(ScreenBlankInhibitor.Slideshow, false)
            }
        }

        val cursor = remember { SlideshowPlaylistCursor() }
        val collectionLoader = remember(collection) { collection?.let { ImageCollectionSlideLoader(it) } }
        var scanResult by remember { mutableStateOf<SlideshowMediaScanner.ScanResult?>(null) }
        var currentSlide by remember { mutableStateOf<SlideshowMediaItem?>(null) }
        var activeDisplayName by remember { mutableStateOf<String?>(null) }
        var slideCounterText by remember { mutableStateOf("") }
        var isPaused by remember { mutableStateOf(false) }
        var controlsVisible by remember { mutableStateOf(false) }
        var rescanNonce by remember { mutableIntStateOf(0) }
        var slideEpoch by remember { mutableIntStateOf(0) }
        var collectionCurrentIndex by remember(collection) { mutableIntStateOf(0) }
        var collectionTargetIndex by remember(collection) { mutableIntStateOf(0) }
        var collectionStepDir by remember(collection) { mutableIntStateOf(1) }
        var collectionRequestNonce by remember(collection) { mutableIntStateOf(0) }
        var collectionLoading by remember(collection) { mutableStateOf(collection != null) }

        fun syncCurrentSlide(slide: SlideshowMediaItem?, displayName: String? = null) {
            currentSlide = slide
            activeDisplayName = displayName ?: slide?.file?.name
            slideCounterText = if (slide != null && cursor.size > 0) {
                "${cursor.index + 1} / ${cursor.size}"
            } else {
                ""
            }
            slideEpoch += 1
        }

        fun stepNext() {
            if (collectionLoader != null) {
                collectionTargetIndex = collectionLoader.nextTargetIndex(collectionCurrentIndex)
                collectionStepDir = 1
                collectionRequestNonce += 1
            } else {
                val next = cursor.next()
                if (next != null) {
                    syncCurrentSlide(next)
                } else {
                    rescanNonce += 1
                }
            }
        }

        fun stepPrev() {
            if (collectionLoader != null) {
                collectionTargetIndex = collectionLoader.previousTargetIndex(collectionCurrentIndex)
                collectionStepDir = -1
                collectionRequestNonce += 1
            } else {
                syncCurrentSlide(cursor.previous())
            }
        }

        // Lazy slide materialization + next-slide prefetch when playing an ActionSubject.ImageCollection (#255, #286)
        LaunchedEffect(collectionLoader, collectionTargetIndex, collectionRequestNonce) {
            if (collectionLoader == null) return@LaunchedEffect
            if (currentSlide == null) collectionLoading = true
            val loaded = collectionLoader.resolveFirstAvailable(
                startIndex = collectionTargetIndex,
                step = collectionStepDir,
            )
            collectionLoading = false
            if (loaded != null) {
                collectionCurrentIndex = loaded.index
                currentSlide = loaded.media
                activeDisplayName = loaded.displayName
                slideCounterText = loaded.counterText
                slideEpoch += 1
                collectionLoader.prefetch(this, collectionLoader.nextTargetIndex(loaded.index))
            } else {
                currentSlide = null
                activeDisplayName = null
                slideCounterText = ""
                scanResult = SlideshowMediaScanner.ScanResult(
                    items = emptyList(),
                    existingFolderCount = 1,
                    missingFolders = emptyList(),
                )
            }
        }

        // Dynamic watch + periodic rescan of configured folders (or fixed ad-hoc file list)
        LaunchedEffect(settings, rescanNonce, fixedFiles, collectionLoader) {
            if (collectionLoader != null) return@LaunchedEffect
            if (fixedFiles.isNotEmpty()) {
                val fixedItems = fixedFiles.mapNotNull { file ->
                    if (!file.isFile || !file.canRead()) return@mapNotNull null
                    val type = SlideshowMediaScanner.classifyFile(file) ?: FileType.Picture
                    SlideshowMediaItem(file = file, type = type)
                }
                val result = SlideshowMediaScanner.ScanResult(
                    items = fixedItems,
                    existingFolderCount = 1,
                    missingFolders = emptyList(),
                )
                scanResult = result
                cursor.updateItems(result.items)
                syncCurrentSlide(cursor.current())
                return@LaunchedEffect
            }
            SlideshowMediaScanner.watchAndScanFlow(
                settings = settings,
                dateTakenProvider = { file ->
                    runCatching { mimeTools.getDateForSortation(file).epochSeconds }.getOrElse { file.lastModified() / 1000L }
                },
            ).collect { result ->
                scanResult = result
                cursor.updateItems(result.items)
                val next = cursor.current()
                if (next?.file?.absolutePath != currentSlide?.file?.absolutePath || result.isEmpty) {
                    syncCurrentSlide(next)
                } else {
                    slideCounterText = if (cursor.size > 0) "${cursor.index + 1} / ${cursor.size}" else ""
                }
            }
        }

        // Clock ticker when clock overlay is enabled
        var nowTime by remember { mutableStateOf(LocalDateTime.now()) }
        LaunchedEffect(settings.showClockOverlay) {
            if (settings.showClockOverlay) {
                while (true) {
                    nowTime = LocalDateTime.now()
                    delay(15_000L)
                }
            }
        }

        // Auto-advance timer for image slides
        val activeSlide = currentSlide
        LaunchedEffect(activeSlide?.file?.absolutePath, slideEpoch, isPaused, settings.slideDurationSeconds) {
            if (activeSlide != null && !isPaused) {
                if (activeSlide.type == FileType.Picture) {
                    delay(settings.slideDurationSeconds * 1000L)
                    stepNext()
                } else if (activeSlide.type == FileType.Movie) {
                    VideoPlayerScreen.openWithFile(
                        navigationNodeTraverser,
                        VideoPlayerScreen.VideoPlayerScreenParams(
                            file = activeSlide.file,
                            endButonGoesBack = true,
                            callOnPlaybackEnd = { stepNext() },
                        ),
                    )
                }
            }
        }

        // Steering-wheel Prev/Next track buttons step slides when controls are hidden
        RegisterTrackButtonHandler(
            arbiter = trackButtonArbiter,
            name = TAG,
            priority = TrackButtonPriority.FOREGROUND_APP,
            enabled = activeSlide != null && !controlsVisible && !isScreensaver,
            onNext = { stepNext() },
            onPrev = { stepPrev() },
        )

        // When showing a photo without the toolbar open:
        // - In IDLE_SCREENSAVER mode: ANY knob event returns cleanly to the previous screen.
        // - In PHOTO_FRAME mode: knob press toggles controls, turns step next/prev, Menu exits.
        LaunchedEffect(activeSlide != null, controlsVisible, isScreensaver) {
            if (activeSlide != null && !controlsVisible) {
                knobListenerServiceMain.knobTurnEvents(filterEvents = false).collect { event ->
                    if (isScreensaver) {
                        navigationNodeTraverser.goBack()
                    } else {
                        when (event) {
                            is InputEvent.NavKnobPressed -> controlsVisible = true
                            is InputEvent.BMBTMenuPressed -> navigationNodeTraverser.goBack()
                            is InputEvent.NavKnobTurned -> {
                                if (event.direction == InputEvent.NavKnobTurned.Direction.RIGHT) {
                                    stepNext()
                                } else {
                                    stepPrev()
                                }
                            }
                            else -> {}
                        }
                    }
                }
            }
        }

        if (activeSlide == null && collectionLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Loading ${fixedTitle ?: "slideshow"}...",
                    color = Color.White,
                    fontSize = if (compact) 12.sp else 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else if (activeSlide == null) {
            EmptyOrMissingFolderFallback(
                scanResult = scanResult,
                configuredFolders = settings.rootFolders,
                rescanIntervalSeconds = settings.rescanIntervalSeconds,
                compact = compact,
                onRescan = { rescanNonce += 1 },
                onOpenSettings = {
                    navigationNodeTraverser.navigateToNode(AutoSlideshowSettingsScreen::class.java)
                },
                onGoBack = { navigationNodeTraverser.goBack() },
            )
        } else {
            val platformContext = LocalPlatformContext.current
            val imageRequest = remember(activeSlide.file.absolutePath, decodeWidth, decodeHeight) {
                ImageRequest.Builder(platformContext)
                    .data(activeSlide.file)
                    .size(decodeWidth, decodeHeight)
                    .build()
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable {
                        if (isScreensaver) {
                            navigationNodeTraverser.goBack()
                        } else {
                            controlsVisible = !controlsVisible
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    modifier = Modifier.fillMaxSize(),
                    model = imageRequest,
                    contentScale = ContentScale.Fit,
                    contentDescription = activeDisplayName ?: activeSlide.file.name,
                )

                // Top photo-frame controls overlay (shown when user presses knob or taps screen)
                if (controlsVisible && !isScreensaver) {
                    val knobState = setupListener(knobListenerServiceMain, logger, "$TAG:Controls")
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground.copy(alpha = 0.88f)),
                    ) {
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Next",
                                chipOrientation = ItemChipOrientation.N,
                                isSelected = allocatedIndex == currentIndex,
                                isSmallSize = true,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    stepNext()
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Prev",
                                chipOrientation = ItemChipOrientation.N,
                                isSelected = allocatedIndex == currentIndex,
                                isSmallSize = true,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    stepPrev()
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1.2f),
                                label = if (isPaused) "Resume" else "Pause",
                                chipOrientation = ItemChipOrientation.N,
                                isSelected = allocatedIndex == currentIndex,
                                isSmallSize = true,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    isPaused = !isPaused
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Hide",
                                chipOrientation = ItemChipOrientation.N,
                                isSelected = allocatedIndex == currentIndex,
                                isSmallSize = true,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    controlsVisible = false
                                },
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Exit",
                                chipOrientation = ItemChipOrientation.N,
                                isSelected = allocatedIndex == currentIndex,
                                isSmallSize = true,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    navigationNodeTraverser.goBack()
                                },
                            )
                        }
                    }
                }

                // Bottom-left subtle Clock / Date / Filename / Collection corner pill
                if (settings.showClockOverlay || settings.showFilenameOverlay || fixedTitle != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(if (compact) 6.dp else 10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.58f))
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        if (settings.showClockOverlay) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = CLOCK_FMT.format(nowTime),
                                    color = Color.White,
                                    fontSize = if (compact) 13.sp else 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = DATE_FMT.format(nowTime),
                                    color = Color(0xFFCFD8DC),
                                    fontSize = if (compact) 8.5.sp else 10.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (settings.showFilenameOverlay || fixedTitle != null) {
                            val label = buildString {
                                if (slideCounterText.isNotEmpty()) append("$slideCounterText · ")
                                append(
                                    if (settings.showFilenameOverlay) {
                                        activeDisplayName ?: activeSlide.file.name
                                    } else {
                                        fixedTitle
                                    }
                                )
                                if (isPaused) append(" [Paused]")
                            }
                            Text(
                                text = label,
                                color = Color(0xFFE0E0E0),
                                fontSize = if (compact) 8.sp else 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Bottom-right subtle Weather corner pill
                if (settings.showWeatherOverlay && weatherReport?.current != null) {
                    val cc = weatherReport.current
                    val tempStr = cc.temperatureC?.let { WeatherTemperatureUnit.CELSIUS.format(it) } ?: "--°C"
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(if (compact) 6.dp else 10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.58f))
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        WeatherIconGraphic(
                            iconCode = cc.iconCode,
                            modifier = Modifier.size(if (compact) 16.dp else 20.dp),
                        )
                        Column {
                            Text(
                                text = "${weatherReport.city.name} $tempStr",
                                color = Color.White,
                                fontSize = if (compact) 9.sp else 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            if (cc.conditionText.isNotBlank()) {
                                Text(
                                    text = cc.conditionText,
                                    color = Color(0xFFCFD8DC),
                                    fontSize = if (compact) 8.sp else 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun EmptyOrMissingFolderFallback(
        scanResult: SlideshowMediaScanner.ScanResult?,
        configuredFolders: List<String>,
        rescanIntervalSeconds: Int,
        compact: Boolean,
        onRescan: () -> Unit,
        onOpenSettings: () -> Unit,
        onGoBack: () -> Unit,
    ) {
        val theme = ThemeWrapper.ThemeHandle.current
        val knobState = setupListener(knobListenerServiceMain, logger, "$TAG:EmptyFallback")

        val statusTitle = when {
            scanResult == null -> "Scanning media folders..."
            configuredFolders.isEmpty() -> "No slideshow folders configured"
            scanResult.existingFolderCount == 0 -> "Media folder unavailable"
            else -> "No matching media files found"
        }
        val statusDetail = when {
            scanResult == null -> "Checking configured directories..."
            configuredFolders.isEmpty() -> "Open Slideshow Settings to choose a photo folder."
            scanResult.existingFolderCount == 0 -> "Waiting for folder(s) to mount: ${configuredFolders.joinToString(", ")}"
            else -> "Empty folder(s): ${configuredFolders.joinToString(", ")} (rescanning every ${rescanIntervalSeconds}s)"
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.colors.menuBackground),
        ) {
            BmwSingleLineHeader("Photo Frame — Waiting for Media")

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Text(
                    text = statusTitle,
                    color = theme.colors.TEXT_WHITE,
                    fontSize = if (compact) theme.smallItem.fontSize else theme.bigItem.fontSize,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusDetail,
                    color = theme.colors.textMenuColorAccent,
                    fontSize = theme.smallItem.fontSize,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Go Back",
                        chipOrientation = ItemChipOrientation.W,
                        isSelected = allocatedIndex == currentIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onGoBack() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Rescan Now",
                        chipOrientation = ItemChipOrientation.W,
                        isSelected = allocatedIndex == currentIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onRescan() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Auto-Slideshow Settings...",
                        chipOrientation = ItemChipOrientation.W,
                        isSelected = allocatedIndex == currentIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onOpenSettings() },
                    )
                }
            }
        }
    }
}
