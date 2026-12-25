package ca.stefanm.ibus.gui.apps.immich

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenFileSelectionResultHelper
import ca.stefanm.ibus.gui.docs.ImmichScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambdas
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.immich.ImmichAlbumSummary
import ca.stefanm.ibus.lib.immich.ImmichClient
import ca.stefanm.ibus.lib.immich.ImmichServerInfo
import ca.stefanm.ibus.lib.immich.ImmichSettingsRepository
import ca.stefanm.ibus.lib.immich.ImmichUploadQueue
import kotlinx.coroutines.launch
import javax.inject.Inject

private sealed interface ImmichConnectionState {
    object Unconfigured : ImmichConnectionState
    object Checking : ImmichConnectionState
    data class Connected(
        val info: ImmichServerInfo,
        val albums: List<ImmichAlbumSummary>,
    ) : ImmichConnectionState
    data class Offline(val reason: String) : ImmichConnectionState
}

/**
 * Standalone Immich client app home screen (#232).
 *
 * Displays live server connectivity & pending upload queue status, lets the user upload media
 * files, retry offline queued uploads, and open [ImmichSettingsScreen]. Designed as the root
 * hub for future photo grid view and album viewer screens.
 */
@ScreenDoc(
    screenName = "ImmichClientHomeScreen",
    description = "Home screen for the standalone Immich client app showing server status, photo grid, albums, upload queue, media upload, and settings (#232)",
    navigatesTo = [
        ScreenDoc.NavigateTo(ImmichPhotoGridScreen::class, linkDescription = "All Photos Grid"),
        ScreenDoc.NavigateTo(ImmichAlbumsScreen::class, linkDescription = "Albums"),
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "Upload Photo"),
        ScreenDoc.NavigateTo(ImmichSettingsScreen::class, linkDescription = "Immich Settings"),
    ],
)
@ScreenDoc.AllowsGoBack
@ImmichScreenDocPartition
@AutoDiscover
class ImmichClientHomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val settingsRepository: ImmichSettingsRepository,
    private val immichClient: ImmichClient,
    private val uploadQueue: ImmichUploadQueue,
    private val fileSelectionResultHelper: FileManagerScreenFileSelectionResultHelper,
    private val notificationHub: NotificationHub,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ImmichClientHomeScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ImmichClientHomeScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incomingResult ->
        val settings by settingsRepository.settings.collectAsState()
        val pending by uploadQueue.pending.collectAsState()
        val scope = rememberCoroutineScope()
        val theme = ThemeWrapper.ThemeHandle.current

        var connectionState by remember {
            mutableStateOf<ImmichConnectionState>(
                if (settings.isConfigured) ImmichConnectionState.Checking else ImmichConnectionState.Unconfigured
            )
        }
        var retrying by remember { mutableStateOf(false) }
        var uploading by remember { mutableStateOf(false) }
        var lastHandledResult by remember { mutableStateOf<Navigator.IncomingResult?>(null) }

        suspend fun refreshServerStatus(postNotification: Boolean) {
            if (!settings.isConfigured) {
                connectionState = ImmichConnectionState.Unconfigured
                if (postNotification) {
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.ALERT_TRIANGLE,
                            "Immich Not Configured",
                            "Open Settings to enter server URL & API key.",
                        )
                    )
                }
                return
            }
            connectionState = ImmichConnectionState.Checking
            immichClient.ping().fold(
                onSuccess = { info ->
                    val albums = immichClient.listAlbums().getOrDefault(emptyList())
                    connectionState = ImmichConnectionState.Connected(info = info, albums = albums)
                    if (postNotification) {
                        val detail = if (!info.version.isNullOrBlank()) {
                            "${info.version} · ${albums.size} album(s)"
                        } else {
                            "${info.serverUrl} · ${albums.size} album(s)"
                        }
                        notificationHub.postNotificationBackground(
                            Notification(
                                Notification.NotificationImage.NONE,
                                "Immich Connected",
                                detail,
                            )
                        )
                    }
                },
                onFailure = { err ->
                    val reason = err.message ?: "Server unreachable"
                    connectionState = ImmichConnectionState.Offline(reason)
                    if (postNotification) {
                        notificationHub.postNotificationBackground(
                            Notification(
                                Notification.NotificationImage.ALERT_TRIANGLE,
                                "Immich Unreachable",
                                reason,
                            )
                        )
                    }
                },
            )
        }

        LaunchedEffect(settings.normalizedServerUrl, settings.apiKey) {
            refreshServerStatus(postNotification = false)
        }

        LaunchedEffect(incomingResult) {
            if (incomingResult != null && incomingResult !== lastHandledResult) {
                lastHandledResult = incomingResult
                val selectedFile = fileSelectionResultHelper.parseSelectedFile(incomingResult)
                if (selectedFile != null) {
                    uploading = true
                    try {
                        val summary = uploadQueue.uploadNowOrEnqueue(listOf(selectedFile))
                        val icon = if (summary.failed > 0 || summary.queuedForRetry > 0) {
                            Notification.NotificationImage.ALERT_TRIANGLE
                        } else {
                            Notification.NotificationImage.NONE
                        }
                        notificationHub.postNotificationBackground(
                            Notification(icon, "Immich Upload", summary.toStatusMessage())
                        )
                        if (summary.uploaded > 0 || summary.duplicates > 0) {
                            refreshServerStatus(postNotification = false)
                        }
                    } finally {
                        uploading = false
                    }
                }
            }
        }

        val albumCount = (connectionState as? ImmichConnectionState.Connected)?.albums?.size
        val items: List<TextMenuItem> = buildList {
            if (settings.isConfigured) {
                add(
                    TextMenuItem(
                        title = "All Photos",
                        onClicked = {
                            ImmichPhotoGridScreen.openAllPhotos(navigationNodeTraverser)
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = if (albumCount != null) "Albums ($albumCount)" else "Albums",
                        onClicked = {
                            navigationNodeTraverser.navigateToNode(ImmichAlbumsScreen::class.java)
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = if (uploading) "Uploading Photo..." else "Upload Photo...",
                        onClicked = {
                            if (uploading) return@TextMenuItem
                            FileManagerScreen.openForFileSelection(
                                navigationNodeTraverser = navigationNodeTraverser,
                                filter = Filter.PicturesAndVideos,
                            )
                        },
                    )
                )
            }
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
                                    refreshServerStatus(postNotification = false)
                                } finally {
                                    retrying = false
                                }
                            }
                        },
                    )
                )
            }
            add(
                TextMenuItem(
                    title = if (connectionState is ImmichConnectionState.Checking) {
                        "Checking Server..."
                    } else {
                        "Refresh Server Status"
                    },
                    onClicked = {
                        if (connectionState is ImmichConnectionState.Checking) return@TextMenuItem
                        scope.launch { refreshServerStatus(postNotification = true) }
                    },
                )
            )
            add(
                TextMenuItem(
                    title = "Settings",
                    onClicked = {
                        navigationNodeTraverser.navigateToNode(ImmichSettingsScreen::class.java)
                    },
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.colors.menuBackground),
        ) {
            BmwSingleLineHeader("Immich")

            ImmichStatusStrip(
                connectionState = connectionState,
                pendingCount = pending.size,
                defaultAlbumName = settings.defaultAlbumName,
            )

            key(items.size) {
                SmoothScroll.MenuWindowSmoothScrollContext(TAG).SmoothScroll(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    prependGoBackEntry = true,
                    items = items.toDynamicLambdas(),
                )
            }
        }
    }
}

