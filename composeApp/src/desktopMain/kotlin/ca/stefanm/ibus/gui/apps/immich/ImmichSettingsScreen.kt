package ca.stefanm.ibus.gui.apps.immich

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.ImmichScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.CheckBoxMenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.immich.ImmichClient
import ca.stefanm.ibus.lib.immich.ImmichSettingsRepository
import ca.stefanm.ibus.lib.immich.ImmichUploadQueue
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Knob-controlled Immich server & upload configuration screen shared by the standalone Immich
 * client app, Photo Booth (#232), and File Manager folder sync (#233).
 */
@ScreenDoc(
    screenName = "ImmichSettingsScreen",
    description = "Configure Immich server URL, API key, default album, auto-upload, connection test, and offline retry queue (#232)",
)
@ScreenDoc.AllowsGoBack
@ImmichScreenDocPartition
@AutoDiscover
class ImmichSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val settingsRepository: ImmichSettingsRepository,
    private val immichClient: ImmichClient,
    private val uploadQueue: ImmichUploadQueue,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ImmichSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ImmichSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val settings by settingsRepository.settings.collectAsState()
        val pending by uploadQueue.pending.collectAsState()
        val scope = rememberCoroutineScope()
        var testing by remember { mutableStateOf(false) }
        var retrying by remember { mutableStateOf(false) }

        val urlDisplay = settings.normalizedServerUrl.ifEmpty { "Not set" }
        val albumDisplay = settings.defaultAlbumName.ifBlank { "None" }

        val items: List<MenuItem> = buildList {
            add(
                TextMenuItem(
                    title = "Server URL: $urlDisplay",
                    onClicked = {
                        modalMenuService.showKeyboard(
                            Keyboard.KeyboardType.FULL,
                            settings.normalizedServerUrl,
                        ) { entered ->
                            settingsRepository.setServerUrl(entered)
                        }
                    },
                )
            )
            add(
                TextMenuItem(
                    title = "API Key: ${settings.maskedApiKey}",
                    onClicked = {
                        modalMenuService.showKeyboard(
                            Keyboard.KeyboardType.FULL,
                            settings.apiKey,
                        ) { entered ->
                            settingsRepository.setApiKey(entered)
                        }
                    },
                )
            )
            add(
                TextMenuItem(
                    title = "Default Album: $albumDisplay",
                    onClicked = {
                        modalMenuService.showKeyboard(
                            Keyboard.KeyboardType.FULL,
                            settings.defaultAlbumName,
                        ) { entered ->
                            settingsRepository.setDefaultAlbumName(entered)
                        }
                    },
                )
            )
            add(
                TextMenuItem(
                    title = "Device ID: ${settings.deviceId}",
                    onClicked = {
                        modalMenuService.showKeyboard(
                            Keyboard.KeyboardType.FULL,
                            settings.deviceId,
                        ) { entered ->
                            settingsRepository.setDeviceId(entered)
                        }
                    },
                )
            )
            add(
                CheckBoxMenuItem(
                    title = "Auto-Upload Photo Booth",
                    isChecked = settings.autoUploadPhotoBooth,
                    onCheckChanged = { settingsRepository.setAutoUploadPhotoBooth(it) },
                )
            )
            add(
                TextMenuItem(
                    title = if (testing) "Testing Connection..." else "Test Connection",
                    onClicked = {
                        if (testing) return@TextMenuItem
                        testing = true
                        scope.launch {
                            try {
                                immichClient.ping().fold(
                                    onSuccess = { info ->
                                        val ver = info.version?.let { " ($it)" }.orEmpty()
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.NONE,
                                                "Immich Connected",
                                                "${info.serverUrl}$ver",
                                            )
                                        )
                                    },
                                    onFailure = { err ->
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.ALERT_TRIANGLE,
                                                "Immich Connection Failed",
                                                err.message ?: "Unknown error",
                                            )
                                        )
                                    },
                                )
                            } finally {
                                testing = false
                            }
                        }
                    },
                )
            )
            add(
                TextMenuItem(
                    title = "Required API Key Scopes...",
                    onClicked = {
                        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                            SidePanelMenu.SidePanelMenu(
                                title = "Immich API Scopes",
                                text = {
                                    InfoLabel("Browsing & playback:")
                                    InfoLabel("• asset.read, asset.view, album.read")
                                    InfoLabel("Original video fallback:")
                                    InfoLabel("• asset.download")
                                    InfoLabel("Photo Booth & uploads:")
                                    InfoLabel("• asset.upload, album.create, album.update")
                                },
                                buttons = listOf(
                                    TextMenuItem(
                                        title = "Close",
                                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                                    )
                                ),
                            )
                        }
                    },
                )
            )
            if (pending.isNotEmpty()) {
                add(
                    TextMenuItem(
                        title = if (retrying) {
                            "Retrying Pending (${pending.size})..."
                        } else {
                            "Retry Pending Uploads (${pending.size})"
                        },
                        onClicked = {
                            if (retrying) return@TextMenuItem
                            retrying = true
                            scope.launch {
                                try {
                                    val summary = uploadQueue.retryPendingUploads()
                                    val icon = if (summary.failed > 0 || summary.queuedForRetry > 0) {
                                        Notification.NotificationImage.ALERT_TRIANGLE
                                    } else {
                                        Notification.NotificationImage.NONE
                                    }
                                    notificationHub.postNotificationBackground(
                                        Notification(icon, "Immich Queue", summary.toStatusMessage())
                                    )
                                } finally {
                                    retrying = false
                                }
                            }
                        },
                    )
                )
            }
        }

        key(items.size) {
            SmoothScroll.MenuWindowSmoothScrollContext().OneColumnSmoothScreen(
                header = "Immich Settings",
                logTag = TAG,
                prependGoBackEntry = true,
                items = items,
            )
        }
    }
}
