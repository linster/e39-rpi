package ca.stefanm.ibus.gui.audio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.audio.nowPlayingReader.NowPlayingTextFieldFlows
import ca.stefanm.ibus.car.audio.nowPlayingReader.RadioTextFields
import ca.stefanm.ibus.gui.apps.music.repo.MpdPlaybackState
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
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
    description = "Show radio status of what is now playing, with inline MPD controls when MPD is active"
)
@ScreenDoc.AllowsGoBack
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

        internal fun formatDuration(seconds: Double): String {
            val total = seconds.toInt().coerceAtLeast(0)
            val hours = total / 3600
            val mins = (total % 3600) / 60
            val secs = total % 60
            return if (hours > 0) {
                "$hours:${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
            } else {
                "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
            }
        }

        internal fun seekSliderProgression(durationSeconds: Double): IntProgression? {
            val total = durationSeconds.toInt()
            if (total <= 0) return null
            val step = when {
                total >= 600 -> 10
                total >= 60 -> 5
                else -> 1
            }
            val last = (total / step) * step
            return if (last >= step) 0..last step step else 0..total step 1
        }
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
            onOpenMusicPlayer = {
                // Wired to MusicPlayerScreen in #114.
                logger.i(TAG, "Music Player screen not wired yet (#114)")
            },
            onSetAudioFocus = { audioFocusSidePane.show() },
        )
    }
}

internal enum class MediaPictogram {
    PREV,
    PLAY,
    PAUSE,
    STOP,
    NEXT,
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
            val isSelected = allocatedIndex == currentIndex
            val openSeek = CallWhen(currentIndexIs = allocatedIndex) { onOpenSeekSlider() }
            NowPlayingSeekBar(
                elapsedSeconds = mpdState.elapsedSeconds,
                durationSeconds = mpdState.durationSeconds,
                isSelected = isSelected,
                onClick = openSeek,
            )
        }

        // Centered compact transport controls: 4-sided bordered buttons with centered white pictograms
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MediaControlButton(
                    modifier = Modifier.weight(1f),
                    pictogram = MediaPictogram.PREV,
                    label = "Prev",
                    isSelected = allocatedIndex == currentIndex,
                    onClick = CallWhen(currentIndexIs = allocatedIndex) { onPrev() },
                )
            }
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                val isPlaying = mpdState.isPlaying
                MediaControlButton(
                    modifier = Modifier.weight(1f),
                    pictogram = if (isPlaying) MediaPictogram.PAUSE else MediaPictogram.PLAY,
                    label = if (isPlaying) "Pause" else "Play",
                    isSelected = allocatedIndex == currentIndex,
                    onClick = CallWhen(currentIndexIs = allocatedIndex) { onTogglePlayPause() },
                )
            }
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MediaControlButton(
                    modifier = Modifier.weight(1f),
                    pictogram = MediaPictogram.STOP,
                    label = "Stop",
                    isSelected = allocatedIndex == currentIndex,
                    onClick = CallWhen(currentIndexIs = allocatedIndex) { onStop() },
                )
            }
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MediaControlButton(
                    modifier = Modifier.weight(1f),
                    pictogram = MediaPictogram.NEXT,
                    label = "Next",
                    isSelected = allocatedIndex == currentIndex,
                    onClick = CallWhen(currentIndexIs = allocatedIndex) { onNext() },
                )
            }
        }
    }
}

/**
 * Compact media control button with a 4-sided theme border (`chipColor` when idle, `selectedColor`
 * when focused by the knob) and a centered crisp white vector pictogram (never emoji-rendered).
 */
