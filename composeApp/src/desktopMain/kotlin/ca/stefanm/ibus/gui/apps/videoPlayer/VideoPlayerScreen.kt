package ca.stefanm.ibus.gui.apps.videoPlayer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonPriority
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.RepeatMode
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylist
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylistNavigator
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylistResumeStore
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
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
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.volume.VolumePaneService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenBlankInhibitor
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.logging.Logger
import com.ginsberg.cirkle.circular
import io.github.kdroidfilter.composemediaplayer.InitialPlayerState
import io.github.kdroidfilter.composemediaplayer.VideoPlayerState
import io.github.kdroidfilter.composemediaplayer.VideoPlayerSurface
import io.github.kdroidfilter.composemediaplayer.rememberVideoPlayerState
import io.github.vinceglb.filekit.PlatformFile
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format
import kotlinx.datetime.toLocalDateTime
import java.io.File
import javax.inject.Inject
import javax.inject.Named
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.toDuration

@ScreenDoc(
    screenName = "VideoPlayerScreen",
    description = "Full-screen video player with knob seek, volume overlay, playlist queue, and playback controls",
    navigatesTo = []
)
@ScreenDoc.RequiresParameters(
    parameterType = VideoPlayerScreen.VideoPlayerScreenParams::class,
    reason = "Needs the video File or playlist queue to play",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@AppsScreenDocPartition
@AutoDiscover
class VideoPlayerScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val logger: Logger,

    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerService: KnobListenerService,

    private val bottomBarController: BottomBarController,

    private val modalVolumePaneService: VolumePaneService,
    private val screenTimeoutController: ScreenTimeoutController,
    private val trackButtonArbiter: TrackButtonArbiter,
    private val resumeStore: VideoPlaylistResumeStore,
) : NavigationNode<VideoPlayerScreen.VideoPlayerScreenResult> {

    companion object {
        const val TAG = "VideoPlayerScreen"

        /** ComposeMediaPlayer represents playback position on a 0..1000 per-mille scale. */
        const val SLIDER_MIN_PER_MILLE = 0f
        const val SLIDER_MAX_PER_MILLE = 1000f

        /**
         * Relative seek step on the 0..1000 slider scale (10 per-mille = 1% of video duration),
         * shared by the overlay ⏪/⏩ buttons, the Seek slider, and single-file Prev/NextTrack.
         */
        const val SEEK_STEP_PER_MILLE = 10f

        /** Computes the clamped target slider position after stepping [steps] × [SEEK_STEP_PER_MILLE]. */
        fun steppedSeekPosition(currentSliderPos: Float, steps: Int): Float =
            (currentSliderPos + steps * SEEK_STEP_PER_MILLE).coerceIn(SLIDER_MIN_PER_MILLE, SLIDER_MAX_PER_MILLE)

        fun openWithFile(
            navigationNodeTraverser: NavigationNodeTraverser,
            params: VideoPlayerScreenParams
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                VideoPlayerScreen::class.java,
                params
            )
        }

        fun openWithUri(
            navigationNodeTraverser: NavigationNodeTraverser,
            streamUri: String,
            displayTitle: String,
            callOnPlaybackEnd: () -> Unit = { navigationNodeTraverser.goBack() },
            endButonGoesBack: Boolean = true,
            playOnOpen: Boolean = true,
            loopPlaybackByDefault: Boolean = false,
            onDisposeCleanup: (() -> Unit)? = null,
        ) {
            openWithFile(
                navigationNodeTraverser,
                VideoPlayerScreenParams(
                    file = File(displayTitle),
                    callOnPlaybackEnd = callOnPlaybackEnd,
                    endButonGoesBack = endButonGoesBack,
                    playOnOpen = playOnOpen,
                    loopPlaybackByDefault = loopPlaybackByDefault,
                    streamUri = streamUri,
                    displayTitle = displayTitle,
                    onDisposeCleanup = onDisposeCleanup,
                ),
            )
        }

        internal fun buildQueueSidePaneContent(
            playlist: VideoPlaylist,
            currentIndex: Int,
            repeatMode: RepeatMode,
            shuffle: Boolean,
            onGoBack: () -> Unit,
            onToggleShuffle: () -> Unit,
            onSelectTrack: (Int) -> Unit,
        ): @Composable () -> Unit = {
            SidePanelMenu.SmoothScrollSidePanelMenuCustomViews(
                title = playlist.name,
                tag = "$TAG:queue",
                onGoBack = onGoBack,
                text = {
                    SidePanelMenu.InfoLabel(
                        "Track ${currentIndex + 1}/${playlist.items.size} · ${repeatMode.displayLabel}"
                    )
                },
                items = buildList {
                    add { allocatedIndex, currentIdx ->
                        MenuItem(
                            label = if (shuffle) "Shuffle: On" else "Shuffle: Off",
                            isSmallSize = true,
                            chipOrientation = ItemChipOrientation.W,
                            isSelected = allocatedIndex == currentIdx,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                onToggleShuffle()
                            },
                        )
                    }
                    playlist.items.forEachIndexed { idx, _ ->
                        val marker = if (idx == currentIndex) "▶ " else ""
                        add { allocatedIndex, currentIdx ->
                            MenuItem(
                                label = "$marker${idx + 1}. ${playlist.titleFor(idx)}",
                                isSmallSize = true,
                                chipOrientation = ItemChipOrientation.W,
                                isSelected = allocatedIndex == currentIdx,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    onSelectTrack(idx)
                                },
                            )
                        }
                    }
                },
            )
        }

        fun openWithPlaylist(
            navigationNodeTraverser: NavigationNodeTraverser,
            playlist: VideoPlaylist,
            callOnPlaybackEnd: () -> Unit = { navigationNodeTraverser.goBack() },
            endButonGoesBack: Boolean = true,
            playOnOpen: Boolean = true,
            seekToTimeOnOpen: Duration = Duration.ZERO,
            initialSliderPos: Float = 0f,
        ) {
            if (playlist.items.isEmpty()) return
            val startIdx = playlist.clampedStartIndex()
            openWithFile(
                navigationNodeTraverser,
                VideoPlayerScreenParams(
                    file = playlist.items[startIdx],
                    callOnPlaybackEnd = callOnPlaybackEnd,
                    endButonGoesBack = endButonGoesBack,
                    playOnOpen = playOnOpen,
                    seekToTimeOnOpen = seekToTimeOnOpen,
                    loopPlaybackByDefault = playlist.repeatMode == RepeatMode.ONE,
                    playlist = playlist.copy(startIndex = startIdx),
                    initialSliderPos = initialSliderPos,
                )
            )
        }
    }

    data class VideoPlayerScreenParams(
        val file: File = File(""),
        val callOnPlaybackEnd: () -> Unit = {},
        val endButonGoesBack: Boolean = true,
        val playOnOpen: Boolean = true,
        val pauseOnOpenAfterSeconds: Int = 0,
        val seekToTimeOnOpen: Duration = Duration.ZERO,
        val loopPlaybackByDefault: Boolean = false,
        val playlist: VideoPlaylist? = null,
        val initialSliderPos: Float = 0f,
        /**
         * Optional HTTP/stream URI (e.g. loopback proxy URL for Immich video streaming)
         * played via `VideoPlayerState.openUri(...)` instead of a local [file] (#285).
         */
        val streamUri: String? = null,
        /** Optional display title shown in the controls overlay header when streaming [streamUri]. */
        val displayTitle: String? = null,
        /** Optional cleanup invoked when [VideoPlayerScreen] leaves composition (e.g. revoking proxy token). */
        val onDisposeCleanup: (() -> Unit)? = null,
    )

    sealed interface VideoPlayerScreenResult {
        object ClosedWithoutPlayback : VideoPlayerScreenResult
        data class PlaybackCompleted(
            val timeFromStart: Duration
        ) : VideoPlayerScreenResult
        data class ClosedDueToParameterError(
            val error: ParameterError
        ) : VideoPlayerScreenResult {
            sealed interface ParameterError {
                object NoParameterPassed : ParameterError
                data class FileReadError(val throwable: Throwable) : ParameterError
            }
        }
    }

    override val thisClass: Class<out NavigationNode<VideoPlayerScreen.VideoPlayerScreenResult>>
        get() = VideoPlayerScreen::class.java

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = contents@ { params ->

        if (params == null) {
            navigationNodeTraverser.setResultAndGoBack(
                this,
                VideoPlayerScreenResult.ClosedDueToParameterError(
                    VideoPlayerScreenResult.ClosedDueToParameterError.ParameterError.NoParameterPassed
                )
            )
            return@contents
        }

        val inputParams = params.requestParameters as? VideoPlayerScreenParams
        if (inputParams == null) {
            navigationNodeTraverser.setResultAndGoBack(
                this,
                VideoPlayerScreenResult.ClosedDueToParameterError(
                    VideoPlayerScreenResult.ClosedDueToParameterError.ParameterError.NoParameterPassed
                )
            )
            return@contents
        }

        bottomBarController.HideBottomPanelWhileInComposition()

        // Keep the screen awake across all tracks in the playlist.
        DisposableEffect(Unit) {
            val inhibit = screenTimeoutController.acquireInhibit(ScreenBlankInhibitor.VideoPlayback)
            onDispose { inhibit.close() }
        }

        DisposableEffect(inputParams) {
            onDispose {
                inputParams.onDisposeCleanup?.invoke()
            }
        }

        val effectivePlaylist = remember(inputParams) {
            val customTitle = inputParams.displayTitle?.takeIf { it.isNotBlank() }
            inputParams.playlist?.takeIf { it.items.isNotEmpty() }
                ?: VideoPlaylist.singleFile(
                    file = inputParams.file,
                    loop = inputParams.loopPlaybackByDefault,
                ).let { single ->
                    if (customTitle != null) {
                        single.copy(
                            name = customTitle,
                            itemTitles = mapOf(inputParams.file to customTitle),
                        )
                    } else {
                        single
                    }
                }
        }

        var currentIndex by remember(effectivePlaylist) { mutableStateOf(effectivePlaylist.clampedStartIndex()) }
        var repeatMode by remember(effectivePlaylist) { mutableStateOf(effectivePlaylist.repeatMode) }
        var shuffle by remember(effectivePlaylist) { mutableStateOf(effectivePlaylist.shuffle) }
        var playOrder by remember(effectivePlaylist) {
            mutableStateOf(
                VideoPlaylistNavigator.buildPlayOrder(
                    size = effectivePlaylist.items.size,
                    currentIndex = effectivePlaylist.clampedStartIndex(),
                    shuffle = effectivePlaylist.shuffle,
                )
            )
        }
        var trackGeneration by remember(effectivePlaylist) { mutableStateOf(0) }
        var pendingSliderSeek by remember(effectivePlaylist) {
            mutableStateOf(inputParams.initialSliderPos.coerceIn(SLIDER_MIN_PER_MILLE, SLIDER_MAX_PER_MILLE))
        }
        var pendingSeekMs by remember(effectivePlaylist) {
            mutableStateOf(inputParams.seekToTimeOnOpen.inWholeMilliseconds.coerceAtLeast(0L))
        }
        var completedPlaylist by remember(effectivePlaylist) { mutableStateOf(false) }

        var overlayEnabled by remember { mutableStateOf(false) }
        var queueOpen by remember { mutableStateOf(false) }
        val coroutineScope = rememberCoroutineScope()

        val streamUri = inputParams.streamUri?.takeIf { it.isNotBlank() }
        val safeIndex = currentIndex.coerceIn(0, effectivePlaylist.items.lastIndex)
        val currentSourceFile = effectivePlaylist.items[safeIndex]
        val currentPlayableFile = remember(currentSourceFile, effectivePlaylist.preferShrunkCopy, streamUri) {
            if (streamUri != null) {
                currentSourceFile
            } else {
                VideoPlaylistNavigator.resolvePlayableFile(currentSourceFile, effectivePlaylist.preferShrunkCopy)
            }
        }
        val playbackKey = streamUri ?: currentPlayableFile.absolutePath

        // Fresh VideoPlayerState per track keeps ComposeMediaPlayer/GStreamer clean on transitions
        // while staying in-place on a single VideoPlayerScreen NavigationNode (#8).
        key(playbackKey, trackGeneration) {
            //https://github.com/kdroidFilter/ComposeMediaPlayer
            val playerState = rememberVideoPlayerState()

            fun persistResumeState() {
                if (!completedPlaylist && effectivePlaylist.isMultiItem && effectivePlaylist.sourceKey != null) {
                    resumeStore.save(
                        sourceKey = effectivePlaylist.sourceKey,
                        trackIndex = safeIndex,
                        positionMs = playerState.currentTime.toLong().coerceAtLeast(0L),
                        sliderPos = playerState.sliderPos,
                    )
                }
            }

            fun jumpToIndex(targetIndex: Int) {
                val clamped = targetIndex.coerceIn(0, effectivePlaylist.items.lastIndex)
                playerState.stop()
                pendingSliderSeek = 0f
                pendingSeekMs = 0L
                currentIndex = clamped
                trackGeneration++
                if (effectivePlaylist.isMultiItem && effectivePlaylist.sourceKey != null) {
                    resumeStore.save(effectivePlaylist.sourceKey, clamped, 0L, 0f)
                }
            }

            fun skipNext() {
                val nextIdx = VideoPlaylistNavigator.nextIndex(
                    currentIndex = safeIndex,
                    size = effectivePlaylist.items.size,
                    repeatMode = repeatMode,
                    playOrder = playOrder,
                    manualSkip = true,
                )
                if (nextIdx != null) {
                    jumpToIndex(nextIdx)
                }
            }

            fun skipPrev() {
                when (
                    val action = VideoPlaylistNavigator.prevAction(
                        currentIndex = safeIndex,
                        size = effectivePlaylist.items.size,
                        repeatMode = repeatMode,
                        playOrder = playOrder,
                        currentTimeMs = playerState.currentTime,
                    )
                ) {
                    VideoPlaylistNavigator.PrevAction.RestartCurrent -> {
                        coroutineScope.launch { playerState.seekTo(SLIDER_MIN_PER_MILLE) }
                    }
                    is VideoPlaylistNavigator.PrevAction.GoToIndex -> {
                        jumpToIndex(action.index)
                    }
                }
            }

            fun openQueueSidePane() {
                overlayEnabled = false
                queueOpen = true
                modalMenuService.showSidePaneOverlay(
                    darkenBackground = true,
                    contents = buildQueueSidePaneContent(
                        playlist = effectivePlaylist,
                        currentIndex = safeIndex,
                        repeatMode = repeatMode,
                        shuffle = shuffle,
                        onGoBack = {
                            modalMenuService.closeSidePaneOverlay(true)
                            queueOpen = false
                            overlayEnabled = true
                        },
                        onToggleShuffle = {
                            val nextShuffle = !shuffle
                            shuffle = nextShuffle
                            playOrder = VideoPlaylistNavigator.buildPlayOrder(
                                size = effectivePlaylist.items.size,
                                currentIndex = safeIndex,
                                shuffle = nextShuffle,
                            )
                            modalMenuService.closeSidePaneOverlay(true)
                            queueOpen = false
                            overlayEnabled = true
                        },
                        onSelectTrack = { idx ->
                            modalMenuService.closeSidePaneOverlay(true)
                            queueOpen = false
                            if (idx != safeIndex) {
                                jumpToIndex(idx)
                            }
                        },
                    ),
                )
            }

            playerState.onPlaybackEnded = {
                if (repeatMode == RepeatMode.ONE) {
                    // ComposeMediaPlayer handles loop = true; if callback still fires, restart cleanly.
                    trackGeneration++
                } else {
                    val nextIdx = VideoPlaylistNavigator.nextIndex(
                        currentIndex = safeIndex,
                        size = effectivePlaylist.items.size,
                        repeatMode = repeatMode,
                        playOrder = playOrder,
                        manualSkip = false,
                    )
                    if (nextIdx != null) {
                        pendingSliderSeek = 0f
                        pendingSeekMs = 0L
                        currentIndex = nextIdx
                        trackGeneration++
                        if (effectivePlaylist.sourceKey != null) {
                            resumeStore.save(effectivePlaylist.sourceKey, nextIdx, 0L, 0f)
                        }
                    } else {
                        completedPlaylist = true
                        resumeStore.clear(effectivePlaylist.sourceKey)
                        inputParams.callOnPlaybackEnd()
                    }
                }
            }

            LaunchedEffect(repeatMode) {
                playerState.loop = (repeatMode == RepeatMode.ONE)
            }

            var hasShownLoadingThrobber by remember { mutableStateOf(false) }
            DisposableEffect(playerState.isLoading, playerState.sliderPos) {
                val isLoading = playerState.isLoading
                val hasStartedPlaying = playerState.sliderPos > 0
                if (isLoading && hasStartedPlaying && !hasShownLoadingThrobber) {
                    modalMenuService.showModalWaitDialog(
                        throbber = true,
                        headerText = "Loading Video...",
                        autoCloseTimeout = 3.seconds,
                        isCancellable = true,
                        onCancel = { navigationNodeTraverser.navigateToRoot() }
                    )
                    hasShownLoadingThrobber = true
                }
                onDispose {
                    if (!hasStartedPlaying) {
                        modalMenuService.closeModalMenu()
                    }
                }
            }

            DisposableEffect(Unit) {
                onDispose {
                    persistResumeState()
                }
            }

            LaunchedEffect(playbackKey, trackGeneration) {
                val initState = if (inputParams.playOnOpen) {
                    InitialPlayerState.PLAY
                } else {
                    InitialPlayerState.PAUSE
                }
                if (streamUri != null) {
                    logger.d(TAG, "Opening video stream URI: ${effectivePlaylist.titleFor(safeIndex)}")
                    playerState.openUri(streamUri, initializeplayerState = initState)
                } else {
                    logger.d(TAG, "Opening video [${safeIndex + 1}/${effectivePlaylist.items.size}]: ${currentPlayableFile.absolutePath}")
                    playerState.openFile(PlatformFile(currentPlayableFile), initializeplayerState = initState)
                }
            }

            LaunchedEffect(playerState.isLoading, playerState.durationText, pendingSliderSeek, pendingSeekMs) {
                if (!playerState.isLoading) {
                    if (pendingSliderSeek > 0f) {
                        val target = pendingSliderSeek
                        pendingSliderSeek = 0f
                        pendingSeekMs = 0L
                        playerState.seekTo(target)
                    } else if (pendingSeekMs > 0L) {
                        val durationMs = VideoPlaylistNavigator.parseDurationTextMs(playerState.durationText)
                        if (durationMs != null && durationMs > 0L) {
                            val target = ((pendingSeekMs.toDouble() / durationMs.toDouble()) * SLIDER_MAX_PER_MILLE)
                                .toFloat()
                                .coerceIn(SLIDER_MIN_PER_MILLE, SLIDER_MAX_PER_MILLE)
                            pendingSeekMs = 0L
                            playerState.seekTo(target)
                        }
                    }
                }
            }

            LaunchedEffect(playerState.isLoading) {
                logger.d(TAG, "isLoading ${playerState.isLoading}, ${
                    Clock.System.now()
                        .toLocalDateTime(TimeZone.currentSystemDefault())
                        .format(LocalDateTime.Formats.ISO)
                }")
            }

            LaunchedEffect(playerState.isPlaying) {
                logger.d(TAG, "isPlaying ${playerState.isPlaying}, ${
                    Clock.System.now()
                        .toLocalDateTime(TimeZone.currentSystemDefault())
                        .format(LocalDateTime.Formats.ISO)
                }")
            }

            LaunchedEffect(playerState.error) {
                playerState.error?.let { error ->
                    logger.e(TAG, "Player error: $error")
                }
            }

            // Claim steering-wheel/radio Prev/NextTrack through TrackButtonArbiter while the overlay
            // is hidden: skips tracks for multi-item playlists, or seeks by 1% for single videos.
            RegisterTrackButtonHandler(
                arbiter = trackButtonArbiter,
                name = TAG,
                priority = TrackButtonPriority.FOREGROUND_APP,
                enabled = !overlayEnabled && !queueOpen,
                onNext = {
                    if (effectivePlaylist.isMultiItem) {
                        skipNext()
                    } else {
                        coroutineScope.launch {
                            playerState.seekTo(steppedSeekPosition(playerState.sliderPos, steps = 1))
                        }
                    }
                },
                onPrev = {
                    if (effectivePlaylist.isMultiItem) {
                        skipPrev()
                    } else {
                        coroutineScope.launch {
                            playerState.seekTo(steppedSeekPosition(playerState.sliderPos, steps = -1))
                        }
                    }
                },
            )

            LaunchedEffect(overlayEnabled, queueOpen) {
                // While controls overlay is hidden: knob click opens overlay and Menu exits.
                // filterEvents = false is required so BMBTMenuPressed reaches this collector.
                if (!overlayEnabled && !queueOpen) {
                    knobListenerService.knobTurnEvents(filterEvents = false)
                        .collect { event ->
                            when (event) {
                                is InputEvent.NavKnobPressed -> {
                                    logger.d(TAG, "Nav knob pressed while no overlay")
                                    overlayEnabled = true
                                }
                                is InputEvent.BMBTMenuPressed -> {
                                    persistResumeState()
                                    playerState.stop()
                                    if (inputParams.endButonGoesBack) {
                                        navigationNodeTraverser.setResultAndGoBack(
                                            this@VideoPlayerScreen,
                                            calculateResultFromState(playerState)
                                        )
                                    } else {
                                        inputParams.callOnPlaybackEnd()
                                    }
                                }
                                else -> {}
                            }
                        }
                }
            }

            Box(
                modifier = Modifier
                    .background(Color.Black)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                VideoPlayerSurface(
                    playerState = playerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable {
                            overlayEnabled = true
                        },
                    contentScale = ContentScale.Fit,
                    overlay = {
                        if (overlayEnabled) {
                            Overlay(
                                params = inputParams,
                                playlist = effectivePlaylist,
                                currentIndex = safeIndex,
                                repeatMode = repeatMode,
                                shuffle = shuffle,
                                playerState = playerState,
                                onRequestOverlayClose = { overlayEnabled = false },
                                onRequestOverlayOpen = { overlayEnabled = true },
                                onPrevTrack = { skipPrev() },
                                onNextTrack = { skipNext() },
                                onCycleRepeatMode = {
                                    repeatMode = repeatMode.next(effectivePlaylist.isMultiItem)
                                },
                                onOpenQueue = { openQueueSidePane() },
                                onExitPlayback = {
                                    persistResumeState()
                                    overlayEnabled = false
                                    playerState.stop()
                                    if (inputParams.endButonGoesBack) {
                                        navigationNodeTraverser.setResultAndGoBack(
                                            this@VideoPlayerScreen,
                                            calculateResultFromState(playerState)
                                        )
                                    } else {
                                        inputParams.callOnPlaybackEnd()
                                    }
                                },
                            )
                        }
                    }
                )
                val theme = ThemeWrapper.ThemeHandle.current
                val playbackErr = playerState.error
                if (playbackErr != null && !overlayEnabled) {
                    Text(
                        text = "Playback error: $playbackErr\nPress knob for controls or Menu to exit",
                        color = theme.statusChipColors.criticalFg,
                        fontSize = theme.smallItem.fontSize,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                } else if (playerState.isLoading && !playerState.hasMedia && !overlayEnabled) {
                    Text(
                        text = "Buffering ${effectivePlaylist.titleFor(safeIndex)}...",
                        color = theme.colors.textMenuColorAccent,
                        fontSize = theme.smallItem.fontSize,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
    }

    @Composable
    fun BoxScope.Overlay(
        params: VideoPlayerScreenParams,
        playlist: VideoPlaylist,
        currentIndex: Int,
        repeatMode: RepeatMode,
        shuffle: Boolean,
        playerState: VideoPlayerState,
        onRequestOverlayClose: () -> Unit,
        onRequestOverlayOpen: () -> Unit,
        onPrevTrack: () -> Unit,
        onNextTrack: () -> Unit,
        onCycleRepeatMode: () -> Unit,
        onOpenQueue: () -> Unit,
        onExitPlayback: () -> Unit,
    ) {
        //VideoPlayerSurface makes this a full size box.
        val scope = rememberCoroutineScope()
        val knobState = setupListener(
            knobListenerService,
            logger,
            "slotLayoutTestWindow"
        )

        Column(
            Modifier.fillMaxHeight()
        ) {
            BmwSingleLineHeader(VideoPlaylistNavigator.formatHeader(playlist, currentIndex, shuffle))

            Spacer(Modifier.weight(2F, true))

            Row(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            ThemeWrapper.ThemeHandle.current.centerGradientWithEdgeHighlight.backgroundGradientColorList
                        )
                    )
            ) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "🡄 ",
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onRequestOverlayClose()
                        }
                    )
                }

                if (playlist.isMultiItem) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            label = "⏮",
                            boxModifier = Modifier,
                            isSmallSize = true,
                            isSelected = (allocatedIndex == currentIndex),
                            chipOrientation = ItemChipOrientation.S,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                onPrevTrack()
                            }
                        )
                    }
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    val isPlaying = playerState.isPlaying
                    MenuItem(
                        label = if (isPlaying) { " ⏸ " } else { " ⏵ " },
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            if (isPlaying) {
                                playerState.pause()
                            } else {
                                playerState.play()
                            }
                        }
                    )
                }

                if (playlist.isMultiItem) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            label = "⏭",
                            boxModifier = Modifier,
                            isSmallSize = true,
                            isSelected = (allocatedIndex == currentIndex),
                            chipOrientation = ItemChipOrientation.S,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                onNextTrack()
                            }
                        )
                    }
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "⏪ ",
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            playerState.pause()
                            playerState.sliderPos = steppedSeekPosition(playerState.sliderPos, steps = -1)
                            playerState.play()
                        }
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = " ⏩",
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            playerState.pause()
                            playerState.sliderPos = steppedSeekPosition(playerState.sliderPos, steps = 1)
                            playerState.play()
                        }
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Seek...",
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onRequestOverlayClose()
                            playerState.pause()
                            scope.launch {
                                modalMenuService.showIntSlider(
                                    hintText = "Seek",
                                    initialValue = playerState.sliderPos.toInt(),
                                    validItems = SLIDER_MIN_PER_MILLE.toInt()..SLIDER_MAX_PER_MILLE.toInt() step SEEK_STEP_PER_MILLE.toInt(),
                                    onCurrentValueChanged = {
                                        playerState.seekTo(it.toFloat())
                                    },
                                    onClose = {
                                        GlobalScope.launch {
                                            playerState.pause()
                                            delay(5)
                                            playerState.play()
                                            delay(5)
                                            playerState.pause()
                                            onRequestOverlayOpen()
                                        }
                                    }
                                )
                            }
                        }
                    )
                }

                if (playlist.isMultiItem) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            label = "Queue",
                            boxModifier = Modifier,
                            isSmallSize = true,
                            isSelected = (allocatedIndex == currentIndex),
                            chipOrientation = ItemChipOrientation.S,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                onOpenQueue()
                            }
                        )
                    }
                }

                Spacer(Modifier.weight(2F, true))

                MenuItem(
                    label = "${playerState.positionText} / ${playerState.durationText}",
                    boxModifier = Modifier,
                    isSmallSize = true,
                    isSelected = false,
                    chipOrientation = ItemChipOrientation.NONE,
                    onClicked = {}
                )

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    val speed = playerState.playbackSpeed
                    val validSpeeds = listOf(0.5F, 1.0F, 1.5F, 2.0F)

                    //Account for float error
                    fun matchSpeedToValidSpeedIndex(): Int {
                        val tolerance = 0.001
                        return validSpeeds.indexOfFirst {
                            abs(speed - it) < tolerance
                        }
                    }

                    MenuItem(
                        label = matchSpeedToValidSpeedIndex().let {
                            when (it) {
                                0 -> "0.5x"
                                1 -> "1.0x"
                                2 -> "1.5x"
                                3 -> "2.0x"
                                else -> "??"
                            }
                        },
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            playerState.playbackSpeed = validSpeeds.circular()[matchSpeedToValidSpeedIndex() + 1]
                        }
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = repeatMode.shortLabel,
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onCycleRepeatMode()
                        }
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "🔉 ",
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            modalVolumePaneService.showVolumePane()
                        }
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = " ⏏ ",
                        boxModifier = Modifier,
                        isSmallSize = true,
                        isSelected = (allocatedIndex == currentIndex),
                        chipOrientation = ItemChipOrientation.S,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onExitPlayback()
                        }
                    )
                }
            }
        }
    }

    private fun calculateResultFromState(playerState: VideoPlayerState): VideoPlayerScreenResult {
        return if (playerState.currentTime == 0.0) {
            VideoPlayerScreenResult.ClosedWithoutPlayback
        } else {
            VideoPlayerScreenResult.PlaybackCompleted(
                timeFromStart = playerState.currentTime.toDuration(DurationUnit.MILLISECONDS)
            )
        }
    }
}
