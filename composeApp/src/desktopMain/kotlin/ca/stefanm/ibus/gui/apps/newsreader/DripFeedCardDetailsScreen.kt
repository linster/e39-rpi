package ca.stefanm.ibus.gui.apps.newsreader

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarAdapter
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.LocationSubjectFactory
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen
import ca.stefanm.ibus.gui.apps.gallery.PhotoCollectionGridScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.pim.calendar.views.parts.NorthButtonRowWithScroll
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

enum class DetailsViewMode {
    READER,
    HN_COMMENTS,
}

/**
 * Tracks articles viewed during a [DripFeedCardDetailsScreen] session so that when
 * `autoMarkDoneOnDetailsView` is enabled, each skimmed article is marked done (`✅`) once
 * when stepping away (`⏴`/`⏵`) or leaving the screen — without overwriting an explicit
 * `Save / Bookmark` or sending duplicate reactions.
 */
internal class DetailsAutoMarkDoneTracker {
    private val viewedById = linkedMapOf<EventId, DripfeedMatrixArticle>()
    private val explicitlyHandled = mutableSetOf<EventId>()
    private val autoDismissed = mutableSetOf<EventId>()

    fun recordViewed(article: DripfeedMatrixArticle) {
        viewedById.putIfAbsent(article.eventId, article)
    }

    fun markExplicitlyHandled(eventId: EventId) {
        explicitlyHandled += eventId
    }

    fun consumePendingAutoDone(
        enabled: Boolean,
        onlyEventId: EventId? = null,
    ): List<DripfeedMatrixArticle> {
        if (!enabled) return emptyList()
        val candidates = if (onlyEventId != null) {
            listOfNotNull(viewedById[onlyEventId])
        } else {
            viewedById.values.toList()
        }
        val toDismiss = candidates.filter { it.eventId !in explicitlyHandled && it.eventId !in autoDismissed }
        toDismiss.forEach { autoDismissed += it.eventId }
        return toDismiss
    }

    fun allHandledEventIds(): Set<EventId> = explicitlyHandled + autoDismissed
}

/**
 * Full-width article reader & action screen opened by a RemoteCompose card's `dripfeed:view_more`
 * HostAction (#205).
 *
 * Uses [NorthButtonRowWithScroll] at the top (`⏷`/`⏶` scroll text, `Menu` opens card actions modal
 * for Mark Done / Save / View PDF / View PDF + HN / Toggle Reader ↔ HN / Go Back, `⏴`/`⏵` steps to
 * previous/next unread article) so even compact screens (`400×234` and `320×170`) devote the full
 * width below the bar to readable article text.
 */
