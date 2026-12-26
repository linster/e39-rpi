package ca.stefanm.ibus.gui.apps.music.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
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
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupPersistedListener
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.PersistedKnobStateHandle
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@ScreenDoc(
    screenName = "MusicQueueScreen",
    description = "Current MPD playback queue",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("queueTrackActions")
@MusicScreenDocPartition
@AutoDiscover
class MusicQueueScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val mpdRepository: MpdRepository,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "MusicQueueScreen"

        /** Persisted rotary-knob & SmoothScroll position across visits to the Queue screen (#217). */
        val KNOB_STATE = PersistedKnobStateHandle()

        internal fun formatQueueRowLabel(song: MpdSong, isCurrent: Boolean): String {
            val prefix = if (isCurrent) "> " else ""
            val index = song.pos?.let { "${it + 1}. " } ?: ""
            val artist = song.artist?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""
            return "$prefix$index${song.displayTitle}$artist"
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = MusicQueueScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val queue = mpdRepository.queue.collectAsState().value
        val playbackState = mpdRepository.playbackState.collectAsState().value
        val scope = rememberCoroutineScope()

        key(playbackState.playlistVersion, queue.size) {
            val knobState = setupPersistedListener(
                handle = KNOB_STATE,
                knobListenerService = MenuWindowKnobListener.current,
                logger = logger,
                tag = TAG,
            )

            MusicQueueScreenContent(
                knobState = knobState,
                logger = logger,
                queue = queue,
                currentSongId = playbackState.currentSong?.id,
                onGoBack = { navigationNodeTraverser.goBack() },
                onClearQueue = { scope.launch { mpdRepository.clearQueue() } },
                onSavePlaylist = { promptSavePlaylist(scope) },
                onSongSelected = { song -> showTrackActions(scope, song) },
            )
        }
    }

    private fun promptSavePlaylist(scope: CoroutineScope) {
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.FULL,
            prefilled = "",
            onTextEntered = { name ->
                val trimmed = name.trim()
                if (trimmed.isNotEmpty()) {
                    scope.launch {
                        mpdRepository.savePlaylist(trimmed).fold(
                            onSuccess = {
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.MUSIC,
                                        "Playlist Saved",
                                        trimmed,
                                    )
                                )
                            },
                            onFailure = { e ->
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.ALERT_TRIANGLE,
                                        "Save Playlist Failed",
                                        e.message ?: "Unknown error",
                                    )
                                )
                            },
                        )
                    }
                }
            },
        )
    }

    @ScreenDoc.SubScreen(
        screenName = "queueTrackActions",
        paneDescription = "Track action side pane for a queued track (Play Now, Remove, Clear Queue)",
    )
    private fun showTrackActions(scope: CoroutineScope, song: MpdSong) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Queue Track",
                text = @Composable {
                    InfoLabel(song.displayTitle, FontWeight.Bold)
                    song.artist?.let { InfoLabel(it) }
                    song.album?.let { InfoLabel(it) }
                },
                buttons = buildList {
                    song.id?.let { id ->
                        add(TextMenuItem("Play Now", onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch { mpdRepository.playId(id) }
                        }))
                        add(TextMenuItem("Remove", onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            scope.launch { mpdRepository.removeFromQueue(id) }
                        }))
                    }
                    add(TextMenuItem("Clear Queue", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch { mpdRepository.clearQueue() }
                    }))
                    add(TextMenuItem("Cancel", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                    }))
                },
            )
        }
    }
}

@Composable
internal fun MusicQueueScreenContent(
    knobState: KnobObserverBuilderState,
    logger: Logger,
    queue: List<MpdSong>,
    currentSongId: Int?,
    onGoBack: () -> Unit,
    onClearQueue: () -> Unit,
    onSavePlaylist: () -> Unit,
    onSongSelected: (MpdSong) -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.colors.menuBackground),
    ) {
        BmwSingleLineHeader("Queue (${queue.size})")

        // Top toolbar sharing knobState with SmoothScroll below
        Row(modifier = Modifier.fillMaxWidth()) {
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(1f),
                    label = "Back",
                    chipOrientation = ItemChipOrientation.N,
                    isSmallSize = true,
                    isSelected = allocatedIndex == currentIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) { onGoBack() },
                )
            }
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(1f),
                    label = "Save...",
                    chipOrientation = ItemChipOrientation.N,
                    isSmallSize = true,
                    isSelected = allocatedIndex == currentIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSavePlaylist() },
                )
            }
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(1f),
                    label = "Clear",
                    chipOrientation = ItemChipOrientation.N,
                    isSmallSize = true,
                    isSelected = allocatedIndex == currentIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) { onClearQueue() },
                )
            }
        }

        val items: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = if (queue.isEmpty()) {
            listOf { allocatedIndex, currentIndex ->
                MenuItem(
                    label = "Queue is empty",
                    labelColor = theme.colors.textMenuColorAccent,
                    chipOrientation = ItemChipOrientation.NONE,
                    isSmallSize = true,
                    isSelected = allocatedIndex == currentIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {},
                )
            }
        } else {
            queue.map { song ->
                val isCurrent = song.id != null && song.id == currentSongId
                val label = MusicQueueScreen.formatQueueRowLabel(song, isCurrent)
                val row: @Composable KnobObserverBuilderScope.(Int, Int) -> Unit = { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = label,
                        labelColor = if (isCurrent) theme.colors.textMenuColorAccent else theme.colors.TEXT_WHITE,
                        chipOrientation = ItemChipOrientation.W,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSongSelected(song) },
                    )
                }
                row
            }
        }

        SmoothScroll.SmoothScroll(
            modifier = Modifier.weight(1f),
            knobState = knobState,
            tag = MusicQueueScreen.TAG,
            logger = logger,
            items = items,
        )
    }
}
