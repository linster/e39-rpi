package ca.stefanm.ibus.gui.apps.newsreader

import androidx.compose.foundation.rememberScrollState
import androidx.compose.remote.creation.dsl.AndroidX
import androidx.compose.remote.creation.dsl.Modifier as RcModifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcHeaderTag
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.border
import androidx.compose.remote.creation.dsl.createRcBuffer
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.rcColor
import androidx.compose.remote.creation.dsl.rsp
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64
import javax.inject.Provider

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class NewsreaderFeedAndDetailsTest {

    private fun sampleRcBytes(
        widthPx: Int = 400,
        heightPx: Int = 234,
        source: String = "LWN",
        headline: String = "Matrix RemoteCompose News",
        eventId: String = "\$ev_1",
    ): ByteArray = createRcBuffer(
        profile = RcProfile.AndroidX,
        RcHeaderTag.docWidth(widthPx),
        RcHeaderTag.docHeight(heightPx),
    ) {
        val src = remoteNamedText("dripfeed.source", source)
        val title = remoteNamedText("dripfeed.headline", headline)
        val payload = remoteNamedText("dripfeed.payload", eventId)
        val dismissKey = remoteNamedText("matrix.react.dismiss", DripfeedMatrixActions.REACT_DISMISS)
        val saveKey = remoteNamedText("matrix.react.bookmark", DripfeedMatrixActions.REACT_BOOKMARK)

        Column(
            modifier = RcModifier.fillMaxSize().background(0xFF273C5BL).border(1f, 0f, 0xFF3D70B0L).padding(6f),
            horizontal = RcHorizontalPositioning.Start,
            vertical = RcColumnVerticalPositioning.Top,
        ) {
            Text(text = src, color = 0xFFE5FFFFL.toInt().rcColor(), fontSize = 10f.rsp, fontWeight = RcFontWeight.Bold)
            Text(
                text = title,
                modifier = RcModifier.fillMaxWidth().verticalWeight(1f),
                color = 0xFFFFFFFFL.toInt().rcColor(),
                fontSize = 13f.rsp,
                fontWeight = RcFontWeight.Bold,
            )
            Row(
                modifier = RcModifier.fillMaxWidth(),
                horizontal = RcRowHorizontalPositioning.SpaceBetween,
                vertical = RcVerticalPositioning.Center,
            ) {
                Box(
                    modifier = RcModifier.background(0xFF30486BL).padding(6f, 3f, 6f, 3f)
                        .onClick { hostAction(DripfeedMatrixActions.MATRIX_REACT, dismissKey) },
                ) {
                    Text(text = "DONE", color = 0xFFE5FFFFL.toInt().rcColor(), fontSize = 10f.rsp)
                }
                Box(
                    modifier = RcModifier.background(0xFF3D70B0L).padding(6f, 3f, 6f, 3f)
                        .onClick { hostAction(DripfeedMatrixActions.DRIPFEED_VIEW_MORE, payload) },
                ) {
                    Text(text = "VIEW MORE", color = 0xFFF0BDB0L.toInt().rcColor(), fontSize = 10f.rsp)
                }
                Box(
                    modifier = RcModifier.background(0xFF30486BL).padding(6f, 3f, 6f, 3f)
                        .onClick { hostAction(DripfeedMatrixActions.MATRIX_REACT, saveKey) },
                ) {
                    Text(text = "SAVE", color = 0xFFFFFFFFL.toInt().rcColor(), fontSize = 10f.rsp)
                }
            }
        }
    }

    private fun sampleArticle(
        id: Long = 1L,
        eventId: String = "\$ev_$id",
        source: String = "LWN",
        title: String = "Article #$id",
        pdfMode: DripfeedPdfMode = DripfeedPdfMode.ON_DEMAND,
        pdfMxcUri: String? = null,
        hasHn: Boolean = true,
    ): DripfeedMatrixArticle {
        val e39 = sampleRcBytes(400, 234, source, title, eventId)
        val cp = sampleRcBytes(320, 170, source, title, eventId)
        val srt = sampleRcBytes(460, 260, source, title, eventId)
        fun mk(p: DripfeedCardDisplayProfile, b: ByteArray) = DripfeedRemoteCardPayload(
            profile = p,
            widthPx = p.widthPx,
            heightPx = p.heightPx,
            sizeBytes = b.size,
            payloadB64 = Base64.getEncoder().encodeToString(b),
            bytes = b,
        )
        return DripfeedMatrixArticle(
            accountId = MatrixAccountId("stefan_home"),
            roomId = RoomId("!news:home"),
            roomName = "Tech News",
            eventId = EventId(eventId),
            originTimestampMs = 1_797_683_400_000L + id,
            articleId = id,
            feedId = "feed_lwn",
            source = source,
            title = title,
            summary = "Summary paragraph for $title.",
            canonicalUrl = "https://lwn.net/Articles/$id",
            publishedAtMs = 1_797_683_400_000L + id,
            hasHnComments = hasHn,
            pdfMode = pdfMode,
            pdfMxcUri = pdfMxcUri,
            defaultProfile = DripfeedCardDisplayProfile.E39_400X234,
            actions = listOf(DripfeedMatrixActions.MATRIX_REACT, DripfeedMatrixActions.DRIPFEED_VIEW_MORE),
            remoteCardProfiles = mapOf(
                DripfeedCardDisplayProfile.E39_400X234 to mk(DripfeedCardDisplayProfile.E39_400X234, e39),
                DripfeedCardDisplayProfile.CARDPUTER_320X170 to mk(DripfeedCardDisplayProfile.CARDPUTER_320X170, cp),
                DripfeedCardDisplayProfile.SURFACE_RT_1366X768 to mk(DripfeedCardDisplayProfile.SURFACE_RT_1366X768, srt),
            ),
        )
    }

    @Test
    fun pdfResolverSupportsPreUploadFastPathOnDemandRpcAndOfflineFailure() = runBlocking {
        val cacheDir = Files.createTempDirectory("newsreader-pdf-resolver").toFile()
        try {
            val rpcResultsFlow = MutableStateFlow<List<DripfeedRpcResult>>(emptyList())
            val downloadedMxc = mutableListOf<String>()
            val sentRpcs = mutableListOf<String>()

            val fakeRepo = object : MatrixNewsreaderRepository {
                override fun observeConnectionState(): Flow<NewsreaderConnectionState> = flowOf(NewsreaderConnectionState.NoAccount)
                override fun observeAvailableRooms(): Flow<List<NewsreaderRoomSummary>> = flowOf(emptyList())
                override fun observeUnreadArticles(maxEventsPerRoom: Int): Flow<List<DripfeedMatrixArticle>> = flowOf(emptyList())
                override fun observeRpcResults(
                    accountId: MatrixAccountId,
                    roomId: RoomId,
                    targetEventId: EventId,
                    maxEvents: Int,
                ): Flow<List<DripfeedRpcResult>> = rpcResultsFlow

                override suspend fun sendReaction(accountId: MatrixAccountId, roomId: RoomId, eventId: EventId, key: String) =
                    Result.success("txn")

                override suspend fun redactEvent(accountId: MatrixAccountId, roomId: RoomId, eventId: EventId, reason: String) =
                    Result.success(EventId("\$red"))

                override suspend fun sendCardRpc(
                    accountId: MatrixAccountId,
                    roomId: RoomId,
                    op: String,
                    targetEventId: EventId?,
                    args: Map<String, JsonElement>,
                ): Result<String> {
                    val reqId = "req-pdf-${sentRpcs.size + 1}"
                    sentRpcs += op
                    // Simulate MatrixJanitor replying asynchronously with mxc:// URI
                    rpcResultsFlow.value = listOf(
                        DripfeedRpcResult(
                            eventId = EventId("\$rpc_res_1"),
                            requestId = reqId,
                            op = "pdf",
                            ok = true,
                            targetEventId = targetEventId,
                            articleId = 2L,
                            error = null,
                            pdfMxcUri = "mxc://home/ondemand_2",
                            pdfFilename = "lazy-2.pdf",
                            pdfLayout = "compact",
                            pdfIncludesComments = false,
                        )
                    )
                    return Result.success(reqId)
                }

                override suspend fun downloadMxcToFile(
                    accountId: MatrixAccountId,
                    mxcUri: String,
                    targetFile: File,
                ): Result<File> {
                    downloadedMxc += mxcUri
                    targetFile.parentFile?.mkdirs()
                    targetFile.writeText("%PDF-1.4 $mxcUri")
                    return Result.success(targetFile)
                }

                override suspend fun retryConnection(): Boolean = true
            }

            val resolver = NewsreaderPdfResolver(fakeRepo)

            // 1. PRE_UPLOAD fast path: zero RPCs, downloads once, second call hits local cache!
            val preArticle = sampleArticle(
                id = 1L,
                title = "Pre Uploaded Story",
                pdfMode = DripfeedPdfMode.PRE_UPLOAD,
                pdfMxcUri = "mxc://home/pre_1",
            )
            val preFile1 = resolver.resolveAndDownloadPdf(
                article = preArticle,
                cachedRpcResults = emptyList(),
                layout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
                includeComments = false,
                isOnline = false, // Even offline, if OkioMediaStore has it, fast path doesn't need RPC!
                cacheDir = cacheDir,
            ).getOrThrow()
            assertTrue(preFile1.readText().contains("mxc://home/pre_1"))
            assertTrue(sentRpcs.isEmpty())
            assertEquals(listOf("mxc://home/pre_1"), downloadedMxc)

            val preFile2 = resolver.resolveAndDownloadPdf(
                article = preArticle,
                cachedRpcResults = emptyList(),
                layout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
                includeComments = false,
                isOnline = false,
                cacheDir = cacheDir,
            ).getOrThrow()
            assertEquals(preFile1, preFile2)
            assertEquals(1, downloadedMxc.size)

            // 2. ON_DEMAND offline fails cleanly without sending RPC
            val lazyArticle = sampleArticle(
                id = 2L,
                title = "On Demand Story",
                pdfMode = DripfeedPdfMode.ON_DEMAND,
                pdfMxcUri = null,
            )
            val offlineRes = resolver.resolveAndDownloadPdf(
                article = lazyArticle,
                cachedRpcResults = emptyList(),
                layout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
                includeComments = false,
                isOnline = false,
                cacheDir = cacheDir,
            )
            assertTrue(offlineRes.isFailure)
            assertTrue(offlineRes.exceptionOrNull()!!.message!!.contains("Offline"))

            // 3. ON_DEMAND online sends Matrix RPC, receives mxc:// reply, and downloads PDF!
            val onlineFile = resolver.resolveAndDownloadPdf(
                article = lazyArticle,
                cachedRpcResults = emptyList(),
                layout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
                includeComments = false,
                isOnline = true,
                cacheDir = cacheDir,
            ).getOrThrow()
            assertEquals(listOf("pdf"), sentRpcs)
            assertTrue(onlineFile.readText().contains("mxc://home/ondemand_2"))
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun splitFeedKnobRotatesFromLeftMenuIntoRemoteComposeCardButtons() = runComposeUiTest {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        lateinit var knobService: KnobListenerService
        val identifier = KnobListenerServiceIdentifier(
            Provider { knobService },
            Provider { knobService },
            Provider { knobService },
        )
        knobService = KnobListenerService(inputFlow, identifier, SilentLogger)

        val art1 = sampleArticle(1L, title = "First Story")
        val art2 = sampleArticle(2L, title = "Second Story")
        val articlesState = mutableStateOf(listOf(art1, art2))
        val capturedActions = mutableListOf<Pair<String, String?>>()

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                val knobState = KnobObserverBuilderState.setupListener(knobService, SilentLogger, "splitFeedTest")
                val scrollState = rememberScrollState()
                NewsreaderSplitFeedContent(
                    knobState = knobState,
                    scrollState = scrollState,
                    logger = SilentLogger,
                    connectionState = NewsreaderConnectionState.Connected(
                        MatrixAccountId("stefan_home"),
                        "@stefan:home",
                        SyncState.RUNNING,
                    ),
                    articles = articlesState.value,
                    activeProfile = DripfeedCardDisplayProfile.E39_400X234,
                    selectedRoomLabel = "All Rooms",
                    canFilterRooms = false,
                    onGoBack = {},
                    onOpenMatrixAccounts = {},
                    onRetrySync = {},
                    onPollFeeds = {},
                    onCycleRoomFilter = {},
                    onOpenSettings = {},
                    onCardHostAction = { _, action, payload ->
                        capturedActions += action to payload
                    },
                )
            }
        }

        waitForIdle()
        // Left menu has 5 items: Go Back (0), ↓ Next (1), ↑ Prev (2), Poll (3), Settings (4).
        // Step to ↓ Next Article (1) and press to make Card 2 active!
        inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()

        // Rotate 5 more clicks right: ↑ Prev (2) -> Poll (3) -> Settings (4) -> Card 2 DONE (5) -> Card 2 VIEW MORE (6)!
        repeat(5) {
            inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        }
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()

        assertEquals(listOf(DripfeedMatrixActions.DRIPFEED_VIEW_MORE to "\$ev_2"), capturedActions)
    }

    @Test
    fun detailsScreenNorthButtonRowStepsArticlesAndOpensMenuViaKnob() = runComposeUiTest {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        lateinit var knobService: KnobListenerService
        val identifier = KnobListenerServiceIdentifier(
            Provider { knobService },
            Provider { knobService },
            Provider { knobService },
        )
        knobService = KnobListenerService(inputFlow, identifier, SilentLogger)

        val art1 = sampleArticle(1L, title = "First Reader Article")
        var menuClicks = 0
        var nextClicks = 0

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                val knobState = KnobObserverBuilderState.setupListener(knobService, SilentLogger, "detailsTest")
                val scrollState = rememberScrollState()
                DripFeedCardDetailsContent(
                    knobState = knobState,
                    scrollState = scrollState,
                    article = art1,
                    readerContent = DripfeedReaderContent(
                        articleId = 1L,
                        title = "First Reader Article",
                        byline = "By Stefan",
                        siteName = "LWN",
                        sourceUrl = art1.canonicalUrl,
                        excerpt = null,
                        paragraphs = List(8) { idx -> "Paragraph ${idx + 1}: Detailed ad-free text for E39 HMI." },
                        wordCount = 120,
                        fetchedAtEpochMs = 1_797_683_400_000L,
                    ),
                    commentThread = null,
                    viewMode = DetailsViewMode.READER,
                    isOnline = true,
                    hasPrevious = false,
                    hasNext = true,
                    onPreviousArticle = {},
                    onNextArticle = { nextClicks++ },
                    onMenuClicked = { menuClicks++ },
                )
            }
        }

        waitForIdle()
        // NorthButtonRowWithScroll knob order: 0=Down, 1=Up, 2=Menu, 3=Prev, 4=Next
        repeat(2) { inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT)) }
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(1, menuClicks)

        repeat(2) { inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT)) }
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(1, nextClicks)
    }

    @Test
    fun autoMarkDoneTrackerDismissesSkimmedArticlesOnceWithoutOverwritingBookmarks() {
        val art1 = sampleArticle(1L, title = "Skimmed 1")
        val art2 = sampleArticle(2L, title = "Saved 2")
        val art3 = sampleArticle(3L, title = "Skimmed 3")

        val tracker = DetailsAutoMarkDoneTracker()

        // Disabled -> never produces pending auto-done articles
        tracker.recordViewed(art1)
        assertTrue(tracker.consumePendingAutoDone(enabled = false, onlyEventId = art1.eventId).isEmpty())

        // Enabled -> stepping away from art1 marks it done once
        assertEquals(listOf(art1), tracker.consumePendingAutoDone(enabled = true, onlyEventId = art1.eventId))
        assertTrue(tracker.consumePendingAutoDone(enabled = true, onlyEventId = art1.eventId).isEmpty())

        // Viewing art2 and explicitly saving it excludes art2 from auto-done
        tracker.recordViewed(art2)
        tracker.markExplicitlyHandled(art2.eventId)
        assertTrue(tracker.consumePendingAutoDone(enabled = true, onlyEventId = art2.eventId).isEmpty())

        // Viewing art3 and exiting flushes art3 only, while allHandledEventIds contains all 3
        tracker.recordViewed(art3)
        assertEquals(listOf(art3), tracker.consumePendingAutoDone(enabled = true, onlyEventId = null))
        assertTrue(tracker.consumePendingAutoDone(enabled = true, onlyEventId = null).isEmpty())
        assertEquals(setOf(art1.eventId, art2.eventId, art3.eventId), tracker.allHandledEventIds())
    }

    @Test
    fun rendersSplitFeedAndDetailsScreenAt400x234_320x170_And1366x768() {
        val articles = listOf(
            sampleArticle(1L, source = "LWN", title = "Kernel 7.1 CAN/IBus ring", pdfMxcUri = "mxc://home/p1"),
            sampleArticle(2L, source = "ARS", title = "Surface RT Linux thin client"),
        )
        val sampleReader = DripfeedReaderContent(
            articleId = 1L,
            title = "Kernel 7.1 CAN/IBus ring",
            byline = "Jonathan Corbet",
            siteName = "LWN",
            sourceUrl = "https://lwn.net/Articles/1",
            excerpt = null,
            paragraphs = listOf(
                "Zero-copy ring buffers simplify automotive HMI telemetry on Raspberry Pi.",
                "All Matrix messages persist offline inside Trixnity's local H2 database.",
            ),
            wordCount = 24,
            fetchedAtEpochMs = 1_797_683_400_000L,
        )
        val sampleComments = DripfeedCommentThread(
            source = "Hacker News",
            found = true,
            itemId = "9001",
            itemUrl = "https://news.ycombinator.com/item?id=9001",
            title = "Kernel 7.1 CAN/IBus ring",
            author = "pg",
            points = 142,
            totalComments = 2,
            comments = listOf(
                DripfeedCommentNode("1", "stefan", "Looks crisp on a 400x234 BMW BMBT!", null, 0, listOf(
                    DripfeedCommentNode("2", "linster", "And 320x170 CardputerZero too!", null, 1, emptyList())
                )),
            ),
        )

        val profiles = listOf(
            Triple(400 to 234, DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234), DripfeedCardDisplayProfile.E39_400X234),
            Triple(320 to 170, DisplayMetrics.resolve(DisplayProfile.CARDPUTER_ZERO, 320 to 170), DripfeedCardDisplayProfile.CARDPUTER_320X170),
            Triple(1366 to 768, DisplayMetrics.resolve(DisplayProfile.CUSTOM, 1366 to 768), DripfeedCardDisplayProfile.SURFACE_RT_1366X768),
        )

        lateinit var dummyKnob: KnobListenerService
        val id = KnobListenerServiceIdentifier(Provider { dummyKnob }, Provider { dummyKnob }, Provider { dummyKnob })
        dummyKnob = KnobListenerService(MutableSharedFlow(), id, SilentLogger)

        for ((size, metrics, cardProfile) in profiles) {
            val feedPng = ImageComposeScene(width = size.first, height = size.second, density = Density(1f)) {
                CompositionLocalProvider(
                    ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                    LocalDisplayMetrics provides metrics,
                ) {
                    val knobState = KnobObserverBuilderState.setupListener(dummyKnob, SilentLogger, "renderFeed")
                    NewsreaderSplitFeedContent(
                        knobState = knobState,
                        scrollState = rememberScrollState(),
                        logger = SilentLogger,
                        connectionState = NewsreaderConnectionState.Connected(
                            MatrixAccountId("stefan_home"),
                            "@stefan:home",
                            SyncState.RUNNING,
                        ),
                        articles = articles,
                        activeProfile = cardProfile,
                        selectedRoomLabel = "All Rooms",
                        canFilterRooms = true,
                        onGoBack = {},
                        onOpenMatrixAccounts = {},
                        onRetrySync = {},
                        onPollFeeds = {},
                        onCycleRoomFilter = {},
                        onOpenSettings = {},
                        onCardHostAction = { _, _, _ -> },
                    )
                }
            }.use { it.render().encodeToData(EncodedImageFormat.PNG)!!.bytes }
            assertTrue("Expected non-empty split feed PNG at ${size.first}x${size.second}", feedPng.size > 500)

            for (mode in DetailsViewMode.entries) {
                val detailsPng = ImageComposeScene(width = size.first, height = size.second, density = Density(1f)) {
                    CompositionLocalProvider(
                        ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                        LocalDisplayMetrics provides metrics,
                    ) {
                        val knobState = KnobObserverBuilderState.setupListener(dummyKnob, SilentLogger, "renderDetails")
                        DripFeedCardDetailsContent(
                            knobState = knobState,
                            scrollState = rememberScrollState(),
                            article = articles.first(),
                            readerContent = sampleReader,
                            commentThread = sampleComments,
                            viewMode = mode,
                            isOnline = true,
                            hasPrevious = true,
                            hasNext = true,
                            onPreviousArticle = {},
                            onNextArticle = {},
                            onMenuClicked = {},
                        )
                    }
                }.use { it.render().encodeToData(EncodedImageFormat.PNG)!!.bytes }
                assertTrue("Expected non-empty details ($mode) PNG at ${size.first}x${size.second}", detailsPng.size > 500)
            }
        }
    }
}