@ScreenDoc(
    screenName = "DripFeedCardDetailsScreen",
    description = "Full-width Dripfeed article reader & HN comments screen with NorthButtonRowWithScroll and Matrix mxc:// PDF handoff",
    navigatesTo = [
        ScreenDoc.NavigateTo(PdfViewerScreen::class, linkDescription = "View PDF / View PDF + HN"),
        ScreenDoc.NavigateTo(MapScreen::class, linkDescription = "Show on Map"),
        ScreenDoc.NavigateTo(PhotoCollectionGridScreen::class, linkDescription = "View Card Pictures Grid"),
        ScreenDoc.NavigateTo(AutoSlideshowScreen::class, linkDescription = "Play Card Pictures Slideshow"),
    ],
)
@ScreenDoc.OptionalParameters(
    parameterType = DripFeedCardDetailsScreen.DripFeedCardDetailsParams::class,
    reason = "Opens a specific DripFeed article eventId; falls back to the unread articles queue when omitted",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("cardDetailsMenu")
@AppsScreenDocPartition
@AutoDiscover
class DripFeedCardDetailsScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val repository: MatrixNewsreaderRepository,
    private val settingsRepository: NewsreaderSettingsRepository,
    private val actionDispatcher: MatrixRemoteCardActionDispatcher,
    private val actionRouter: ActionRouter,
    private val locationSubjectFactory: LocationSubjectFactory,
    private val pdfResolver: NewsreaderPdfResolver,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
) : NavigationNode<DripFeedCardDetailsScreen.DetailsResult> {

    companion object {
        const val TAG = "DripFeedCardDetailsScreen"

        fun openForArticle(
            navigationNodeTraverser: NavigationNodeTraverser,
            article: DripfeedMatrixArticle,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                DripFeedCardDetailsScreen::class.java,
                DripFeedCardDetailsParams(
                    accountId = article.accountId,
                    roomId = article.roomId,
                    eventId = article.eventId,
                    initialArticle = article,
                ),
            )
        }

        /**
         * Resolves a generic [MapPointRequest] for [article] from either parsed Matrix metadata
         * ([DripfeedMatrixArticle.mapPoint]) or any embedded `map:show_poi` / `geo:` HostAction
         * inside the card's inline or locally cached RemoteCompose `.rc` bytes (#234).
         */
        internal fun resolveMapPointForArticle(article: DripfeedMatrixArticle): MapPointRequest? {
            article.mapPoint?.takeIf { it.isValid }?.let { return it }
            for (payload in article.remoteCardProfiles.values) {
                if (payload.bytes.isNotEmpty()) {
                    MatrixRemoteCardActionDispatcher.extractMapPointFromRcBytes(payload.bytes)?.let { return it }
                }
            }
            for (payload in article.remoteCardProfiles.values) {
                val mxc = payload.payloadMxcUri ?: continue
                val cached = NewsreaderHomeScreen.mxcRcCacheFile(mxc)
                if (cached.isFile && cached.length() > 0L) {
                    val bytes = runCatching { cached.readBytes() }.getOrNull() ?: continue
                    MatrixRemoteCardActionDispatcher.extractMapPointFromRcBytes(bytes)?.let { return it }
                }
            }
            return null
        }

        /**
         * Resolves all embedded or `mxc:open_file` images from [article]'s inline or locally
         * cached RemoteCompose `.rc` card payload (#255).
         */
        internal fun resolveImagesForArticle(
            article: DripfeedMatrixArticle,
        ): List<MatrixRemoteCardActionDispatcher.ExtractedCardImage> {
            for (payload in article.remoteCardProfiles.values) {
                if (payload.bytes.isNotEmpty()) {
                    val found = MatrixRemoteCardActionDispatcher.extractImagesFromRcBytes(payload.bytes)
                    if (found.isNotEmpty()) return found
                }
            }
            for (payload in article.remoteCardProfiles.values) {
                val mxc = payload.payloadMxcUri ?: continue
                val cached = NewsreaderHomeScreen.mxcRcCacheFile(mxc)
                if (cached.isFile && cached.length() > 0L) {
                    val bytes = runCatching { cached.readBytes() }.getOrNull() ?: continue
                    val found = MatrixRemoteCardActionDispatcher.extractImagesFromRcBytes(bytes)
                    if (found.isNotEmpty()) return found
                }
            }
            return emptyList()
        }
    }

    private data class SavedDetailsUiState(
        val paramEventId: EventId?,
        val currentEventId: EventId?,
        val viewMode: DetailsViewMode,
        val scrollOffsetPx: Int,
    )

    private var savedDetailsUiState: SavedDetailsUiState? = null

    data class DripFeedCardDetailsParams(
        val accountId: MatrixAccountId,
        val roomId: RoomId,
        val eventId: EventId,
        val initialArticle: DripfeedMatrixArticle? = null,
    )

    sealed class DetailsResult {
        data class DismissedOrSaved(val eventIds: Set<EventId>) : DetailsResult()
        object Closed : DetailsResult()
    }

    private val backgroundDismissScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val thisClass: Class<out NavigationNode<DetailsResult>>
        get() = DripFeedCardDetailsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val params = incoming?.requestParameters as? DripFeedCardDetailsParams
        val restoredState = remember(params?.eventId) {
            savedDetailsUiState?.takeIf { it.paramEventId == params?.eventId }
        }
        var pendingRestore by remember(params?.eventId) { mutableStateOf(restoredState) }
        var navigatingToChild by remember(params?.eventId) { mutableStateOf(false) }

        val unreadArticles by remember { repository.observeUnreadArticles() }.collectAsState(emptyList())
        val connectionState by remember { repository.observeConnectionState() }
            .collectAsState(NewsreaderConnectionState.NoAccount)
        val settings by settingsRepository.settings.collectAsState()
        val scope = rememberCoroutineScope()

        // Snapshot the unread list for this details session so stepping ⏴ / ⏵ stays predictable
        // even as auto-marked-done articles are redacted by Matrix in the background.
        var sessionArticles by remember(params?.eventId) {
            mutableStateOf(listOfNotNull(params?.initialArticle))
        }
        LaunchedEffect(unreadArticles) {
            if (unreadArticles.isNotEmpty() && sessionArticles.size <= 1) {
                sessionArticles = unreadArticles
            }
        }

        val autoMarkTracker = remember(params?.eventId) { DetailsAutoMarkDoneTracker() }
        val latestAutoMarkEnabled by rememberUpdatedState(settings.autoMarkDoneOnDetailsView)

        var currentEventId by remember(params?.eventId) {
            mutableStateOf(restoredState?.currentEventId ?: params?.eventId)
        }
        var viewMode by remember(currentEventId) {
            mutableStateOf(
                if (restoredState?.currentEventId == currentEventId) restoredState?.viewMode ?: DetailsViewMode.READER
                else DetailsViewMode.READER
            )
        }
        var requestedReaderFor by remember { mutableStateOf<EventId?>(null) }
        var requestedCommentsFor by remember { mutableStateOf<EventId?>(null) }

        val navList = if (sessionArticles.isNotEmpty()) sessionArticles else unreadArticles

        val currentArticle: DripfeedMatrixArticle? = remember(navList, unreadArticles, currentEventId, params) {
            val targetId = currentEventId
            if (targetId != null) {
                navList.firstOrNull { it.eventId == targetId }
                    ?: unreadArticles.firstOrNull { it.eventId == targetId }
                    ?: params?.initialArticle?.takeIf { it.eventId == targetId }
            } else {
                navList.firstOrNull() ?: params?.initialArticle
            }
        }

        // Record each article shown on the details screen for optional auto-mark-done on exit/step
        LaunchedEffect(currentArticle?.eventId) {
            currentArticle?.let { autoMarkTracker.recordViewed(it) }
        }

        fun flushAutoMarkDone(onlyEventId: EventId? = null) {
            val pending = autoMarkTracker.consumePendingAutoDone(
                enabled = latestAutoMarkEnabled,
                onlyEventId = onlyEventId,
            )
            if (pending.isEmpty()) return
            backgroundDismissScope.launch {
                for (art in pending) {
                    repository.sendReaction(
                        accountId = art.accountId,
                        roomId = art.roomId,
                        eventId = art.eventId,
                        key = DripfeedMatrixActions.REACT_DISMISS,
                    )
                }
            }
        }

        // (DisposableEffect moved below knobState & scrollState so child navigation preserves scroll/knob focus)

        val currentIndex = remember(navList, currentArticle) {
            if (currentArticle == null) -1 else navList.indexOfFirst { it.eventId == currentArticle.eventId }
        }
        val prevArticle = if (navList.size > 1 && currentIndex >= 0) {
            navList[(currentIndex - 1 + navList.size) % navList.size]
        } else {
            null
        }
        val nextArticle = if (navList.size > 1 && currentIndex >= 0) {
            navList[(currentIndex + 1) % navList.size]
        } else {
            null
        }

        val rpcResults by remember(currentArticle?.accountId, currentArticle?.roomId, currentArticle?.eventId) {
            val art = currentArticle
            if (art != null) {
                repository.observeRpcResults(art.accountId, art.roomId, art.eventId)
            } else {
                kotlinx.coroutines.flow.flowOf(emptyList())
            }
        }.collectAsState(emptyList())

        val readerContent = remember(rpcResults) {
            rpcResults.firstOrNull { it.ok && it.op == "reader" && it.reader != null }?.reader
        }
        val readerError = remember(rpcResults) {
            rpcResults.firstOrNull { !it.ok && it.op == "reader" }?.error
        }
        val commentThread = remember(rpcResults) {
            rpcResults.firstOrNull { it.ok && it.op == "comments" && it.comments != null }?.comments
        }
        val commentsError = remember(rpcResults) {
            rpcResults.firstOrNull { !it.ok && it.op == "comments" }?.error
        }
        val isOnline = connectionState is NewsreaderConnectionState.Connected

        // Auto-request ad-free reader text via Matrix RPC if not already cached in Trixnity's H2 DB
        LaunchedEffect(currentArticle?.eventId, readerContent, isOnline) {
            val art = currentArticle ?: return@LaunchedEffect
            if (readerContent == null && isOnline && requestedReaderFor != art.eventId) {
                requestedReaderFor = art.eventId
                repository.sendCardRpc(
                    accountId = art.accountId,
                    roomId = art.roomId,
                    op = "reader",
                    targetEventId = art.eventId,
                )
            }
        }

        // Auto-request HN comments when the user switches to HN Comments mode
        LaunchedEffect(currentArticle?.eventId, viewMode, commentThread, isOnline) {
            val art = currentArticle ?: return@LaunchedEffect
            if (viewMode == DetailsViewMode.HN_COMMENTS && commentThread == null && isOnline && requestedCommentsFor != art.eventId) {
                requestedCommentsFor = art.eventId
                repository.sendCardRpc(
                    accountId = art.accountId,
                    roomId = art.roomId,
                    op = "comments",
                    targetEventId = art.eventId,
                )
            }
        }

        val knobState = KnobObserverBuilderState.setupListener(
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            tag = TAG,
        )
        val scrollState = rememberScrollState()

        fun snapshotDetailsUiState() {
            navigatingToChild = true
            savedDetailsUiState = SavedDetailsUiState(
                paramEventId = params?.eventId,
                currentEventId = currentEventId,
                viewMode = viewMode,
                scrollOffsetPx = scrollState.value,
            )
        }

        val latestNavigatingToChild by rememberUpdatedState(navigatingToChild)

        // Flush remaining viewed article(s) on real exit; preserve scroll when opening Map/PDF (#234)
        DisposableEffect(params?.eventId) {
            onDispose {
                if (!latestNavigatingToChild) {
                    savedDetailsUiState = null
                    flushAutoMarkDone(onlyEventId = null)
                }
            }
        }

        LaunchedEffect(currentArticle?.eventId, viewMode, pendingRestore) {
            val restore = pendingRestore
            if (restore != null && restore.currentEventId == currentArticle?.eventId) {
                withFrameNanos { }
                if (restore.scrollOffsetPx > 0 && scrollState.maxValue > 0) {
                    scrollState.scrollTo(restore.scrollOffsetPx.coerceAtMost(scrollState.maxValue))
                }
                pendingRestore = null
            } else if (restore == null) {
                scrollState.scrollTo(0)
            }
        }

        fun openPdf(article: DripfeedMatrixArticle, includeComments: Boolean) {
            scope.launch {
                val res = pdfResolver.resolveAndDownloadPdf(
                    article = article,
                    cachedRpcResults = rpcResults,
                    layout = settings.pdfLayout,
                    includeComments = includeComments,
                    isOnline = isOnline,
                    onStatus = { statusText ->
                        notificationHub.postNotificationBackground(
                            Notification(Notification.NotificationImage.MESSAGE_CIRCLE, "Newsreader", statusText)
                        )
                    },
                )
                res.fold(
                    onSuccess = { pdfFile ->
                        snapshotDetailsUiState()
                        PdfViewerScreen.openWithFilename(navigationNodeTraverser, filename = pdfFile)
                    },
                    onFailure = { err ->
                        notificationHub.postNotificationBackground(
                            Notification(
                                Notification.NotificationImage.ALERT_TRIANGLE,
                                "Newsreader PDF",
                                err.message ?: "Could not open PDF",
                            )
                        )
                    },
                )
            }
        }

        fun showCardActionsMenu(article: DripfeedMatrixArticle) {
            val hasKnownPdf = pdfResolver.findKnownPdfMxcUri(
                article = article,
                cachedRpcResults = rpcResults,
                layout = settings.pdfLayout,
                includeComments = false,
            ) != null
            val pdfButtonLabel = if (hasKnownPdf) "View PDF (Cached)" else "View PDF"
            val mapPoint = resolveMapPointForArticle(article)

            val buttons = buildList<MenuItem> {
                add(
                    TextMenuItem(
                        title = "Go Back",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            navigatingToChild = false
                            savedDetailsUiState = null
                            flushAutoMarkDone(onlyEventId = null)
                            val handled = autoMarkTracker.allHandledEventIds()
                            navigationNodeTraverser.setResultAndGoBack(
                                this@DripFeedCardDetailsScreen,
                                if (handled.isNotEmpty()) DetailsResult.DismissedOrSaved(handled) else DetailsResult.Closed,
                            )
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = "Mark Done / Dismiss",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            autoMarkTracker.markExplicitlyHandled(article.eventId)
                            flushAutoMarkDone(onlyEventId = null)
                            scope.launch {
                                actionDispatcher.dispatch(
                                    accountId = article.accountId,
                                    roomId = article.roomId,
                                    eventId = article.eventId,
                                    actionName = DripfeedMatrixActions.MATRIX_REACT,
                                    payload = DripfeedMatrixActions.REACT_DISMISS,
                                )
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@DripFeedCardDetailsScreen,
                                    DetailsResult.DismissedOrSaved(autoMarkTracker.allHandledEventIds()),
                                )
                            }
                        },
                    )
                )
                add(
                    TextMenuItem(
                        title = "Save / Bookmark",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            autoMarkTracker.markExplicitlyHandled(article.eventId)
                            flushAutoMarkDone(onlyEventId = null)
                            scope.launch {
                                actionDispatcher.dispatch(
                                    accountId = article.accountId,
                                    roomId = article.roomId,
                                    eventId = article.eventId,
                                    actionName = DripfeedMatrixActions.MATRIX_REACT,
                                    payload = DripfeedMatrixActions.REACT_BOOKMARK,
                                )
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@DripFeedCardDetailsScreen,
                                    DetailsResult.DismissedOrSaved(autoMarkTracker.allHandledEventIds()),
                                )
                            }
                        },
                    )
                )
                if (article.pdfMode != DripfeedPdfMode.NONE || hasKnownPdf) {
                    add(
                        TextMenuItem(
                            title = pdfButtonLabel,
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                openPdf(article, includeComments = settings.includeHnCommentsInPdf)
                            },
                        )
                    )
                    if (article.hasHnComments && !settings.includeHnCommentsInPdf) {
                        add(
                            TextMenuItem(
                                title = "View PDF + HN",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    openPdf(article, includeComments = true)
                                },
                            )
                        )
                    }
                }
                if (article.hasHnComments || commentThread?.found == true) {
                    add(
                        TextMenuItem(
                            title = if (viewMode == DetailsViewMode.READER) "View HN Comments" else "View Ad-Free Reader",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                viewMode = if (viewMode == DetailsViewMode.READER) {
                                    DetailsViewMode.HN_COMMENTS
                                } else {
                                    DetailsViewMode.READER
                                }
                            },
                        )
                    )
                }
                val locationSubject = mapPoint?.toLocationSubject(locationSubjectFactory)
                if (locationSubject != null) {
                    add(
                        TextMenuItem(
                            title = "Show on Map",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                snapshotDetailsUiState()
                                actionRouter.launch(
                                    subject = locationSubject,
                                    verb = ActionVerb.VIEW,
                                    recipient = ActionRecipient.MAP,
                                )
                            },
                        )
                    )
                }
                val imageCollection = actionDispatcher.buildImageCollectionForArticle(
                    article = article,
                    extracted = resolveImagesForArticle(article),
                )
                if (imageCollection != null) {
                    actionRouter.availableActions(imageCollection).forEach { action ->
                        add(
                            TextMenuItem(
                                title = action.label,
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    snapshotDetailsUiState()
                                    action.invoke()
                                },
                            )
                        )
                    }
                }
                add(
                    TextMenuItem(
                        title = "Close Menu",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    )
                )
            }

            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SidePanelMenu(
                    title = "Article Actions",
                    text = {
                        InfoLabel(article.source)
                        InfoLabel(article.title)
                        InfoLabel(if (isOnline) "Matrix Connected" else "Offline (Cached)")
                    },
                    buttons = buttons,
                )
            }
        }

        DripFeedCardDetailsContent(
            knobState = knobState,
            scrollState = scrollState,
            article = currentArticle,
            readerContent = readerContent,
            readerError = readerError,
            commentThread = commentThread,
            commentsError = commentsError,
            viewMode = viewMode,
            isOnline = isOnline,
            hasPrevious = prevArticle != null,
            hasNext = nextArticle != null,
            onPreviousArticle = {
                prevArticle?.let { prev ->
                    currentArticle?.let { flushAutoMarkDone(onlyEventId = it.eventId) }
                    currentEventId = prev.eventId
                    viewMode = DetailsViewMode.READER
                }
            },
            onNextArticle = {
                nextArticle?.let { next ->
                    currentArticle?.let { flushAutoMarkDone(onlyEventId = it.eventId) }
                    currentEventId = next.eventId
                    viewMode = DetailsViewMode.READER
                }
            },
            onMenuClicked = {
                val art = currentArticle
                if (art != null) {
                    showCardActionsMenu(art)
                } else {
                    navigationNodeTraverser.goBack()
                }
            },
        )
    }
}

