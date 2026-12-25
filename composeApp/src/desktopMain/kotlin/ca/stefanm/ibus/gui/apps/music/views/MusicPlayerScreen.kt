package ca.stefanm.ibus.gui.apps.music.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.gui.apps.music.repo.MpdConnectionState
import ca.stefanm.ibus.gui.apps.music.repo.MpdPlaybackState
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.gui.audio.AudioFocusSidePane
import ca.stefanm.ibus.gui.docs.MusicScreenDocPartition
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.RegisterTrackButtonHandler
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.audio.AudioOutputsRepository
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdSingleMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import javax.inject.Inject

@ScreenDoc(
    screenName = "MusicPlayerScreen",
    description = "Standalone MPD Music Player with playback controls, artwork, seek bar, and options",
    navigatesTo = [
        ScreenDoc.NavigateTo(MusicQueueScreen::class),
        ScreenDoc.NavigateTo(MusicLibraryScreen::class),
        ScreenDoc.NavigateTo(MusicSettingsScreen::class),
    ]
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("musicOptions")
@MusicScreenDocPartition
@AutoDiscover
class MusicPlayerScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val mpdRepository: MpdRepository,
    private val modalMenuService: ModalMenuService,
    private val audioFocusSidePane: AudioFocusSidePane,
    private val audioOutputsRepository: AudioOutputsRepository,
    private val notificationHub: NotificationHub,
    private val trackButtonArbiter: TrackButtonArbiter,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "MusicPlayerScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = MusicPlayerScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val connectionState = mpdRepository.connectionState.collectAsState().value
        val playbackState = mpdRepository.playbackState.collectAsState().value
        val queue = mpdRepository.queue.collectAsState().value
        val scope = rememberCoroutineScope()
        val knobState = setupListener(
            knobListenerService = MenuWindowKnobListener.current,
            logger = logger,
            tag = TAG,
        )

        // While the Music Player screen is open, steering-wheel track buttons always control MPD.
        RegisterTrackButtonHandler(
            arbiter = trackButtonArbiter,
            name = TAG,
            enabled = true,
            onNext = { mpdRepository.next() },
            onPrev = { mpdRepository.previous() },
        )

        LaunchedEffect(Unit) {
            if (audioOutputsRepository.canChange()) {
                audioOutputsRepository.refresh()
            }
        }

        val currentUri = playbackState.currentSong?.file
        var albumArtBitmap by remember(currentUri) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(currentUri) {
            if (currentUri == null) {
                albumArtBitmap = null
                return@LaunchedEffect
            }
            albumArtBitmap = mpdRepository.getAlbumArt(currentUri).getOrNull()?.let { art ->
                withContext(Dispatchers.Default) {
                    runCatching { SkiaImage.makeFromEncoded(art.bytes).toComposeImageBitmap() }.getOrNull()
                }
            }
        }

        MusicPlayerScreenContent(
            knobState = knobState,
            connectionState = connectionState,
            playbackState = playbackState,
            queueSize = queue.size,
            albumArt = albumArtBitmap,
            onOpenSeekSlider = { openSeekSlider(scope, playbackState) },
            onPrev = { scope.launch { mpdRepository.previous() } },
            onTogglePlayPause = { scope.launch { mpdRepository.togglePlayPause() } },
            onStop = { scope.launch { mpdRepository.stop() } },
            onNext = { scope.launch { mpdRepository.next() } },
            onGoBack = { navigationNodeTraverser.goBack() },
            onOpenQueue = { navigationNodeTraverser.navigateToNode(MusicQueueScreen::class.java) },
            onOpenLibrary = { navigationNodeTraverser.navigateToNode(MusicLibraryScreen::class.java) },
            onOpenOptions = { showOptionsMenu(scope, playbackState) },
        )
    }

    private fun openSeekSlider(scope: CoroutineScope, playbackState: MpdPlaybackState) {
        val progression = seekSliderProgression(playbackState.durationSeconds) ?: return
        val initial = playbackState.elapsedSeconds.toInt().coerceIn(progression.first, progression.last)
        var lastSent = initial
        modalMenuService.showIntSlider(
            hintText = "Seek",
            initialValue = initial,
            validItems = progression,
            onCurrentValueChanged = { seconds ->
                if (seconds != lastSent) {
                    lastSent = seconds
                    scope.launch { mpdRepository.seekCur(seconds.toDouble()) }
                }
            },
        )
    }

    private fun openVolumeSlider(scope: CoroutineScope, currentVolume: Int) {
        val initial = (currentVolume / 5) * 5
        var lastSent = initial
        modalMenuService.showIntSlider(
            hintText = "Volume",
            initialValue = initial.coerceIn(0, 100),
            validItems = 0..100 step 5,
            onCurrentValueChanged = { vol ->
                if (vol != lastSent) {
                    lastSent = vol
                    scope.launch { mpdRepository.setVolume(vol) }
                }
            },
        )
    }

    @ScreenDoc.SubScreen(
        screenName = "musicOptions",
        paneDescription = "Scrollable options side pane for volume, repeat/random/single/consume modes, library rescan, audio focus, and music settings",
    )
    private fun showOptionsMenu(scope: CoroutineScope, playbackState: MpdPlaybackState) {
        val singleLabel = when (playbackState.single) {
            MpdSingleMode.OFF -> "Off"
            MpdSingleMode.ON -> "On"
            MpdSingleMode.ONESHOT -> "Once"
        }
        val volumeLabel = playbackState.volume?.let { "Volume ($it%)..." } ?: "Volume..."
        val btOutput = if (audioOutputsRepository.canChange()) {
            audioOutputsRepository.outputs.value.firstOrNull { it.isBluetooth }
        } else {
            null
        }

        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Music Options",
                tag = "$TAG:Options",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = @Composable {
                    val song = playbackState.currentSong
                    if (song != null) {
                        InfoLabel(song.displayTitle, FontWeight.Bold)
                        song.artist?.let { InfoLabel(it) }
                    }
                },
                buttons = buildList {
                    add(TextMenuItem(volumeLabel, onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        openVolumeSlider(scope, playbackState.volume ?: 50)
                    }))
                    if (btOutput != null) {
                        add(TextMenuItem("Regain BT speaker focus", onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch {
                                val liveBt = audioOutputsRepository.refresh().firstOrNull { it.isBluetooth } ?: btOutput
                                audioOutputsRepository.reclaimBluetoothFocus(liveBt).fold(
                                    onSuccess = {
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.BLUETOOTH,
                                                "Bluetooth audio",
                                                "Reclaimed focus on ${liveBt.description}",
                                            )
                                        )
                                    },
                                    onFailure = { e ->
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.ALERT_TRIANGLE,
                                                "Speaker focus not reclaimed",
                                                e.message ?: "Unknown error",
                                            )
                                        )
                                    },
                                )
                            }
                        }))
                    }
                    add(TextMenuItem("Repeat: ${if (playbackState.repeat) "On" else "Off"}", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch { mpdRepository.toggleRepeat() }
                    }))
                    add(TextMenuItem("Random: ${if (playbackState.random) "On" else "Off"}", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch { mpdRepository.toggleRandom() }
                    }))
                    add(TextMenuItem("Single: $singleLabel", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch { mpdRepository.cycleSingle() }
                    }))
                    add(TextMenuItem("Consume: ${if (playbackState.consume) "On" else "Off"}", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch { mpdRepository.toggleConsume() }
                    }))
                    val currentQueueSize = mpdRepository.queue.value.size
                    add(TextMenuItem(
                        title = if (currentQueueSize > 0) "Clear Playlist ($currentQueueSize)" else "Clear Playlist",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            if (currentQueueSize == 0) {
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.MUSIC,
                                        "Playlist Empty",
                                        "Queue is already empty",
                                    )
                                )
                            } else {
                                showConfirmClearPlaylistPane(scope, currentQueueSize)
                            }
                        },
                    ))
                    add(TextMenuItem("Rescan Library", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            mpdRepository.updateDatabase().fold(
                                onSuccess = { jobId ->
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.MUSIC,
                                            "MPD Library",
                                            "Rescan started (job #$jobId)",
                                        )
                                    )
                                },
                                onFailure = { e ->
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.ALERT_TRIANGLE,
                                            "MPD Rescan Failed",
                                            e.message ?: "Unknown error",
                                        )
                                    )
                                },
                            )
                        }
                    }))
                    add(TextMenuItem("Set Audio Focus", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        audioFocusSidePane.show()
                    }))
                    add(TextMenuItem("Music Settings...", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        navigationNodeTraverser.navigateToNode(MusicSettingsScreen::class.java)
                    }))
                },
            )
        }
    }

    private fun showConfirmClearPlaylistPane(scope: CoroutineScope, queueSize: Int) {
        // Go Back-default confirmation side pane so clearing the active queue is deliberate (#216).
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Clear Playlist",
                tag = "$TAG:ConfirmClearPlaylist",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = @Composable {
                    InfoLabel("Clear $queueSize queued ${if (queueSize == 1) "track" else "tracks"}?", FontWeight.Bold)
                },
                buttons = listOf(
                    TextMenuItem("Clear Playlist", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            mpdRepository.clearQueue().fold(
                                onSuccess = {
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.MUSIC,
                                            "Playlist Cleared",
                                            "Playback queue cleared",
                                        )
                                    )
                                },
                                onFailure = { e ->
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.ALERT_TRIANGLE,
                                            "Clear Playlist Failed",
                                            e.message ?: "Unknown error",
                                        )
                                    )
                                },
                            )
                        }
                    }),
                ),
            )
        }
    }
}

