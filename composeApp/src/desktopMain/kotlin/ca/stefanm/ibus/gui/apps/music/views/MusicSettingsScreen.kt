package ca.stefanm.ibus.gui.apps.music.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.music.repo.MpdConnectionState
import ca.stefanm.ibus.gui.apps.music.repo.MpdPlaybackState
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.gui.apps.music.repo.MpdSettings
import ca.stefanm.ibus.gui.apps.music.repo.MpdSettingsRepository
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
import ca.stefanm.ibus.gui.menu.widgets.halveIfNotPixelDoubled
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import javax.inject.Inject

@ScreenDoc(
    screenName = "MusicSettingsScreen",
    description = "Configure MPD host, port, password, rescan library, and audio focus",
)
@ScreenDoc.AllowsGoBack
@MusicScreenDocPartition
@AutoDiscover
class MusicSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val settingsRepository: MpdSettingsRepository,
    private val mpdRepository: MpdRepository,
    private val audioFocusSidePane: AudioFocusSidePane,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "MusicSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = MusicSettingsScreen::class.java

    private fun tryChange(change: () -> Unit) {
        try {
            change()
        } catch (e: IllegalArgumentException) {
            notificationHub.postNotificationBackground(
                Notification(
                    Notification.NotificationImage.ALERT_CIRCLE,
                    topText = "Not changed",
                    contentText = e.message ?: "",
                ),
            )
        }
    }

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val settings = settingsRepository.settings.collectAsState().value
        val connectionState = mpdRepository.connectionState.collectAsState().value
        val playbackState = mpdRepository.playbackState.collectAsState().value
        val scope = rememberCoroutineScope()
        val knobState = setupListener(
            knobListenerService = MenuWindowKnobListener.current,
            logger = logger,
            tag = TAG,
        )

        MusicSettingsScreenContent(
            knobState = knobState,
            settings = settings,
            connectionState = connectionState,
            playbackState = playbackState,
            onGoBack = { navigationNodeTraverser.goBack() },
            onSetHost = {
                modalMenuService.showKeyboard(
                    Keyboard.KeyboardType.FULL,
                    settingsRepository.settings.value.host,
                ) { host ->
                    tryChange { settingsRepository.setHost(host) }
                }
            },
            onSetPort = {
                modalMenuService.showKeyboard(
                    Keyboard.KeyboardType.NUMERIC,
                    settingsRepository.settings.value.port.toString(),
                ) { portStr ->
                    tryChange {
                        val parsed = requireNotNull(portStr.trim().toIntOrNull()) {
                            "Invalid port '$portStr'"
                        }
                        settingsRepository.setPort(parsed)
                    }
                }
            },
            onSetPassword = {
                modalMenuService.showKeyboard(
                    Keyboard.KeyboardType.FULL,
                    settingsRepository.settings.value.password,
                ) { password ->
                    tryChange { settingsRepository.setPassword(password) }
                }
            },
            onRescanLibrary = {
                scope.launch {
                    mpdRepository.updateDatabase().fold(
                        onSuccess = { jobId ->
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.MUSIC,
                                    "MPD Library",
                                    "Rescan started (job #$jobId)",
                                ),
                            )
                        },
                        onFailure = { e ->
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.ALERT_TRIANGLE,
                                    "MPD Rescan Failed",
                                    e.message ?: "Unknown error",
                                ),
                            )
                        },
                    )
                }
            },
            onReconnect = {
                scope.launch { mpdRepository.refresh() }
            },
            onAudioFocus = { audioFocusSidePane.show() },
            onResetDefaults = {
                tryChange { settingsRepository.resetToDefaults() }
            },
        )
    }
}

@Composable
internal fun MusicSettingsScreenContent(
    knobState: KnobObserverBuilderState,
    settings: MpdSettings,
    connectionState: MpdConnectionState,
    playbackState: MpdPlaybackState,
    onGoBack: () -> Unit,
    onSetHost: () -> Unit,
    onSetPort: () -> Unit,
    onSetPassword: () -> Unit,
    onRescanLibrary: () -> Unit,
    onReconnect: () -> Unit,
    onAudioFocus: () -> Unit,
    onResetDefaults: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.colors.menuBackground),
    ) {
        BmwSingleLineHeader("Music Settings")

        // Live server & connection status block
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 20.dp.halveIfNotPixelDoubled(),
                    vertical = 8.dp.halveIfNotPixelDoubled(),
                ),
            verticalArrangement = Arrangement.spacedBy(4.dp.halveIfNotPixelDoubled()),
        ) {
            val passwordNote = if (settings.password.isNotEmpty()) " (password set)" else ""
            Text(
                text = "Server: ${settings.target}$passwordNote",
                color = theme.colors.TEXT_WHITE,
                fontSize = theme.smallItem.fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val statusText = when (connectionState) {
                is MpdConnectionState.Connecting -> "Status: connecting..."
                is MpdConnectionState.Connected -> {
                    val scanSuffix = if (playbackState.updatingDb) " (scanning...)" else ""
                    "Status: connected (MPD ${connectionState.serverVersion})$scanSuffix"
                }
                is MpdConnectionState.Disconnected -> "Status: disconnected (${connectionState.reason})"
            }
            Text(
                text = statusText,
                color = theme.colors.textMenuColorAccent,
                fontSize = theme.smallItem.fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // Two-column menu sharing knobState
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(modifier = Modifier.weight(0.5f)) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Go Back",
                        chipOrientation = ItemChipOrientation.W,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onGoBack() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Set Host...",
                        chipOrientation = ItemChipOrientation.W,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSetHost() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Set Port...",
                        chipOrientation = ItemChipOrientation.W,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSetPort() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Set Password...",
                        chipOrientation = ItemChipOrientation.W,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSetPassword() },
                    )
                }
            }
            Column(modifier = Modifier.weight(0.5f)) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Rescan Library",
                        chipOrientation = ItemChipOrientation.E,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onRescanLibrary() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Reconnect",
                        chipOrientation = ItemChipOrientation.E,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onReconnect() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Set Audio Focus",
                        chipOrientation = ItemChipOrientation.E,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onAudioFocus() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = "Reset Defaults",
                        chipOrientation = ItemChipOrientation.E,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onResetDefaults() },
                    )
                }
            }
        }
    }
}
