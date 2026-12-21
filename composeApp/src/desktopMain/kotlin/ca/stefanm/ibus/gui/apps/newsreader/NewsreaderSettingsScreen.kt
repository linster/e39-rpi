package ca.stefanm.ibus.gui.apps.newsreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.chat.screens.setup.MatrixAccountsScreen
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.CheckBoxMenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

/**
 * Settings screen for the Matrix-backed Newsreader standalone HMI app (#202).
 */
@ScreenDoc(
    screenName = "NewsreaderSettingsScreen",
    description = "Configure Matrix account, news rooms, PDF layout, and Wi-Fi prefetching for Newsreader",
    navigatesTo = [
        ScreenDoc.NavigateTo(MatrixAccountsScreen::class, linkDescription = "Manage Matrix Accounts"),
    ],
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class NewsreaderSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val settingsRepository: NewsreaderSettingsRepository,
    private val newsreaderRepository: MatrixNewsreaderRepository,
    private val pdfPrefetcher: NewsreaderPdfPrefetcher,
    private val matrixService: MatrixService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "NewsreaderSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = NewsreaderSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val settings by settingsRepository.settings.collectAsState()
        val accounts by matrixService.accounts.collectAsState()
        val rooms by remember { newsreaderRepository.observeAvailableRooms() }.collectAsState(emptyList())
        val unreadArticles by remember { newsreaderRepository.observeUnreadArticles() }.collectAsState(emptyList())
        val connectionState by remember { newsreaderRepository.observeConnectionState() }
            .collectAsState(NewsreaderConnectionState.NoAccount)
        val prefetchProgress by pdfPrefetcher.progress.collectAsState()
        var cachedPdfCount by remember(prefetchProgress.completed) {
            mutableStateOf(pdfPrefetcher.countCachedPdfFiles())
        }

        val selectedAccountLabel = settings.configuredAccountId?.let { configuredId ->
            accounts.firstOrNull { it.id == configuredId }?.identityLabel ?: configuredId.value
        } ?: "Auto (Primary)"

        val roomsLabel = if (settings.roomIds.isEmpty()) {
            "Auto (All Dripfeed rooms)"
        } else {
            "${settings.roomIds.size} pinned room(s)"
        }

        val downloadLabel = if (prefetchProgress.running) {
            "Cancel PDF Download (${prefetchProgress.completed}/${prefetchProgress.total})"
        } else {
            "Download All Unread PDFs (${unreadArticles.size})"
        }

        val items: List<MenuItem> = listOf(
            TextMenuItem(
                title = "Matrix Account: $selectedAccountLabel",
                onClicked = {
                    val options: List<String> = listOf("") + accounts.map { it.id.value }
                    val currentIdx = options.indexOf(settings.matrixAccountId).coerceAtLeast(0)
                    val next = options[(currentIdx + 1) % options.size]
                    settingsRepository.setMatrixAccountId(next)
                },
            ),
            TextMenuItem(
                title = "News Rooms: $roomsLabel",
                onClicked = { showRoomSelectorModal(rooms) },
            ),
            TextMenuItem(
                title = "PDF Layout: ${settings.pdfLayout.displayLabel}",
                onClicked = {
                    val all = E39Config.NewsreaderConfig.PdfLayout.entries
                    val next = all[(settings.pdfLayout.ordinal + 1) % all.size]
                    settingsRepository.setPdfLayout(next)
                },
            ),
            CheckBoxMenuItem(
                title = "Include HN Comments in PDF",
                isChecked = settings.includeHnCommentsInPdf,
                onCheckChanged = { settingsRepository.setIncludeHnCommentsInPdf(it) },
            ),
            CheckBoxMenuItem(
                title = "Prefetch Pre-Uploaded PDFs on Wi-Fi",
                isChecked = settings.prefetchPdfsOnWifi,
                onCheckChanged = { settingsRepository.setPrefetchPdfsOnWifi(it) },
            ),
            CheckBoxMenuItem(
                title = "Auto-Mark Done When Viewed",
                isChecked = settings.autoMarkDoneOnDetailsView,
                onCheckChanged = { settingsRepository.setAutoMarkDoneOnDetailsView(it) },
            ),
            TextMenuItem(
                title = downloadLabel,
                onClicked = {
                    if (prefetchProgress.running) {
                        pdfPrefetcher.cancelActiveDownload()
                    } else {
                        showPrefetchModal(
                            articles = unreadArticles,
                            settings = settings,
                            isOnline = connectionState is NewsreaderConnectionState.Connected,
                        )
                    }
                },
            ),
            TextMenuItem(
                title = "Clear Local PDF Cache ($cachedPdfCount)",
                onClicked = {
                    val removed = pdfPrefetcher.clearLocalPdfCache()
                    cachedPdfCount = pdfPrefetcher.countCachedPdfFiles()
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.MESSAGE_CIRCLE,
                            "Newsreader",
                            "Cleared $removed cached PDF file(s)",
                        )
                    )
                },
            ),
            TextMenuItem(
                title = "Manage Matrix Accounts...",
                onClicked = {
                    navigationNodeTraverser.navigateToNode(MatrixAccountsScreen::class.java)
                },
            ),
        )

        key(items.size) {
            SmoothScroll.MenuWindowSmoothScrollContext().OneColumnSmoothScreen(
                header = "Newsreader Settings",
                items = items,
            )
        }
    }

    private fun showRoomSelectorModal(rooms: List<NewsreaderRoomSummary>) {
        val buttons = buildList<MenuItem> {
            add(
                TextMenuItem(
                    title = "Use Auto (All Dripfeed rooms)",
                    onClicked = {
                        settingsRepository.setRoomIds(emptyList())
                        modalMenuService.closeSidePaneOverlay(true)
                    },
                )
            )
            rooms.forEach { room ->
                val prefix = if (room.isPinned) "[X] " else "[ ] "
                add(
                    TextMenuItem(
                        title = "$prefix${room.displayName}",
                        onClicked = {
                            settingsRepository.toggleRoomId(room.roomId.full)
                            modalMenuService.closeSidePaneOverlay(true)
                        },
                    )
                )
            }
            add(
                TextMenuItem(
                    title = "Close",
                    onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                )
            )
        }
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Newsreader Rooms",
                text = {
                    InfoLabel(
                        if (rooms.isEmpty()) "No synced Matrix rooms available yet."
                        else "Toggle specific rooms or use Auto."
                    )
                },
                buttons = buttons,
            )
        }
    }

    private fun showPrefetchModal(
        articles: List<DripfeedMatrixArticle>,
        settings: NewsreaderSettings,
        isOnline: Boolean,
    ) {
        val preUploadedCount = articles.count { !it.pdfMxcUri.isNullOrBlank() }
        val onDemandEligibleCount = articles.count { !it.pdfMxcUri.isNullOrBlank() || it.pdfMode != DripfeedPdfMode.NONE }

        val buttons = listOf<MenuItem>(
            TextMenuItem(
                title = "Pre-Uploaded Only ($preUploadedCount)",
                onClicked = {
                    modalMenuService.closeSidePaneOverlay(true)
                    pdfPrefetcher.startManualDownloadAll(
                        articles = articles,
                        includeOnDemandRpc = false,
                        layout = settings.pdfLayout,
                        includeComments = settings.includeHnCommentsInPdf,
                        isOnline = isOnline,
                    )
                },
            ),
            TextMenuItem(
                title = "All Unread incl. On-Demand ($onDemandEligibleCount)",
                onClicked = {
                    modalMenuService.closeSidePaneOverlay(true)
                    pdfPrefetcher.startManualDownloadAll(
                        articles = articles,
                        includeOnDemandRpc = true,
                        layout = settings.pdfLayout,
                        includeComments = settings.includeHnCommentsInPdf,
                        isOnline = isOnline,
                    )
                },
            ),
            TextMenuItem(
                title = "Cancel",
                onClicked = { modalMenuService.closeSidePaneOverlay(true) },
            ),
        )
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Download Unread PDFs",
                text = {
                    InfoLabel("Warms Trixnity OkioMediaStore & local cache for offline reading.")
                    InfoLabel(if (isOnline) "Matrix Connected" else "Offline — cached media only")
                },
                buttons = buttons,
            )
        }
    }
}
