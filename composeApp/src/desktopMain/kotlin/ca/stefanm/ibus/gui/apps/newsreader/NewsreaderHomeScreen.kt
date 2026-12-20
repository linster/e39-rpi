package ca.stefanm.ibus.gui.apps.newsreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.chat.screens.setup.MatrixAccountsScreen
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Standalone Matrix-backed Newsreader HMI app scaffold (#202).
 *
 * Reads unread Dripfeed articles directly from Trixnity's local H2 timeline store via
 * [MatrixNewsreaderRepository] (no dedicated HTTP client), so previously synced cards
 * stay readable offline. Will be upgraded to the split RemoteCompose card feed in #203/#204
 * and `DripFeedCardDetailsScreen` in #205.
 */
@ScreenDoc(
    screenName = "NewsreaderHomeScreen",
    description = "Matrix-backed Dripfeed Newsreader home screen",
    navigatesTo = [
        ScreenDoc.NavigateTo(NewsreaderSettingsScreen::class, linkDescription = "Settings"),
        ScreenDoc.NavigateTo(MatrixAccountsScreen::class, linkDescription = "Matrix Accounts"),
    ],
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@AppsScreenDocPartition
@AutoDiscover
class NewsreaderHomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val repository: MatrixNewsreaderRepository,
    private val notificationHub: NotificationHub,
    private val modalMenuService: ModalMenuService,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "NewsreaderHomeScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = NewsreaderHomeScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val connectionState by remember { repository.observeConnectionState() }
            .collectAsState(NewsreaderConnectionState.NoAccount)
        val unreadArticles by remember { repository.observeUnreadArticles() }
            .collectAsState(emptyList())
        val availableRooms by remember { repository.observeAvailableRooms() }
            .collectAsState(emptyList())
        val scope = rememberCoroutineScope()

        val displayMetrics = LocalDisplayMetrics.current
        val machineType = remember {
            E39Config.CarPlatformConfigSpec.toCarPlatformConfiguration(configurationStorage.config).machineType
        }
        val activeProfile = DripfeedCardDisplayProfile.resolveFor(displayMetrics, machineType)

        val headerTitle = when (val state = connectionState) {
            is NewsreaderConnectionState.Connected -> "Newsreader (${unreadArticles.size})"
            is NewsreaderConnectionState.OfflineWithCache -> "Newsreader (Offline · ${unreadArticles.size})"
            is NewsreaderConnectionState.LoggedOut -> "Newsreader (Logged Out)"
            NewsreaderConnectionState.NoAccount -> "Newsreader (Setup)"
        }

        val items: List<MenuItem> = buildList {
            when (val state = connectionState) {
                NewsreaderConnectionState.NoAccount -> {
                    add(
                        TextMenuItem(
                            title = "No Matrix account configured",
                            isSelectable = false,
                            onClicked = {},
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Open Matrix Accounts...",
                            onClicked = {
                                navigationNodeTraverser.navigateToNode(MatrixAccountsScreen::class.java)
                            },
                        )
                    )
                }

                is NewsreaderConnectionState.LoggedOut -> {
                    add(
                        TextMenuItem(
                            title = "Matrix account logged out${state.identityLabel?.let { " ($it)" }.orEmpty()}",
                            isSelectable = false,
                            onClicked = {},
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Open Matrix Accounts...",
                            onClicked = {
                                navigationNodeTraverser.navigateToNode(MatrixAccountsScreen::class.java)
                            },
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Retry Matrix Sync",
                            onClicked = {
                                scope.launch {
                                    val ok = repository.retryConnection()
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            if (ok) Notification.NotificationImage.MESSAGE_CIRCLE else Notification.NotificationImage.ALERT_TRIANGLE,
                                            "Newsreader",
                                            if (ok) "Matrix sync restored" else "Matrix account still offline",
                                        )
                                    )
                                }
                            },
                        )
                    )
                }

                is NewsreaderConnectionState.OfflineWithCache,
                is NewsreaderConnectionState.Connected -> {
                    if (state is NewsreaderConnectionState.OfflineWithCache) {
                        add(
                            TextMenuItem(
                                title = "Offline (cached feed) — Retry Sync",
                                onClicked = {
                                    scope.launch {
                                        val ok = repository.retryConnection()
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                if (ok) Notification.NotificationImage.MESSAGE_CIRCLE else Notification.NotificationImage.ALERT_TRIANGLE,
                                                "Newsreader",
                                                if (ok) "Reconnected to Matrix" else "Still offline — showing cached articles",
                                            )
                                        )
                                    }
                                },
                            )
                        )
                    }

                    val firstRoom = availableRooms.firstOrNull()
                    if (firstRoom != null) {
                        add(
                            TextMenuItem(
                                title = "Poll Feeds Now",
                                onClicked = {
                                    scope.launch {
                                        val res = repository.sendCardRpc(
                                            accountId = firstRoom.accountId,
                                            roomId = firstRoom.roomId,
                                            op = "poll",
                                        )
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                if (res.isSuccess) Notification.NotificationImage.MESSAGE_CIRCLE else Notification.NotificationImage.ALERT_TRIANGLE,
                                                "Newsreader",
                                                if (res.isSuccess) "Requested feed poll via Matrix" else "Poll failed: ${res.exceptionOrNull()?.message}",
                                            )
                                        )
                                    }
                                },
                            )
                        )
                    }

                    if (unreadArticles.isEmpty()) {
                        add(
                            TextMenuItem(
                                title = "No unread Dripfeed articles (${activeProfile.wireName})",
                                isSelectable = false,
                                onClicked = {},
                            )
                        )
                    } else {
                        unreadArticles.forEach { article ->
                            val pdfTag = if (article.pdfMxcUri != null) " [PDF]" else ""
                            add(
                                TextMenuItem(
                                    title = "[${article.source}] ${article.title}$pdfTag",
                                    onClicked = {
                                        showArticleQuickActions(article, activeProfile, scope)
                                    },
                                )
                            )
                        }
                    }
                }
            }

            add(
                TextMenuItem(
                    title = "Settings...",
                    onClicked = {
                        navigationNodeTraverser.navigateToNode(NewsreaderSettingsScreen::class.java)
                    },
                )
            )
        }

        key(items.size, connectionState::class) {
            SmoothScroll.MenuWindowSmoothScrollContext().OneColumnSmoothScreen(
                header = headerTitle,
                items = items,
            )
        }
    }

    private fun showArticleQuickActions(
        article: DripfeedMatrixArticle,
        profile: DripfeedCardDisplayProfile,
        scope: kotlinx.coroutines.CoroutineScope,
    ) {
        val hasCard = article.selectCardFor(profile) != null
        val buttons = listOf(
            TextMenuItem(
                title = "Mark Done / Dismiss",
                onClicked = {
                    modalMenuService.closeSidePaneOverlay(true)
                    scope.launch {
                        val res = repository.sendReaction(
                            accountId = article.accountId,
                            roomId = article.roomId,
                            eventId = article.eventId,
                            key = DripfeedMatrixActions.REACT_DISMISS,
                        )
                        notificationHub.postNotificationBackground(
                            Notification(
                                if (res.isSuccess) Notification.NotificationImage.MESSAGE_CIRCLE else Notification.NotificationImage.ALERT_TRIANGLE,
                                "Newsreader",
                                if (res.isSuccess) "Dismissed '${article.title.take(36)}'" else "Dismiss failed",
                            )
                        )
                    }
                },
            ),
            TextMenuItem(
                title = "Save / Bookmark",
                onClicked = {
                    modalMenuService.closeSidePaneOverlay(true)
                    scope.launch {
                        val res = repository.sendReaction(
                            accountId = article.accountId,
                            roomId = article.roomId,
                            eventId = article.eventId,
                            key = DripfeedMatrixActions.REACT_BOOKMARK,
                        )
                        notificationHub.postNotificationBackground(
                            Notification(
                                if (res.isSuccess) Notification.NotificationImage.MESSAGE_CIRCLE else Notification.NotificationImage.ALERT_TRIANGLE,
                                "Newsreader",
                                if (res.isSuccess) "Saved '${article.title.take(36)}'" else "Save failed",
                            )
                        )
                    }
                },
            ),
            TextMenuItem(
                title = "Close",
                onClicked = { modalMenuService.closeSidePaneOverlay(true) },
            ),
        )
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Article Actions",
                text = {
                    InfoLabel(article.source)
                    InfoLabel(article.title)
                    InfoLabel("Profile: ${profile.wireName} (${if (hasCard) "RC card" else "text"})")
                    InfoLabel("PDF: ${if (article.pdfMxcUri != null) "Pre-uploaded" else article.pdfMode.name}")
                },
                buttons = buttons,
            )
        }
    }
}