@Composable
internal fun MediaControlButton(
    modifier: Modifier = Modifier,
    pictogram: MediaPictogram,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val highlightWidth = theme.smallItem.highlightWidth
    val idleBorderWidth = (highlightWidth * 0.5f).coerceAtLeast(2f)
    val borderColor = if (isSelected) theme.colors.selectedColor else theme.colors.chipColor
    val borderWidth = if (isSelected) highlightWidth else idleBorderWidth
    val iconColor = theme.colors.TEXT_WHITE

    Box(
        modifier = modifier
            .height(48.dp.halveIfNotPixelDoubled())
            .clickable { onClick() }
            .semantics {
                selected = isSelected
                contentDescription = label
            }
            .drawWithContent {
                drawContent()
                val half = borderWidth * 0.5f
                drawRect(
                    color = borderColor,
                    topLeft = Offset(half, half),
                    size = Size(size.width - borderWidth, size.height - borderWidth),
                    style = Stroke(width = borderWidth),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier.size(24.dp.halveIfNotPixelDoubled()),
        ) {
            drawMediaPictogram(pictogram, iconColor)
        }
    }
}

private fun DrawScope.drawMediaPictogram(pictogram: MediaPictogram, color: Color) {
    val w = size.width
    val h = size.height
    when (pictogram) {
        MediaPictogram.PLAY -> {
            val path = Path().apply {
                moveTo(w * 0.22f, h * 0.12f)
                lineTo(w * 0.86f, h * 0.50f)
                lineTo(w * 0.22f, h * 0.88f)
                close()
            }
            drawPath(path, color = color)
        }
        MediaPictogram.PAUSE -> {
            val barW = w * 0.22f
            val top = h * 0.14f
            val barH = h * 0.72f
            drawRect(color = color, topLeft = Offset(w * 0.20f, top), size = Size(barW, barH))
            drawRect(color = color, topLeft = Offset(w * 0.58f, top), size = Size(barW, barH))
        }
        MediaPictogram.STOP -> {
            val side = minOf(w, h) * 0.68f
            drawRect(
                color = color,
                topLeft = Offset((w - side) / 2f, (h - side) / 2f),
                size = Size(side, side),
            )
        }
        MediaPictogram.PREV -> {
            val barW = w * 0.14f
            val top = h * 0.16f
            val barH = h * 0.68f
            drawRect(color = color, topLeft = Offset(w * 0.14f, top), size = Size(barW, barH))
            val tri = Path().apply {
                moveTo(w * 0.84f, top)
                lineTo(w * 0.32f, h * 0.50f)
                lineTo(w * 0.84f, top + barH)
                close()
            }
            drawPath(tri, color = color)
        }
        MediaPictogram.NEXT -> {
            val barW = w * 0.14f
            val top = h * 0.16f
            val barH = h * 0.68f
            val tri = Path().apply {
                moveTo(w * 0.16f, top)
                lineTo(w * 0.68f, h * 0.50f)
                lineTo(w * 0.16f, top + barH)
                close()
            }
            drawPath(tri, color = color)
            drawRect(color = color, topLeft = Offset(w * 0.72f, top), size = Size(barW, barH))
        }
    }
}

@Composable
private fun NowPlayingSeekBar(
    elapsedSeconds: Double,
    durationSeconds: Double,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val highlightWidth = theme.smallItem.highlightWidth
    val selectedColor = theme.colors.selectedColor
    val trackBg = theme.colors.sideMenuBorder
    val trackFill = theme.colors.chipColor
    val thumbRing = theme.colors.chipHighlights
    val fraction = if (durationSeconds > 0.0) {
        (elapsedSeconds / durationSeconds).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .semantics { selected = isSelected }
            .drawWithContent {
                drawContent()
                if (isSelected) {
                    val half = highlightWidth * 0.5f
                    drawRect(
                        color = selectedColor,
                        topLeft = Offset(half, half),
                        size = Size(size.width - highlightWidth, size.height - highlightWidth),
                        style = Stroke(width = highlightWidth),
                    )
                }
            }
            .padding(
                horizontal = 12.dp.halveIfNotPixelDoubled(),
                vertical = 6.dp.halveIfNotPixelDoubled(),
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp.halveIfNotPixelDoubled()),
    ) {
        Text(
            text = NowPlayingMenu.formatDuration(elapsedSeconds),
            color = theme.colors.TEXT_WHITE,
            fontSize = theme.smallItem.fontSize,
        )

        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(20.dp.halveIfNotPixelDoubled()),
        ) {
            val cy = size.height / 2f
            val thumbRadius = (size.height * 0.42f).coerceAtLeast(3f)
            val startX = thumbRadius
            val endX = (size.width - thumbRadius).coerceAtLeast(startX)
            val thumbX = startX + (endX - startX) * fraction
            val trackStroke = (size.height * 0.22f).coerceAtLeast(2f)

            drawLine(
                color = trackBg,
                start = Offset(startX, cy),
                end = Offset(endX, cy),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round,
            )
            if (thumbX > startX) {
                drawLine(
                    color = trackFill,
                    start = Offset(startX, cy),
                    end = Offset(thumbX, cy),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round,
                )
            }
            drawCircle(
                color = trackFill,
                radius = thumbRadius,
                center = Offset(thumbX, cy),
            )
            drawCircle(
                color = thumbRing,
                radius = thumbRadius,
                center = Offset(thumbX, cy),
                style = Stroke(width = (trackStroke * 0.5f).coerceAtLeast(1.5f)),
            )
        }

        Text(
            text = NowPlayingMenu.formatDuration(durationSeconds),
            color = theme.colors.TEXT_WHITE,
            fontSize = theme.smallItem.fontSize,
        )
    }
}
