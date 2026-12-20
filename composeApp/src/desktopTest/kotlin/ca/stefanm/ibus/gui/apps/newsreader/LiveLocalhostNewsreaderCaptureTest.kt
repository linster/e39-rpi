package ca.stefanm.ibus.gui.apps.newsreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.chat.service.DripfeedAwareRoomMessageSerializer
import ca.stefanm.ibus.gui.chat.service.MatrixLoginResult
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.sun.net.httpserver.HttpServer
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Provider

/**
 * Live localhost capture harness for PR screenshots & walkthrough video (#204, #205).
 *
 * Pulls REAL unread articles, binary RemoteCompose `.rc` cards (all 3 profiles), ad-free Reader
 * extractions, Hacker News comments, and compact A5 PDFs from the live `nix-dripfeed` instance on
 * `http://127.0.0.1:8090`, syncs them through real Trixnity + H2 + `OkioMediaStore`, and renders
 * screenshots (E39 400x234, CardputerZero 320x170, Surface RT 1366x768) + walkthrough video frames.
 *
 * Skipped during normal `./gradlew desktopTest`; run explicitly with:
 *   `-Dnewsreader.liveCaptureDir=/tmp/opencode/newsreader-capture`
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveLocalhostNewsreaderCaptureTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun httpGetBytes(url: String): ByteArray {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode} for $url" }
        return conn.inputStream.use { it.readBytes() }
    }

    private fun httpGetText(url: String): String = httpGetBytes(url).decodeToString()

    private data class LiveSeededArticle(
        val id: Long,
        val eventId: String,
        val feedName: String,
        val title: String,
        val summary: String,
        val canonicalUrl: String,
        val hasHn: Boolean,
        val rcCards: Map<DripfeedCardDisplayProfile, ByteArray>,
        val readerJson: JsonObject?,
        val commentsJson: JsonObject?,
        val pdfBytes: ByteArray?,
    )

    @Test
    fun captureLiveScreenshotsAndWalkthroughFrames() = runBlocking {
        val outDirPath = System.getProperty("newsreader.liveCaptureDir")
            ?: System.getenv("NEWSREADER_LIVE_CAPTURE_DIR")
        assumeTrue("Set NEWSREADER_LIVE_CAPTURE_DIR to run live capture", !outDirPath.isNullOrBlank())

        val dripfeedBase = (System.getProperty("newsreader.dripfeedUrl")
            ?: System.getenv("NEWSREADER_DRIPFEED_URL")
            ?: "http://127.0.0.1:8090").trimEnd('/')
        val outDir = File(outDirPath!!).apply { mkdirs() }
        val framesDir = File(outDir, "frames").apply { deleteRecursively(); mkdirs() }

        // 1. Fetch REAL live unread articles from localhost nix-dripfeed, preferring an HN story
        // with rich multi-paragraph reader text + threaded comments as the lead card.
        val allActive = json.parseToJsonElement(httpGetText("$dripfeedBase/api/articles?status=ACTIVE&limit=30")).jsonArray
            .map { it.jsonObject }
        val hnCandidates = allActive.filter {
            val cu = it["commentsUrl"]?.jsonPrimitive?.contentOrNull
            !cu.isNullOrBlank() && cu.contains("news.ycombinator.com", ignoreCase = true)
        }
        val hnArticle = hnCandidates.firstOrNull { cand ->
            val cid = cand["id"]!!.jsonPrimitive.long
            val rParas = runCatching {
                json.parseToJsonElement(httpGetText("$dripfeedBase/api/articles/$cid/reader"))
                    .jsonObject["paragraphs"]?.jsonArray?.size ?: 0
            }.getOrDefault(0)
            val cCount = runCatching {
                json.parseToJsonElement(httpGetText("$dripfeedBase/api/articles/$cid/comments"))
                    .jsonObject["totalComments"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            }.getOrDefault(0)
            rParas >= 5 && cCount >= 5
        } ?: hnCandidates.firstOrNull()
        val otherArticles = allActive
            .filter { it["id"]?.jsonPrimitive?.long != hnArticle?.get("id")?.jsonPrimitive?.long }
            .take(4)

        val chosen = buildList {
            if (hnArticle != null) add(hnArticle)
            addAll(otherArticles)
        }
        check(chosen.isNotEmpty()) { "No active articles found on $dripfeedBase" }

        val seeded = chosen.mapIndexed { idx, obj ->
            val id = obj["id"]!!.jsonPrimitive.long
            val feedName = obj["feedName"]!!.jsonPrimitive.content
            val title = obj["title"]!!.jsonPrimitive.content
            val summary = obj["summary"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = obj["canonicalUrl"]!!.jsonPrimitive.content
            val hasHn = !obj["commentsUrl"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()

            val cards = DripfeedCardDisplayProfile.entries.associateWith { profile ->
                httpGetBytes("$dripfeedBase/api/articles/$id/card.rc?profile=${profile.wireName}")
            }
            val readerJson = if (idx < 2) {
                runCatching { json.parseToJsonElement(httpGetText("$dripfeedBase/api/articles/$id/reader")).jsonObject }.getOrNull()
            } else {
                null
            }
            val commentsJson = if (idx == 0 && hasHn) {
                runCatching { json.parseToJsonElement(httpGetText("$dripfeedBase/api/articles/$id/comments")).jsonObject }.getOrNull()
            } else {
                null
            }
            val pdfBytes = if (idx == 0) {
                runCatching { httpGetBytes("$dripfeedBase/api/articles/$id/article.pdf?layout=compact") }.getOrNull()
            } else {
                null
            }

            LiveSeededArticle(
                id = id,
                eventId = "\$live_art_$id",
                feedName = feedName,
                title = title,
                summary = summary,
                canonicalUrl = url,
                hasHn = hasHn,
                rcCards = cards,
                readerJson = readerJson,
                commentsJson = commentsJson,
                pdfBytes = pdfBytes,
            )
        }

        // 2. Serve those REAL live articles through a loopback Matrix homeserver into REAL Trixnity + H2!
        val baseTs = 1_797_800_000_000L
        val timelineEvents = buildList<JsonObject> {
            seeded.reversed().forEachIndexed { idx, art ->
                val ts = baseTs + idx * 1000L
                val e39Bytes = art.rcCards.getValue(DripfeedCardDisplayProfile.E39_400X234)
                val e39B64 = Base64.getEncoder().encodeToString(e39Bytes)
                add(
                    buildJsonObject {
                        put("type", "m.room.message")
                        put("event_id", art.eventId)
                        put("sender", "@newsbot:matrix.home.esquilax.dev")
                        put("origin_server_ts", ts)
                        put(
                            "content",
                            buildJsonObject {
                                put("msgtype", "m.notice")
                                put("body", "[${art.feedName}] ${art.title}\n${art.summary}\n${art.canonicalUrl}")
                                put(
                                    DripfeedAwareRoomMessageSerializer.ARTICLE_EXTENSION_KEY,
                                    buildJsonObject {
                                        put("article_id", art.id)
                                        put("source", art.feedName)
                                        put("canonical_url", art.canonicalUrl)
                                        put("published_at_ms", ts)
                                        put("has_hn_comments", art.hasHn)
                                        put("pdf_mode", if (art.pdfBytes != null) "PRE_UPLOAD" else "ON_DEMAND")
                                        if (art.pdfBytes != null) {
                                            put("pdf_mxc_uri", "mxc://localhost/pdf_${art.id}")
                                        }
                                    },
                                )
                                put(
                                    DripfeedAwareRoomMessageSerializer.REMOTE_CARD_EXTENSION_KEY,
                                    buildJsonObject {
                                        put("schema_version", 2)
                                        put("mime", "application/vnd.androidx.remotecompose+bin")
                                        put("default_profile", "E39_400X234")
                                        put("profile", "E39_400X234")
                                        put("width_px", 400)
                                        put("height_px", 234)
                                        put("size_bytes", e39Bytes.size)
                                        put("payload_b64", e39B64)
                                        put(
                                            "actions",
                                            JsonArray(
                                                listOf(
                                                    JsonPrimitive(DripfeedMatrixActions.MATRIX_REACT),
                                                    JsonPrimitive(DripfeedMatrixActions.DRIPFEED_VIEW_MORE),
                                                    JsonPrimitive(DripfeedMatrixActions.DRIPFEED_OPEN),
                                                )
                                            ),
                                        )
                                        put(
                                            "profiles",
                                            buildJsonObject {
                                                for ((profile, bytes) in art.rcCards) {
                                                    put(
                                                        profile.wireName,
                                                        buildJsonObject {
                                                            put("width_px", profile.widthPx)
                                                            put("height_px", profile.heightPx)
                                                            put("size_bytes", bytes.size)
                                                            put("payload_b64", Base64.getEncoder().encodeToString(bytes))
                                                        },
                                                    )
                                                }
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    }
                )
                if (art.readerJson != null) {
                    add(
                        buildJsonObject {
                            put("type", DripfeedMatrixActions.RPC_RESULT_EVENT_TYPE)
                            put("event_id", "\$rpc_reader_${art.id}")
                            put("sender", "@newsbot:matrix.home.esquilax.dev")
                            put("origin_server_ts", ts + 100L)
                            put(
                                "content",
                                buildJsonObject {
                                    put("request_id", "seed-reader-${art.id}")
                                    put("op", "reader")
                                    put("ok", true)
                                    put("article_id", art.id)
                                    put("reader", art.readerJson)
                                    put(
                                        "m.relates_to",
                                        buildJsonObject {
                                            put("rel_type", "m.reference")
                                            put("event_id", art.eventId)
                                        },
                                    )
                                },
                            )
                        }
                    )
                }
                if (art.commentsJson != null) {
                    add(
                        buildJsonObject {
                            put("type", DripfeedMatrixActions.RPC_RESULT_EVENT_TYPE)
                            put("event_id", "\$rpc_comments_${art.id}")
                            put("sender", "@newsbot:matrix.home.esquilax.dev")
                            put("origin_server_ts", ts + 200L)
                            put(
                                "content",
                                buildJsonObject {
                                    put("request_id", "seed-comments-${art.id}")
                                    put("op", "comments")
                                    put("ok", true)
                                    put("article_id", art.id)
                                    put("comments", art.commentsJson)
                                    put(
                                        "m.relates_to",
                                        buildJsonObject {
                                            put("rel_type", "m.reference")
                                            put("event_id", art.eventId)
                                        },
                                    )
                                },
                            )
                        }
                    )
                }
            }
        }

        val syncPayload = buildJsonObject {
            put("next_batch", "s_live_1")
            put(
                "rooms",
                buildJsonObject {
                    put(
                        "join",
                        buildJsonObject {
                            put(
                                "!news_live:localhost",
                                buildJsonObject {
                                    put(
                                        "state",
                                        buildJsonObject {
                                            put(
                                                "events",
                                                JsonArray(
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "m.room.create")
                                                            put("event_id", "\$st_c")
                                                            put("sender", "@newsbot:matrix.home.esquilax.dev")
                                                            put("origin_server_ts", baseTs - 3000L)
                                                            put("state_key", "")
                                                            put("content", buildJsonObject { put("creator", "@newsbot:matrix.home.esquilax.dev"); put("room_version", "10") })
                                                        },
                                                        buildJsonObject {
                                                            put("type", "m.room.member")
                                                            put("event_id", "\$st_m")
                                                            put("sender", "@stefan:localhost")
                                                            put("origin_server_ts", baseTs - 2000L)
                                                            put("state_key", "@stefan:localhost")
                                                            put("content", buildJsonObject { put("membership", "join"); put("displayname", "Stefan") })
                                                        },
                                                        buildJsonObject {
                                                            put("type", "m.room.name")
                                                            put("event_id", "\$st_n")
                                                            put("sender", "@newsbot:matrix.home.esquilax.dev")
                                                            put("origin_server_ts", baseTs - 1000L)
                                                            put("state_key", "")
                                                            put("content", buildJsonObject { put("name", "Dripfeed News") })
                                                        },
                                                    )
                                                ),
                                            )
                                        },
                                    )
                                    put(
                                        "timeline",
                                        buildJsonObject {
                                            put("prev_batch", "pb_live")
                                            put("events", JsonArray(timelineEvents))
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }.toString()

        val pdfByMxc = seeded.mapNotNull { art -> art.pdfBytes?.let { "/localhost/pdf_${art.id}" to it } }.toMap()
        val servedInitial = AtomicBoolean(false)
        val matrixServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${matrixServer.address.port}"
        matrixServer.executor = Executors.newCachedThreadPool()
        matrixServer.createContext("/") { ex ->
            val path = ex.requestURI.path
            ex.requestBody.bufferedReader().readText()
            val mediaHit = pdfByMxc.entries.firstOrNull { path.contains("/media/") && path.endsWith(it.key) }?.value
            if (mediaHit != null) {
                ex.responseHeaders.add("Content-Type", "application/pdf")
                ex.sendResponseHeaders(200, mediaHit.size.toLong())
                ex.responseBody.use { it.write(mediaHit) }
                return@createContext
            }
            val resp = when {
                path == "/.well-known/matrix/client" -> """{"m.homeserver":{"base_url":"$baseUrl"}}"""
                path == "/_matrix/client/versions" -> """{"versions":["v1.11"]}"""
                path.endsWith("/login") -> """{"user_id":"@stefan:localhost","access_token":"tok_live","device_id":"DEV_LIVE"}"""
                path.endsWith("/account/whoami") -> """{"user_id":"@stefan:localhost","device_id":"DEV_LIVE"}"""
                path.endsWith("/keys/upload") -> """{"one_time_key_counts":{"signed_curve25519":50}}"""
                path.endsWith("/keys/query") -> """{"device_keys":{}}"""
                path.endsWith("/capabilities") -> """{"capabilities":{}}"""
                path.endsWith("/filter") -> """{"filter_id":"f_live"}"""
                path.contains("/profile/") -> """{"displayname":"Stefan"}"""
                path.endsWith("/sync") -> {
                    if (servedInitial.compareAndSet(false, true)) syncPayload
                    else { Thread.sleep(250); """{"next_batch":"s_live_1"}""" }
                }
                path.contains("/send/") -> """{"event_id":"${'$'}sent_ok"}"""
                else -> "{}"
            }
            val b = resp.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, b.size.toLong())
            ex.responseBody.use { it.write(b) }
        }
        matrixServer.start()

        val tempMatrixDir = Files.createTempDirectory("live-capture-matrix").toFile()
        val matrixService = MatrixService(SilentLogger, NotificationHub(), baseFolder = tempMatrixDir)
        try {
            val login = matrixService.loginSuspending(baseUrl, "stefan", "pw") as MatrixLoginResult.Success
            val accountId = login.accountId
            val repo = TrixnityNewsreaderRepository(
                matrixService = matrixService,
                settingsFlow = MutableStateFlow(NewsreaderSettings(matrixAccountId = accountId.value)),
                logger = SilentLogger,
            )

            // Wait for Trixnity + H2 to sync all live articles + RPC results
            val syncedArticles = withTimeout(15_000L) {
                repo.observeUnreadArticles().first { it.size >= seeded.size }
            }
            val primaryArt = syncedArticles.first()
            val primaryRpcs = withTimeout(15_000L) {
                repo.observeRpcResults(accountId, primaryArt.roomId, primaryArt.eventId)
                    .first { list -> list.any { it.op == "reader" } }
            }
            val primaryReader = primaryRpcs.firstOrNull { it.op == "reader" }?.reader
            val primaryComments = primaryRpcs.firstOrNull { it.op == "comments" }?.comments
            val secondaryArt = syncedArticles.getOrNull(1)
            val secondaryReader = secondaryArt?.let { art ->
                repo.observeRpcResults(accountId, art.roomId, art.eventId).first().firstOrNull { it.op == "reader" }?.reader
            }

            // Also verify real mxc:// PDF download through Trixnity OkioMediaStore!
            if (primaryArt.pdfMxcUri != null) {
                val pdfFile = File(outDir, "live-article-${primaryArt.articleId}.pdf")
                val resolver = NewsreaderPdfResolver(repo)
                resolver.resolveAndDownloadPdf(
                    article = primaryArt,
                    cachedRpcResults = primaryRpcs,
                    layout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
                    includeComments = false,
                    isOnline = true,
                    cacheDir = outDir,
                ).getOrThrow()
                if (!pdfFile.exists()) {
                    // Save a copy under a fixed name too
                    File(outDir, NewsreaderPdfResolver.localPdfFilename(primaryArt.title, primaryArt.articleId, E39Config.NewsreaderConfig.PdfLayout.COMPACT, false))
                        .takeIf { it.isFile }?.copyTo(pdfFile, overwrite = true)
                }
            }

            // ---- 3. Capture crisp native screenshots across E39 (400x234), CardputerZero (320x170), Surface RT (1366x768) ----
            val connConnected = NewsreaderConnectionState.Connected(accountId, "@stefan:matrix.home.esquilax.dev", SyncState.RUNNING)

            fun makeDummyKnob(): Pair<MutableSharedFlow<InputEvent>, KnobListenerService> {
                val flow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
                lateinit var svc: KnobListenerService
                val id = KnobListenerServiceIdentifier(Provider { svc }, Provider { svc }, Provider { svc })
                svc = KnobListenerService(flow, id, SilentLogger)
                return flow to svc
            }

            fun savePng(file: File, width: Int, height: Int, density: Float, content: @androidx.compose.runtime.Composable () -> Unit) {
                val bytes = ImageComposeScene(width = width, height = height, density = Density(density, 1f)) {
                    content()
                }.use { scene ->
                    scene.render(0L)
                    scene.render(16_000_000L)
                    scene.render(32_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
                }
                file.writeBytes(bytes)
            }

            val targets = listOf(
                Triple("e39-400x234", DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234, isKiosk = true), DripfeedCardDisplayProfile.E39_400X234),
                Triple("cardputer-320x170", DisplayMetrics.resolve(DisplayProfile.CARDPUTER_ZERO, 320 to 170, isKiosk = true), DripfeedCardDisplayProfile.CARDPUTER_320X170),
                Triple("surface-1366x768", DisplayMetrics.resolve(DisplayProfile.CUSTOM, 1366 to 768, isKiosk = true), DripfeedCardDisplayProfile.SURFACE_RT_1366X768),
            )

            for ((suffix, metrics, cardProfile) in targets) {
                val (_, knobFeed) = makeDummyKnob()
                savePng(
                    File(outDir, "newsreader-feed-$suffix.png"),
                    metrics.targetWidthPx,
                    metrics.targetHeightPx,
                    metrics.effectiveDensityScale,
                ) {
                    CompositionLocalProvider(
                        ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                        LocalDisplayMetrics provides metrics,
                    ) {
                        val knobState = KnobObserverBuilderState.setupListener(knobFeed, SilentLogger, "capFeed")
                        NewsreaderSplitFeedContent(
                            knobState = knobState,
                            scrollState = rememberScrollState(),
                            logger = SilentLogger,
                            connectionState = connConnected,
                            articles = syncedArticles,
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
                }

                val (_, knobDetails) = makeDummyKnob()
                savePng(
                    File(outDir, "newsreader-details-reader-$suffix.png"),
                    metrics.targetWidthPx,
                    metrics.targetHeightPx,
                    metrics.effectiveDensityScale,
                ) {
                    CompositionLocalProvider(
                        ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                        LocalDisplayMetrics provides metrics,
                    ) {
                        val knobState = KnobObserverBuilderState.setupListener(knobDetails, SilentLogger, "capDet")
                        DripFeedCardDetailsContent(
                            knobState = knobState,
                            scrollState = rememberScrollState(),
                            article = primaryArt,
                            readerContent = primaryReader,
                            commentThread = primaryComments,
                            viewMode = DetailsViewMode.READER,
                            isOnline = true,
                            hasPrevious = false,
                            hasNext = syncedArticles.size > 1,
                            onPreviousArticle = {},
                            onNextArticle = {},
                            onMenuClicked = {},
                        )
                    }
                }
            }

            // HN Comments screenshot (E39 400x234)
            val e39Metrics = DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234, isKiosk = true)
            val (_, knobHn) = makeDummyKnob()
            savePng(File(outDir, "newsreader-details-hn-e39-400x234.png"), 400, 234, 1.0f) {
                CompositionLocalProvider(
                    ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                    LocalDisplayMetrics provides e39Metrics,
                ) {
                    val knobState = KnobObserverBuilderState.setupListener(knobHn, SilentLogger, "capHn")
                    DripFeedCardDetailsContent(
                        knobState = knobState,
                        scrollState = rememberScrollState(),
                        article = primaryArt,
                        readerContent = primaryReader,
                        commentThread = primaryComments,
                        viewMode = DetailsViewMode.HN_COMMENTS,
                        isOnline = true,
                        hasPrevious = false,
                        hasNext = true,
                        onPreviousArticle = {},
                        onNextArticle = {},
                        onMenuClicked = {},
                    )
                }
            }

            // Details Menu overlay screenshot (E39 400x234)
            val (_, knobMenuBg) = makeDummyKnob()
            savePng(File(outDir, "newsreader-details-menu-e39-400x234.png"), 400, 234, 1.0f) {
                CompositionLocalProvider(
                    ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                    LocalDisplayMetrics provides e39Metrics,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        val knobState = KnobObserverBuilderState.setupListener(knobMenuBg, SilentLogger, "capMenuBg")
                        DripFeedCardDetailsContent(
                            knobState = knobState,
                            scrollState = rememberScrollState(),
                            article = primaryArt,
                            readerContent = primaryReader,
                            commentThread = primaryComments,
                            viewMode = DetailsViewMode.READER,
                            isOnline = true,
                            hasPrevious = false,
                            hasNext = true,
                            onPreviousArticle = {},
                            onNextArticle = {},
                            onMenuClicked = {},
                        )
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                        SidePanelMenu.SidePanelMenu(
                            title = "Article Actions",
                            text = {
                                InfoLabel(primaryArt.source)
                                InfoLabel(primaryArt.title)
                                InfoLabel("Matrix Connected")
                            },
                            buttons = listOf(
                                TextMenuItem("Go Back", onClicked = {}),
                                TextMenuItem("Mark Done / Dismiss", onClicked = {}),
                                TextMenuItem("Save / Bookmark", onClicked = {}),
                                TextMenuItem("View PDF (Cached)", onClicked = {}),
                                TextMenuItem("View PDF + HN", onClicked = {}),
                                TextMenuItem("View HN Comments", onClicked = {}),
                            ),
                        )
                    }
                }
            }

            // ---- 4. Render interactive 15fps walkthrough video frames (800x468 = E39 400x234 @ 2x crisp zoom) ----
            val (videoFlow, videoKnob) = makeDummyKnob()
            var screenState by mutableStateOf("FEED") // FEED | DETAILS
            var feedArticles by mutableStateOf(syncedArticles)
            var activeDetailIdx by mutableStateOf(0)
            var activeDetailMode by mutableStateOf(DetailsViewMode.READER)
            var showMenuOverlay by mutableStateOf(false)

            val videoMetrics = DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234, devZoom = 2.0f, isKiosk = false)
            var frameNo = 0
            var timeNs = 0L
            val frameStepNs = 66_666_667L // ~15 fps

            ImageComposeScene(width = 800, height = 468, density = Density(2.0f, 1f)) {
                CompositionLocalProvider(
                    ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                    LocalDisplayMetrics provides videoMetrics,
                ) {
                    val scope = rememberCoroutineScope()
                    if (screenState == "FEED") {
                        val knobState = KnobObserverBuilderState.setupListener(videoKnob, SilentLogger, "vidFeed")
                        val feedScroll = rememberScrollState()
                        NewsreaderSplitFeedContent(
                            knobState = knobState,
                            scrollState = feedScroll,
                            logger = SilentLogger,
                            connectionState = connConnected,
                            articles = feedArticles,
                            activeProfile = DripfeedCardDisplayProfile.E39_400X234,
                            selectedRoomLabel = "All Rooms",
                            canFilterRooms = false,
                            onGoBack = {},
                            onOpenMatrixAccounts = {},
                            onRetrySync = {},
                            onPollFeeds = {},
                            onCycleRoomFilter = {},
                            onOpenSettings = {},
                            onCardHostAction = { article, action, payload ->
                                when (action) {
                                    DripfeedMatrixActions.DRIPFEED_VIEW_MORE -> {
                                        activeDetailIdx = feedArticles.indexOfFirst { it.eventId == article.eventId }.coerceAtLeast(0)
                                        activeDetailMode = DetailsViewMode.READER
                                        showMenuOverlay = false
                                        screenState = "DETAILS"
                                    }
                                    DripfeedMatrixActions.MATRIX_REACT -> {
                                        if (payload == DripfeedMatrixActions.REACT_DISMISS || payload == DripfeedMatrixActions.REACT_BOOKMARK) {
                                            feedArticles = feedArticles.filterNot { it.eventId == article.eventId }
                                            scope.launch {
                                                repo.sendReaction(accountId, article.roomId, article.eventId, payload)
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    } else {
                        val knobState = KnobObserverBuilderState.setupListener(videoKnob, SilentLogger, "vidDet")
                        val detScroll = rememberScrollState()
                        val art = feedArticles.getOrNull(activeDetailIdx) ?: primaryArt
                        val reader = if (art.eventId == primaryArt.eventId) primaryReader else secondaryReader
                        val comments = if (art.eventId == primaryArt.eventId) primaryComments else null
                        LaunchedEffect(art.eventId, activeDetailMode) { detScroll.scrollTo(0) }
                        Box(Modifier.fillMaxSize()) {
                            DripFeedCardDetailsContent(
                                knobState = knobState,
                                scrollState = detScroll,
                                article = art,
                                readerContent = reader,
                                commentThread = comments,
                                viewMode = activeDetailMode,
                                isOnline = true,
                                hasPrevious = activeDetailIdx > 0,
                                hasNext = activeDetailIdx < feedArticles.lastIndex,
                                onPreviousArticle = {
                                    if (activeDetailIdx > 0) {
                                        activeDetailIdx--
                                        activeDetailMode = DetailsViewMode.READER
                                    }
                                },
                                onNextArticle = {
                                    if (activeDetailIdx < feedArticles.lastIndex) {
                                        activeDetailIdx++
                                        activeDetailMode = DetailsViewMode.READER
                                    }
                                },
                                onMenuClicked = { showMenuOverlay = !showMenuOverlay },
                            )
                            if (showMenuOverlay) {
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                                SidePanelMenu.SidePanelMenu(
                                    title = "Article Actions",
                                    text = {
                                        InfoLabel(art.source)
                                        InfoLabel(art.title)
                                        InfoLabel("Matrix Connected")
                                    },
                                    buttons = listOf(
                                        TextMenuItem("Go Back", onClicked = { showMenuOverlay = false; screenState = "FEED" }),
                                        TextMenuItem("Mark Done / Dismiss", onClicked = {}),
                                        TextMenuItem("Save / Bookmark", onClicked = {}),
                                        TextMenuItem("View PDF (Cached)", onClicked = {}),
                                        TextMenuItem("View PDF + HN", onClicked = {}),
                                        TextMenuItem("View HN Comments", onClicked = {}),
                                    ),
                                )
                            }
                        }
                    }
                }
            }.use { scene ->
                fun captureFrames(count: Int) {
                    repeat(count) {
                        val png = scene.render(timeNs).encodeToData(EncodedImageFormat.PNG)!!.bytes
                        File(framesDir, "frame_%04d.png".format(frameNo++)).writeBytes(png)
                        timeNs += frameStepNs
                    }
                }

                // 1. Show initial split feed (1.2s)
                captureFrames(18)

                // 2. Rotate knob to "↓ Next Article" (index 1) and click twice to smooth-scroll feed
                videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
                captureFrames(8)
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(14)
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(14)

                // 3. Rotate to "↑ Prev Article" (index 2) and scroll back to top
                videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
                captureFrames(6)
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(10)
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(10)

                // 4. Rotate past Poll (3), Settings (4) -> Card 1 DONE (5) -> VIEW MORE (6)!
                repeat(4) {
                    videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
                    captureFrames(6)
                }
                captureFrames(8)

                // 5. Click VIEW MORE -> opens DripFeedCardDetailsScreen (NorthButtonRowWithScroll + live ad-free Reader)
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(20)

                // 6. Click ⏷ (index 0 in NorthButtonRowWithScroll) 3 times to smooth-scroll live Reader text!
                repeat(3) {
                    videoFlow.tryEmit(InputEvent.NavKnobPressed)
                    captureFrames(12)
                }

                // 7. Rotate to Menu (index 2: 0=Down, 1=Up, 2=Menu) and open Article Actions overlay
                videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
                captureFrames(5)
                videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
                captureFrames(6)
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(24)

                // 8. Switch to live HN Comments and scroll through them!
                showMenuOverlay = false
                activeDetailMode = DetailsViewMode.HN_COMMENTS
                captureFrames(20)
                // Rotate back to ⏷ (index 0) and scroll HN comments
                videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT))
                videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT))
                captureFrames(6)
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(14)

                // 9. Rotate to ⏵ Next Article (index 4) and step to Article 2!
                repeat(4) {
                    videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
                    captureFrames(4)
                }
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(20)

                // 10. Return to split feed, rotate to Card 1 DONE (index 5), and dismiss it via Matrix!
                screenState = "FEED"
                captureFrames(12)
                repeat(5) {
                    videoFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
                    captureFrames(4)
                }
                captureFrames(8)
                videoFlow.tryEmit(InputEvent.NavKnobPressed)
                captureFrames(22)
            }
        } finally {
            matrixService.stopAllSuspending()
            matrixServer.stop(0)
            (matrixServer.executor as? java.util.concurrent.ExecutorService)?.shutdownNow()
            tempMatrixDir.deleteRecursively()
        }
    }
}
