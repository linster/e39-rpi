package ca.stefanm.ibus.gui.apps.newsreader

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarAdapter
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import java.io.File
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.chat.screens.setup.MatrixAccountsScreen
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.remoteCompose.RemoteComposeBinaryCard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem as ScreenMenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

/**
 * Standalone Matrix-backed Newsreader home screen modeled directly on `InGuidanceSubScreen` (#204):
 *  - Left column (`SmoothScroll`): `Go Back`, `↓ Next Article`, `↑ Prev Article`, `Poll Feeds Now`,
 *    `Filter Room`, `Settings` (plus `Retry Sync` / `Matrix Accounts` when offline or logged out).
 *  - Right column: scrollable feed of native RemoteCompose cards (`#203`) sharing the screen's
 *    [KnobObserverBuilderState] so the user can rotate the knob directly onto a card's
 *    `DONE / DISMISS`, `VIEW MORE`, and `SAVE` buttons and press to act.
 */
@ScreenDoc(
    screenName = "NewsreaderHomeScreen",
    description = "InGuidanceSubScreen-style split scroll page for Matrix Dripfeed RemoteCompose article cards",
    navigatesTo = [
        ScreenDoc.NavigateTo(DripFeedCardDetailsScreen::class, linkDescription = "View More"),
        ScreenDoc.NavigateTo(NewsreaderSettingsScreen::class, linkDescription = "Settings"),
        ScreenDoc.NavigateTo(MatrixAccountsScreen::class, linkDescription = "Matrix Accounts"),
    ],
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@ScreenDoc.OpensSubScreen("roomFilterMenu")
@AppsScreenDocPartition
@AutoDiscover
class NewsreaderHomeScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val repository: MatrixNewsreaderRepository,
    private val settingsRepository: NewsreaderSettingsRepository,
    private val actionDispatcher: MatrixRemoteCardActionDispatcher,
    private val pdfPrefetcher: NewsreaderPdfPrefetcher,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "NewsreaderHomeScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = NewsreaderHomeScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val connectionState by remember { repository.observeConnectionState() }
            .collectAsState(NewsreaderConnectionState.NoAccount)
        val unreadArticles by remember { repository.observeUnreadArticles() }
            .collectAsState(emptyList())
        val availableRooms by remember { repository.observeAvailableRooms() }
            .collectAsState(emptyList())
        val settings by settingsRepository.settings.collectAsState()
        val scope = rememberCoroutineScope()

        // Automatic Wi-Fi prefetch (#208): warm OkioMediaStore & local PDF cache for PRE_UPLOAD articles
        // while connected; cancels cleanly if the user leaves the screen or connectivity drops.
        LaunchedEffect(unreadArticles, connectionState, settings.prefetchPdfsOnWifi, settings.pdfLayout, settings.includeHnCommentsInPdf) {
            if (settings.prefetchPdfsOnWifi && connectionState is NewsreaderConnectionState.Connected && unreadArticles.isNotEmpty()) {
                pdfPrefetcher.prefetchPreUploaded(
                    articles = unreadArticles,
                    layout = settings.pdfLayout,
                    includeComments = settings.includeHnCommentsInPdf,
                    postNotifications = false,
                )
            }
        }

        var selectedRoomFilter by remember { mutableStateOf<RoomId?>(null) }
        var locallyHiddenEventIds by remember { mutableStateOf(emptySet<EventId>()) }

        // Hide articles that were dismissed/bookmarked/auto-marked-done from DripFeedCardDetailsScreen immediately
        LaunchedEffect(incoming) {
            val detailsResult = incoming?.result as? DripFeedCardDetailsScreen.DetailsResult.DismissedOrSaved
            if (detailsResult != null) {
                locallyHiddenEventIds = locallyHiddenEventIds + detailsResult.eventIds
                navigationNodeTraverser.consumeIncomingResult()
            }
        }

        // Clear stale room filter if that room is no longer present
        if (selectedRoomFilter != null && availableRooms.none { it.roomId == selectedRoomFilter }) {
            selectedRoomFilter = null
        }

        val visibleArticles = remember(unreadArticles, selectedRoomFilter, locallyHiddenEventIds) {
            unreadArticles.filter { article ->
                article.eventId !in locallyHiddenEventIds &&
                    (selectedRoomFilter == null || article.roomId == selectedRoomFilter)
            }
        }

        val displayMetrics = LocalDisplayMetrics.current
        val machineType = remember {
            E39Config.CarPlatformConfigSpec.toCarPlatformConfiguration(configurationStorage.config).machineType
        }
        val activeProfile = DripfeedCardDisplayProfile.resolveFor(displayMetrics, machineType)

        val knobState = key(connectionState::class, availableRooms.size > 1) {
            KnobObserverBuilderState.setupListener(
                knobListenerService = knobListenerServiceMain,
                logger = logger,
                tag = TAG,
            )
        }
        val scrollState = rememberScrollState()

        val selectedRoomLabel = selectedRoomFilter?.let { roomId ->
            availableRooms.firstOrNull { it.roomId == roomId }?.displayName ?: roomId.full
        } ?: "All Rooms"

        key(connectionState::class, availableRooms.size > 1) {
            NewsreaderSplitFeedContent(
                knobState = knobState,
                scrollState = scrollState,
                logger = logger,
                connectionState = connectionState,
                articles = visibleArticles,
                activeProfile = activeProfile,
                selectedRoomLabel = selectedRoomLabel,
                canFilterRooms = availableRooms.size > 1,
                onGoBack = { navigationNodeTraverser.goBack() },
                onOpenMatrixAccounts = { navigationNodeTraverser.navigateToNode(MatrixAccountsScreen::class.java) },
                onRetrySync = {
                    scope.launch {
                        val ok = repository.retryConnection()
                        notificationHub.postNotificationBackground(
                            Notification(
                                if (ok) Notification.NotificationImage.MESSAGE_CIRCLE else Notification.NotificationImage.ALERT_TRIANGLE,
                                "Newsreader",
                                if (ok) "Matrix sync restored" else "Still offline — showing cached articles",
                            )
                        )
                    }
                },
                onPollFeeds = {
                    val targetRoom = selectedRoomFilter?.let { id -> availableRooms.firstOrNull { it.roomId == id } }
                        ?: availableRooms.firstOrNull()
                    if (targetRoom == null) {
                        notificationHub.postNotificationBackground(
                            Notification(Notification.NotificationImage.ALERT_TRIANGLE, "Newsreader", "No Matrix news room synced yet")
                        )
                    } else {
                        scope.launch {
                            val res = repository.sendCardRpc(
                                accountId = targetRoom.accountId,
                                roomId = targetRoom.roomId,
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
                    }
                },
                onCycleRoomFilter = {
                    val activeUnread = unreadArticles.filter { it.eventId !in locallyHiddenEventIds }
                    val buttons = buildList<ScreenMenuItem> {
                        val allPrefix = if (selectedRoomFilter == null) "● " else ""
                        add(
                            TextMenuItem(
                                title = "${allPrefix}All Rooms (${activeUnread.size})",
                                onClicked = {
                                    selectedRoomFilter = null
                                    modalMenuService.closeSidePaneOverlay(true)
                                },
                            )
                        )
                        availableRooms.forEach { room ->
                            val count = activeUnread.count { it.roomId == room.roomId }
                            val prefix = if (selectedRoomFilter == room.roomId) "● " else ""
                            add(
                                TextMenuItem(
                                    title = "$prefix${room.displayName} ($count)",
                                    onClicked = {
                                        selectedRoomFilter = room.roomId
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
                            title = "Filter Room",
                            text = {
                                InfoLabel("Select a Matrix news room:")
                            },
                            buttons = buttons,
                        )
                    }
                },
                onOpenSettings = { navigationNodeTraverser.navigateToNode(NewsreaderSettingsScreen::class.java) },
                onCardHostAction = { article, actionName, payload ->
                    val isDismissOrBookmark = actionName == DripfeedMatrixActions.DRIPFEED_DISMISS ||
                        actionName == DripfeedMatrixActions.DRIPFEED_BOOKMARK ||
                        actionName == DripfeedMatrixActions.MATRIX_REDACT ||
                        (actionName == DripfeedMatrixActions.MATRIX_REACT &&
                            payload?.trim() in setOf(DripfeedMatrixActions.REACT_DISMISS, DripfeedMatrixActions.REACT_BOOKMARK, "🗑️", "🗑", "❌", "⭐", "📌"))

                    if (isDismissOrBookmark) {
                        // Optimistically remove the card immediately so knob focus shifts cleanly even offline
                        locallyHiddenEventIds = locallyHiddenEventIds + article.eventId
                    }

                    scope.launch {
                        actionDispatcher.dispatch(
                            accountId = article.accountId,
                            roomId = article.roomId,
                            eventId = article.eventId,
                            actionName = actionName,
                            payload = payload,
                            onViewMore = {
                                DripFeedCardDetailsScreen.openForArticle(navigationNodeTraverser, article)
                            },
                        )
                    }
                },
                onDownloadMxcCard = { article, mxcUri, targetFile ->
                    repository.downloadMxcToFile(article.accountId, mxcUri, targetFile)
                },
            )
        }
    }
}

/**
 * Pure, testable split-scroll feed composable modeled on `InGuidanceSubScreen` (#204).
 */
@Composable
fun NewsreaderSplitFeedContent(
    knobState: KnobObserverBuilderState,
    scrollState: ScrollState,
    logger: Logger,
    connectionState: NewsreaderConnectionState,
    articles: List<DripfeedMatrixArticle>,
    activeProfile: DripfeedCardDisplayProfile,
    selectedRoomLabel: String,
    canFilterRooms: Boolean,
    onGoBack: () -> Unit,
    onOpenMatrixAccounts: () -> Unit,
    onRetrySync: () -> Unit,
    onPollFeeds: () -> Unit,
    onCycleRoomFilter: () -> Unit,
    onOpenSettings: () -> Unit,
    onCardHostAction: (article: DripfeedMatrixArticle, actionName: String, payload: String?) -> Unit,
    modifier: Modifier = Modifier,
    onDownloadMxcCard: suspend (article: DripfeedMatrixArticle, mxcUri: String, targetFile: File) -> Result<File> = { _, _, _ ->
        Result.failure(UnsupportedOperationException("mxc:// card download not configured"))
    },
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val layoutClass = LocalDisplayMetrics.current.layoutClass
    val scope = rememberCoroutineScope()

    // Exact InGuidanceSubScreen pattern: track each card row's top Y for ↑ / ↓ article stepping
    val rowTops = remember { mutableStateMapOf<Int, Int>() }
    var activeCardIndex by remember { mutableStateOf(0) }
    val clampedActiveIndex = if (articles.isEmpty()) 0 else activeCardIndex.coerceIn(0, articles.lastIndex)
    if (activeCardIndex != clampedActiveIndex) {
        activeCardIndex = clampedActiveIndex
    }

    val (leftWeight, rightWeight) = when (layoutClass) {
        DisplayLayoutClass.COMPACT -> 0.38f to 0.62f
        DisplayLayoutClass.STANDARD -> 0.36f to 0.64f
        DisplayLayoutClass.WIDE -> 0.33f to 0.67f
    }

    // Pick the card profile that fits the split feed's actual logical right-pane width cleanly
    // so the action row ([DONE] [VIEW MORE] [SAVE]) never clips on any display density.
    val rightPaneLogicalWidthDp = LocalDisplayMetrics.current.logicalSize.width.value * rightWeight - 22f
    val splitCardProfile = when {
        rightPaneLogicalWidthDp < 300f -> DripfeedCardDisplayProfile.CARDPUTER_320X170
        rightPaneLogicalWidthDp < 420f -> DripfeedCardDisplayProfile.E39_400X234
        else -> activeProfile
    }

    val cardHeightDp = when (layoutClass) {
        DisplayLayoutClass.COMPACT -> 142.dp
        DisplayLayoutClass.STANDARD -> 178.dp
        DisplayLayoutClass.WIDE -> 190.dp
    }

    val countLabel = if (articles.isEmpty()) "0" else "${clampedActiveIndex + 1}/${articles.size}"
    val headerTitle = when (connectionState) {
        is NewsreaderConnectionState.Connected -> "Newsreader ($countLabel)"
        is NewsreaderConnectionState.OfflineWithCache -> "Newsreader · Offline ($countLabel)"
        is NewsreaderConnectionState.LoggedOut -> "Newsreader · Logged Out"
        NewsreaderConnectionState.NoAccount -> "Newsreader · Setup"
    }

    val menuItems = buildList {
        add(TextMenuItem(title = "Go Back", onClicked = onGoBack))
        when (connectionState) {
            NewsreaderConnectionState.NoAccount -> {
                add(TextMenuItem(title = "Matrix Accounts", onClicked = onOpenMatrixAccounts))
            }

            is NewsreaderConnectionState.LoggedOut -> {
                add(TextMenuItem(title = "Matrix Accounts", onClicked = onOpenMatrixAccounts))
                add(TextMenuItem(title = "Retry Sync", onClicked = onRetrySync))
            }

            is NewsreaderConnectionState.OfflineWithCache,
            is NewsreaderConnectionState.Connected -> {
                add(
                    TextMenuItem(
                        title = "↓ Next Article",
                        onClicked = {
                            if (articles.isNotEmpty() && clampedActiveIndex < articles.lastIndex) {
                                val next = clampedActiveIndex + 1
                                activeCardIndex = next
                                scope.launch {
                                    rowTops[next]?.let { scrollState.animateScrollTo(it) }
                                }
                            }
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = "↑ Prev Article",
                        onClicked = {
                            if (articles.isNotEmpty() && clampedActiveIndex > 0) {
                                val prev = clampedActiveIndex - 1
                                activeCardIndex = prev
                                scope.launch {
                                    scrollState.animateScrollTo(rowTops[prev] ?: 0)
                                }
                            }
                        },
                    )
                )
                if (connectionState is NewsreaderConnectionState.OfflineWithCache) {
                    add(TextMenuItem(title = "Retry Sync", onClicked = onRetrySync))
                } else {
                    add(TextMenuItem(title = "Poll Feeds Now", onClicked = onPollFeeds))
                }
                if (canFilterRooms) {
                    add(TextMenuItem(title = "Room: $selectedRoomLabel", onClicked = onCycleRoomFilter))
                }
            }
        }
        add(TextMenuItem(title = "Settings", onClicked = onOpenSettings))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(theme.colors.menuBackground),
    ) {
        BmwSingleLineHeader(headerTitle)

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Left column: InGuidanceSubScreen-style control menu sharing knobState.
            // Keyed by slot index (not label text) so renaming "Room: ..." never re-allocates
            // an item at the end of AllocatedIdManager and breaks top-to-bottom knob order.
            Column(
                modifier = Modifier
                    .weight(leftWeight)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                menuItems.forEachIndexed { slotIdx, item ->
                    key(slotIdx) {
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                label = item.title,
                                chipOrientation = ItemChipOrientation.W,
                                isSelected = allocatedIndex == currentIndex,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    item.onClicked()
                                },
                            )
                        }
                    }
                }
            }

            // Right column: scrollable RemoteCompose card feed with VerticalScrollbar.
            // Only the active card's 3 buttons ([DONE], [VIEW MORE], [SAVE]) register in
            // knobState so knob order is always strictly:
            //   Left controls (top -> bottom) -> Active Card ([DONE] -> [VIEW MORE] -> [SAVE])
            // and never drifts into offscreen cards even with dozens of unread articles.
            Box(
                modifier = Modifier
                    .weight(rightWeight)
                    .fillMaxHeight()
                    .background(theme.colors.menuBackground),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(start = 4.dp, top = 4.dp, end = 18.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (articles.isEmpty()) {
                        EmptyFeedPlaceholder(connectionState = connectionState, activeProfile = activeProfile)
                    } else {
                        articles.forEachIndexed { index, article ->
                            val isActiveCard = index == clampedActiveIndex
                            key(article.eventId.full) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onGloballyPositioned { coords ->
                                            rowTops[index] = coords.positionInParent().y.toInt()
                                        },
                                ) {
                                    val rcPayload = article.selectCardFor(splitCardProfile)
                                    val cardKnobState = if (isActiveCard) knobState else null
                                    var resolvedRcBytes by remember(article.eventId.full, rcPayload?.payloadMxcUri, rcPayload?.sizeBytes) {
                                        mutableStateOf(rcPayload?.bytes?.takeIf { it.isNotEmpty() })
                                    }
                                    LaunchedEffect(rcPayload?.payloadMxcUri) {
                                        val mxc = rcPayload?.payloadMxcUri ?: return@LaunchedEffect
                                        if (resolvedRcBytes != null) return@LaunchedEffect
                                        val cacheDir = File(ConfigurationStorage.e39BaseFolder, "matrix/mxc-rc-cache")
                                        val safeName = mxc.removePrefix("mxc://").replace(Regex("[^a-zA-Z0-9._-]+"), "_") + ".rc"
                                        val target = File(cacheDir, safeName)
                                        val loaded = if (target.isFile && target.length() > 0L) {
                                            runCatching { target.readBytes() }.getOrNull()
                                        } else {
                                            onDownloadMxcCard(article, mxc, target)
                                                .mapCatching { it.readBytes() }
                                                .getOrNull()
                                        }
                                        if (loaded != null && loaded.isNotEmpty()) {
                                            resolvedRcBytes = loaded
                                        }
                                    }
                                    val activeRcBytes = resolvedRcBytes
                                    if (activeRcBytes != null) {
                                        RemoteComposeBinaryCard(
                                            rcBytes = activeRcBytes,
                                            knobState = cardKnobState,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(cardHeightDp),
                                            onHostAction = { actionName, payload ->
                                                activeCardIndex = index
                                                onCardHostAction(article, actionName, payload)
                                            },
                                        )
                                    } else {
                                        FallbackArticleCard(
                                            article = article,
                                            knobState = cardKnobState,
                                            onAction = { actionName, payload ->
                                                activeCardIndex = index
                                                onCardHostAction(article, actionName, payload)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                VerticalScrollbar(
                    modifier = Modifier
                        .fillMaxHeight()
                        .align(Alignment.TopEnd)
                        .padding(end = 2.dp),
                    adapter = ScrollbarAdapter(scrollState),
                    style = ScrollbarStyle(
                        minimalHeight = 16.dp,
                        thickness = 12.dp,
                        shape = RoundedCornerShape(6.dp),
                        hoverDurationMillis = 300,
                        unhoverColor = theme.colors.textMenuColorAccent,
                        hoverColor = theme.colors.textMenuColorAccent,
                    ),
                )
            }
        }
    }
}

@Composable
private fun EmptyFeedPlaceholder(
    connectionState: NewsreaderConnectionState,
    activeProfile: DripfeedCardDisplayProfile,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val message = when (connectionState) {
        NewsreaderConnectionState.NoAccount ->
            "Log into your Dripfeed Matrix server via Matrix Accounts to start receiving news cards."
        is NewsreaderConnectionState.LoggedOut ->
            "Matrix account is logged out. Open Matrix Accounts or select Retry Sync."
        is NewsreaderConnectionState.OfflineWithCache ->
            "Offline with no cached unread Dripfeed cards yet."
        is NewsreaderConnectionState.Connected ->
            "All caught up! No unread Dripfeed articles (${activeProfile.wireName})."
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, theme.colors.sideMenuBorder)
            .padding(10.dp),
    ) {
        Text(
            text = message,
            color = theme.colors.textMenuColorAccent,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
    }
}

/** Fallback native card if a Matrix Dripfeed article event carries no `.rc` binary payload. */
@Composable
private fun FallbackArticleCard(
    article: DripfeedMatrixArticle,
    knobState: KnobObserverBuilderState?,
    onAction: (String, String?) -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, theme.colors.sideMenuBorder)
            .padding(8.dp),
    ) {
        Text(
            text = article.source.uppercase(),
            color = theme.colors.textMenuColorAccent,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = article.title,
            color = theme.colors.TEXT_WHITE,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (article.summary.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = article.summary,
                color = theme.colors.TEXT_WHITE.copy(alpha = 0.85f),
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FallbackCardButton("DONE", knobState) {
                onAction(DripfeedMatrixActions.MATRIX_REACT, DripfeedMatrixActions.REACT_DISMISS)
            }
            FallbackCardButton("VIEW MORE", knobState) {
                onAction(DripfeedMatrixActions.DRIPFEED_VIEW_MORE, article.eventId.full)
            }
            FallbackCardButton("SAVE", knobState) {
                onAction(DripfeedMatrixActions.MATRIX_REACT, DripfeedMatrixActions.REACT_BOOKMARK)
            }
        }
    }
}

@Composable
private fun FallbackCardButton(
    label: String,
    knobState: KnobObserverBuilderState?,
    onClick: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    if (knobState != null) {
        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
            val isSelected = allocatedIndex == currentIndex
            val invoke = CallWhen(currentIndexIs = allocatedIndex) { onClick() }
            Box(
                modifier = Modifier
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) theme.colors.selectedColor else theme.colors.sideMenuBorder)
                    .clickable { invoke() }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(
                    text = label,
                    color = if (isSelected) theme.colors.selectedColor else theme.colors.TEXT_WHITE,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    } else {
        Box(
            modifier = Modifier
                .border(1.dp, theme.colors.sideMenuBorder)
                .clickable { onClick() }
                .padding(horizontal = 6.dp, vertical = 3.dp),
        ) {
            Text(
                text = label,
                color = theme.colors.TEXT_WHITE,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