@Composable
internal fun MusicPlayerScreenContent(
    knobState: KnobObserverBuilderState,
    connectionState: MpdConnectionState,
    playbackState: MpdPlaybackState,
    queueSize: Int,
    albumArt: ImageBitmap?,
    onOpenSeekSlider: () -> Unit,
    onPrev: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onGoBack: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenOptions: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val spacing = 4.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.colors.menuBackground),
    ) {
        BmwSingleLineHeader("Music Player")

        // Connection / MPD error status banner
        val bannerText = when {
            connectionState is MpdConnectionState.Disconnected -> "MPD disconnected: ${connectionState.reason}"
            connectionState is MpdConnectionState.Connecting -> "Connecting to MPD..."
            playbackState.error != null -> "MPD error: ${playbackState.error}"
            else -> null
        }
        if (bannerText != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.colors.sideMenuBorder)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = bannerText,
                    color = theme.colors.textMenuColorAccent,
                    fontSize = theme.smallItem.fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Main content: artwork + metadata + seek bar + transport buttons
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = spacing),
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top info row: album art thumbnail + track/artist/album + status badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumArtThumbnail(
                    bitmap = albumArt,
                    modifier = Modifier.size(48.dp),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    val song = playbackState.currentSong
                    Text(
                        text = song?.displayTitle ?: "Nothing Playing",
                        color = theme.colors.TEXT_WHITE,
                        fontSize = theme.bigItem.fontSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = song?.artist?.takeIf { it.isNotBlank() } ?: (if (queueSize == 0) "Queue is empty" else "Stopped"),
                        color = theme.colors.textMenuColorAccent,
                        fontSize = theme.smallItem.fontSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    song?.album?.takeIf { it.isNotBlank() }?.let { album ->
                        Text(
                            text = album,
                            color = theme.colors.TEXT_WHITE,
                            fontSize = theme.smallItem.fontSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StatusBadgesLine(playbackState)
                }
            }

            // Selectable seek bar
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MusicSeekBar(
                    elapsedSeconds = playbackState.elapsedSeconds,
                    durationSeconds = playbackState.durationSeconds,
                    isSelected = allocatedIndex == currentIndex,
                    onClick = CallWhen(currentIndexIs = allocatedIndex) { onOpenSeekSlider() },
                )
            }

            // Centered near-square 4-sided bordered white pictogram controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val buttonSize = Modifier
                    .width(34.dp)
                    .height(26.dp)

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MediaControlButton(
                        modifier = buttonSize,
                        pictogram = MediaPictogram.PREV,
                        label = "Prev",
                        isSelected = allocatedIndex == currentIndex,
                        onClick = CallWhen(currentIndexIs = allocatedIndex) { onPrev() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    val isPlaying = playbackState.isPlaying
                    MediaControlButton(
                        modifier = buttonSize,
                        pictogram = if (isPlaying) MediaPictogram.PAUSE else MediaPictogram.PLAY,
                        label = if (isPlaying) "Pause" else "Play",
                        isSelected = allocatedIndex == currentIndex,
                        onClick = CallWhen(currentIndexIs = allocatedIndex) { onTogglePlayPause() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MediaControlButton(
                        modifier = buttonSize,
                        pictogram = MediaPictogram.STOP,
                        label = "Stop",
                        isSelected = allocatedIndex == currentIndex,
                        onClick = CallWhen(currentIndexIs = allocatedIndex) { onStop() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MediaControlButton(
                        modifier = buttonSize,
                        pictogram = MediaPictogram.NEXT,
                        label = "Next",
                        isSelected = allocatedIndex == currentIndex,
                        onClick = CallWhen(currentIndexIs = allocatedIndex) { onNext() },
                    )
                }
            }
        }

        // Bottom two-column menu on shared knobState
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(0.5f)) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Go Back",
                        chipOrientation = ItemChipOrientation.W,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onGoBack() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Queue ($queueSize)",
                        chipOrientation = ItemChipOrientation.W,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onOpenQueue() },
                    )
                }
            }
            Column(modifier = Modifier.weight(0.5f)) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Library",
                        chipOrientation = ItemChipOrientation.E,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onOpenLibrary() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Options...",
                        chipOrientation = ItemChipOrientation.E,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onOpenOptions() },
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBadgesLine(playbackState: MpdPlaybackState) {
    val theme = ThemeWrapper.ThemeHandle.current
    val badges = buildList {
        playbackState.volume?.let { add("VOL $it%") }
        if (playbackState.repeat) add("RPT")
        if (playbackState.random) add("RND")
        when (playbackState.single) {
            MpdSingleMode.ON -> add("SINGLE")
            MpdSingleMode.ONESHOT -> add("1x")
            MpdSingleMode.OFF -> {}
        }
        if (playbackState.consume) add("CSN")
        if (playbackState.updatingDb) add("SCAN")
    }
    if (badges.isNotEmpty()) {
        Text(
            text = badges.joinToString("  ·  "),
            color = theme.colors.textMenuColorAccent,
            fontSize = theme.smallItem.fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AlbumArtThumbnail(
    bitmap: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    Box(
        modifier = modifier
            .background(theme.colors.sideMenuBorder)
            .border(1.dp, theme.colors.chipColor),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Album art",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // Crisp white music-note vector placeholder when no cover art is embedded/present
            val noteColor = theme.colors.TEXT_WHITE
            Canvas(modifier = Modifier.fillMaxSize(0.55f)) {
                val w = size.width
                val h = size.height
                val stroke = (w * 0.11f).coerceAtLeast(2f)
                // Two beamed eighth notes
                drawLine(noteColor, Offset(w * 0.30f, h * 0.72f), Offset(w * 0.30f, h * 0.18f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(noteColor, Offset(w * 0.80f, h * 0.62f), Offset(w * 0.80f, h * 0.10f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(noteColor, Offset(w * 0.30f, h * 0.18f), Offset(w * 0.80f, h * 0.10f), strokeWidth = stroke * 1.4f, cap = StrokeCap.Round)
                drawCircle(noteColor, radius = w * 0.15f, center = Offset(w * 0.22f, h * 0.76f))
                drawCircle(noteColor, radius = w * 0.15f, center = Offset(w * 0.72f, h * 0.66f))
            }
        }
    }
}