/**
 * Pure, testable composable body for [DripFeedCardDetailsScreen] (#205):
 * [NorthButtonRowWithScroll] header bar + full-width scrollable article / HN comments text pane.
 */
@Composable
fun DripFeedCardDetailsContent(
    knobState: KnobObserverBuilderState,
    scrollState: ScrollState,
    article: DripfeedMatrixArticle?,
    readerContent: DripfeedReaderContent?,
    commentThread: DripfeedCommentThread?,
    viewMode: DetailsViewMode,
    isOnline: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPreviousArticle: () -> Unit,
    onNextArticle: () -> Unit,
    onMenuClicked: () -> Unit,
    modifier: Modifier = Modifier,
    readerError: String? = null,
    commentsError: String? = null,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val layoutClass = LocalDisplayMetrics.current.layoutClass
    val scope = rememberCoroutineScope()

    val scrollStepPx = when (layoutClass) {
        DisplayLayoutClass.COMPACT -> 90
        DisplayLayoutClass.STANDARD -> 120
        DisplayLayoutClass.WIDE -> 200
    }
    val headlineFontSp = when (layoutClass) {
        DisplayLayoutClass.COMPACT -> 12.sp
        DisplayLayoutClass.STANDARD -> 14.sp
        DisplayLayoutClass.WIDE -> 17.sp
    }
    val bodyFontSp = when (layoutClass) {
        DisplayLayoutClass.COMPACT -> 10.sp
        DisplayLayoutClass.STANDARD -> 11.5.sp
        DisplayLayoutClass.WIDE -> 14.sp
    }
    val metaFontSp = when (layoutClass) {
        DisplayLayoutClass.COMPACT -> 9.sp
        DisplayLayoutClass.STANDARD -> 10.sp
        DisplayLayoutClass.WIDE -> 12.sp
    }

    val modeTag = when (viewMode) {
        DetailsViewMode.READER -> if (isOnline) "Reader" else "Offline"
        DetailsViewMode.HN_COMMENTS -> "HN"
    }
    val headerLabel = if (article != null) {
        "${article.source.take(14)} · $modeTag"
    } else {
        "Newsreader"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(theme.colors.menuBackground),
    ) {
        NorthButtonRowWithScroll(
            knobState = knobState,
            previousButtonLabel = "⏴",
            nextButtonLabel = "⏵",
            timePeriodLabel = headerLabel,
            onPreviousClicked = { if (hasPrevious) onPreviousArticle() },
            onNextClicked = { if (hasNext) onNextArticle() },
            onMenuClicked = onMenuClicked,
            onUpClicked = {
                scope.launch {
                    scrollState.animateScrollTo((scrollState.value - scrollStepPx).coerceAtLeast(0))
                }
            },
            onDownClicked = {
                scope.launch {
                    scrollState.animateScrollTo((scrollState.value + scrollStepPx).coerceAtMost(scrollState.maxValue))
                }
            },
        )

        Divider(color = theme.colors.sideMenuBorder, thickness = 1.dp)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(start = 10.dp, top = 8.dp, end = 22.dp, bottom = 12.dp),
            ) {
                if (article == null) {
                    Text(
                        text = "No article selected.",
                        color = theme.colors.TEXT_WHITE,
                        fontSize = bodyFontSp,
                    )
                } else {
                    Text(
                        text = readerContent?.title?.takeIf { it.isNotBlank() } ?: article.title,
                        color = theme.colors.TEXT_WHITE,
                        fontSize = headlineFontSp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = headlineFontSp * 1.2f,
                    )

                    val metaParts = buildList {
                        add(article.source)
                        readerContent?.byline?.takeIf { it.isNotBlank() }?.let { add(it) }
                        if (article.pdfMxcUri != null) add("PDF cached")
                    }
                    Text(
                        text = metaParts.joinToString(" · "),
                        color = theme.colors.textMenuColorAccent,
                        fontSize = metaFontSp,
                        modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                    )

                    Divider(color = theme.colors.sideMenuBorder, thickness = 1.dp)
                    Spacer(Modifier.height(6.dp))

                    when (viewMode) {
                        DetailsViewMode.READER -> {
                            val paragraphs = readerContent?.paragraphs.orEmpty()
                            if (paragraphs.isNotEmpty()) {
                                paragraphs.forEach { para ->
                                    Text(
                                        text = para,
                                        color = theme.colors.TEXT_WHITE,
                                        fontSize = bodyFontSp,
                                        lineHeight = bodyFontSp * 1.3f,
                                        modifier = Modifier.padding(bottom = 7.dp),
                                    )
                                }
                            } else {
                                if (article.summary.isNotBlank()) {
                                    Text(
                                        text = article.summary,
                                        color = theme.colors.TEXT_WHITE,
                                        fontSize = bodyFontSp,
                                        lineHeight = bodyFontSp * 1.3f,
                                        modifier = Modifier.padding(bottom = 8.dp),
                                    )
                                }
                                Text(
                                    text = when {
                                        !readerError.isNullOrBlank() -> "Reader unavailable: $readerError"
                                        isOnline -> "Fetching full ad-free reader text via Matrix..."
                                        else -> "Offline — showing synced card summary."
                                    },
                                    color = theme.colors.textMenuColorAccent,
                                    fontSize = metaFontSp,
                                    fontStyle = FontStyle.Italic,
                                )
                            }
                        }

                        DetailsViewMode.HN_COMMENTS -> {
                            when {
                                commentThread != null && commentThread.found && commentThread.comments.isNotEmpty() -> {
                                    val headerInfo = buildList {
                                        commentThread.points?.let { add("$it pts") }
                                        add("${commentThread.totalComments} comments")
                                    }.joinToString(" · ")
                                    Text(
                                        text = "${commentThread.source}: $headerInfo",
                                        color = theme.colors.selectedColor,
                                        fontSize = metaFontSp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(bottom = 6.dp),
                                    )
                                    RenderCommentNodes(
                                        nodes = commentThread.comments,
                                        bodyFontSp = bodyFontSp,
                                        metaFontSp = metaFontSp,
                                    )
                                }

                                commentThread != null && commentThread.found && commentThread.comments.isEmpty() -> {
                                    val pts = commentThread.points?.let { "$it pts · " }.orEmpty()
                                    Text(
                                        text = "${commentThread.source}: ${pts}0 comments yet.",
                                        color = theme.colors.textMenuColorAccent,
                                        fontSize = bodyFontSp,
                                    )
                                }

                                commentThread != null && !commentThread.found -> {
                                    Text(
                                        text = "No Hacker News thread found for this article.",
                                        color = theme.colors.textMenuColorAccent,
                                        fontSize = bodyFontSp,
                                    )
                                }

                                !commentsError.isNullOrBlank() -> {
                                    Text(
                                        text = "Could not load HN comments: $commentsError",
                                        color = theme.colors.textMenuColorAccent,
                                        fontSize = bodyFontSp,
                                    )
                                }

                                else -> {
                                    Text(
                                        text = if (isOnline) {
                                            "Fetching Hacker News comments via Matrix..."
                                        } else {
                                            "Offline — HN comments not cached locally."
                                        },
                                        color = theme.colors.textMenuColorAccent,
                                        fontSize = metaFontSp,
                                        fontStyle = FontStyle.Italic,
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
                    thickness = 10.dp,
                    shape = RoundedCornerShape(5.dp),
                    hoverDurationMillis = 300,
                    unhoverColor = theme.colors.textMenuColorAccent,
                    hoverColor = theme.colors.textMenuColorAccent,
                ),
            )
        }
    }
}

@Composable
private fun RenderCommentNodes(
    nodes: List<DripfeedCommentNode>,
    bodyFontSp: androidx.compose.ui.unit.TextUnit,
    metaFontSp: androidx.compose.ui.unit.TextUnit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    for (node in nodes) {
        val indentDp = (node.depth.coerceIn(0, 4) * 10).dp
        Column(modifier = Modifier.padding(start = indentDp, bottom = 6.dp)) {
            Text(
                text = node.author.ifBlank { "anon" },
                color = theme.colors.textMenuColorAccent,
                fontSize = metaFontSp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = node.text,
                color = theme.colors.TEXT_WHITE,
                fontSize = bodyFontSp,
                lineHeight = bodyFontSp * 1.25f,
            )
        }
        if (node.children.isNotEmpty()) {
            RenderCommentNodes(node.children, bodyFontSp, metaFontSp)
        }
    }
}