@Composable
private fun ImmichStatusStrip(
    connectionState: ImmichConnectionState,
    pendingCount: Int,
    defaultAlbumName: String,
) {
    val theme = ThemeWrapper.ThemeHandle.current

    val (headline, headlineColor, bgColor) = when (connectionState) {
        ImmichConnectionState.Unconfigured -> Triple(
            "Not configured — open Settings",
            theme.statusChipColors.warningFg,
            theme.statusChipColors.warningBg,
        )
        ImmichConnectionState.Checking -> Triple(
            "Connecting to Immich...",
            theme.colors.TEXT_WHITE,
            theme.colors.sideMenuBorder,
        )
        is ImmichConnectionState.Connected -> {
            val ver = connectionState.info.version?.let { " · $it" }.orEmpty()
            Triple(
                "Connected · ${connectionState.info.serverUrl}$ver",
                theme.colors.TEXT_WHITE,
                theme.colors.sideMenuBorder,
            )
        }
        is ImmichConnectionState.Offline -> Triple(
            "Offline · ${connectionState.reason}",
            theme.statusChipColors.criticalFg,
            theme.statusChipColors.criticalBg,
        )
    }

    val subline = buildList {
        if (connectionState is ImmichConnectionState.Connected) {
            val n = connectionState.albums.size
            add(if (n == 1) "1 album" else "$n albums")
        }
        if (pendingCount > 0) {
            add("$pendingCount pending")
        } else {
            add("Queue clear")
        }
        if (defaultAlbumName.isNotBlank()) {
            add("Album: $defaultAlbumName")
        }
    }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .border(1.dp, theme.colors.sideMenuBorder)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = headline,
                color = headlineColor,
                fontSize = theme.smallItem.fontSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = subline,
            color = theme.colors.textMenuColorAccent,
            fontSize = theme.smallItem.fontSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
