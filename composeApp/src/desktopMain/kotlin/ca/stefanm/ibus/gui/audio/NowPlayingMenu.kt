package ca.stefanm.ibus.gui.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.audio.nowPlayingReader.NowPlayingTextFieldFlows
import ca.stefanm.ibus.car.audio.nowPlayingReader.RadioTextFields
import ca.stefanm.ibus.gui.apps.music.repo.MpdPlaybackState
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.gui.apps.music.views.MediaControlButton
import ca.stefanm.ibus.gui.apps.music.views.MediaPictogram
import ca.stefanm.ibus.gui.apps.music.views.MusicPlayerScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicSeekBar
import ca.stefanm.ibus.gui.apps.music.views.formatMusicDuration
import ca.stefanm.ibus.gui.apps.music.views.seekSliderProgression
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.docs.MusicScreenDocPartition
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwFullScreenTrackInfoHeader
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.halveIfNotPixelDoubled
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import javax.inject.Inject

@ScreenDoc(
    screenName = "NowPlayingMenu",
    description = "Show radio status of what is now playing, with inline MPD controls when MPD is active",
    navigatesTo = [
        ScreenDoc.NavigateTo(MusicPlayerScreen::class),
    ]
)
@ScreenDoc.AllowsGoBack
@MusicScreenDocPartition
@AppsScreenDocPartition
@AutoDiscover
class NowPlayingMenu @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val audioFocusSidePane: AudioFocusSidePane,
    private val mpdRepository: MpdRepository,
    private val modalMenuService: ModalMenuService,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "NowPlayingMenu"

        internal fun formatDuration(seconds: Double): String = formatMusicDuration(seconds)

        internal fun seekSliderProgression(durationSeconds: Double): IntProgression? =
            ca.stefanm.ibus.gui.apps.music.views.seekSliderProgression(durationSeconds)
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = NowPlayingMenu::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val header: State<RadioTextFields> =
            NowPlayingTextFieldFlows.radioTextFieldsFlow.collectAsState(RadioTextFields())
        val mpdState: MpdPlaybackState =
            mpdRepository.playbackState.collectAsState().value
        val scope = rememberCoroutineScope()
        val knobState = setupListener(
            knobListenerService = MenuWindowKnobListener.current,
            logger = logger,
            tag = TAG,
        )

        NowPlayingMenuContent(
            knobState = knobState,
            radioHeader = header.value,
            mpdState = mpdState,
            onOpenSeekSlider = {
                val progression = seekSliderProgression(mpdState.durationSeconds)
                if (progression != null) {
                    val initial = mpdState.elapsedSeconds.toInt().coerceIn(progression.first, progression.last)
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
            },
            onPrev = { scope.launch { mpdRepository.previous() } },
            onTogglePlayPause = { scope.launch { mpdRepository.togglePlayPause() } },
            onStop = { scope.launch { mpdRepository.stop() } },
            onNext = { scope.launch { mpdRepository.next() } },
            onGoBack = { navigationNodeTraverser.goBack() },
            onOpenMusicPlayer = { navigationNodeTraverser.navigateToNode(MusicPlayerScreen::class.java) },
            onSetAudioFocus = { audioFocusSidePane.show() },
        )
    }
}

@Composable
internal fun NowPlayingMenuContent(
    knobState: KnobObserverBuilderState,
    radioHeader: RadioTextFields,
    mpdState: MpdPlaybackState,
    onOpenSeekSlider: () -> Unit,
    onPrev: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onGoBack: () -> Unit,
    onOpenMusicPlayer: () -> Unit,
    onSetAudioFocus: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.colors.menuBackground),
    ) {
        // Top: screen header + radio / active track info
        Column(modifier = Modifier.fillMaxWidth()) {
            BmwSingleLineHeader("Now Playing")
            BmwFullScreenTrackInfoHeader(
                t0 = radioHeader.t0,
                t1 = radioHeader.t1,
                t2 = radioHeader.t2,
                t3 = radioHeader.t3,
                t4 = radioHeader.t4,
                t5 = radioHeader.t5,
                t6 = radioHeader.t6,
            )
        }

        // Middle: compact MPD controls (shown only when MPD has an active track)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (mpdState.hasActiveTrack) {
                NowPlayingMpdControls(
                    knobState = knobState,
                    mpdState = mpdState,
                    onOpenSeekSlider = onOpenSeekSlider,
                    onPrev = onPrev,
                    onTogglePlayPause = onTogglePlayPause,
                    onStop = onStop,
                    onNext = onNext,
                )
            }
        }

        // Bottom: two-column menu sharing knobState (Go Back aligned on top row with Music Player)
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
            }
            Column(modifier = Modifier.weight(0.5f)) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Music Player",
                        chipOrientation = ItemChipOrientation.E,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onOpenMusicPlayer() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Set Audio Focus",
                        chipOrientation = ItemChipOrientation.E,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSetAudioFocus() },
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingMpdControls(
    knobState: KnobObserverBuilderState,
    mpdState: MpdPlaybackState,
    onOpenSeekSlider: () -> Unit,
    onPrev: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
) {
    val spacing = 8.dp.halveIfNotPixelDoubled()

    Column(
        modifier = Modifier
            .fillMaxWidth(0.90f)
            .wrapContentHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        // Selectable seek/progress bar: pressing opens ModalMenuService.showIntSlider
        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
            MusicSeekBar(
                elapsedSeconds = mpdState.elapsedSeconds,
                durationSeconds = mpdState.durationSeconds,
                isSelected = allocatedIndex == currentIndex,
                onClick = CallWhen(currentIndexIs = allocatedIndex) { onOpenSeekSlider() },
            )
        }

        // Centered compact transport controls: 4-sided bordered near-square buttons with centered white pictograms
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp.halveIfNotPixelDoubled(), Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val buttonSize = Modifier
                .width(68.dp.halveIfNotPixelDoubled())
                .height(56.dp.halveIfNotPixelDoubled())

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
                val isPlaying = mpdState.isPlaying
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
}
