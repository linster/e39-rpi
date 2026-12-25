package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.inject.Inject

/**
 * In-memory fake [MatrixNewsreaderRepository] enabled when `newsreaderConfig.useFakeData=true`
 * for desktop UI development and headless `uitest/` verification (#206).
 *
 * Serves two sample news rooms, unread articles (both `PRE_UPLOAD` and `ON_DEMAND` PDF modes),
 * ad-free Reader text, threaded Hacker News comments, reaction-driven dismiss/bookmark removal,
 * and a valid single-page PDF document that `PdfViewerScreen` (`pdfium`) renders cleanly.
 */
@ApplicationScope
class FakeMatrixNewsreaderRepository @Inject constructor() : MatrixNewsreaderRepository {

    companion object {
        val FAKE_ACCOUNT_ID = MatrixAccountId("fake_newsreader")
        val ROOM_TECH = RoomId("!fake_news_tech:local")
        val ROOM_LOCAL = RoomId("!fake_news_local:local")
        val ROOM_REAL_ESTATE = RoomId("!fake_real_estate:local")

        private const val MXC_SAMPLE_CARDPUTER_RC = "mxc://local/sample-realestate-cardputer_320x170.rc"

        private fun loadBundledRcResource(fileName: String): ByteArray =
            FakeMatrixNewsreaderRepository::class.java
                .getResourceAsStream("/newsreader/$fileName")
                ?.use { it.readBytes() }
                ?: ByteArray(0)

        /**
         * Builds a minimal, spec-compliant single-page PDF 1.4 document with exact xref byte offsets
         * so Pdfium (`PdfViewerScreen`) opens and renders it cleanly in headless UI tests.
         */
        fun buildMinimalValidPdfBytes(headline: String = "Dripfeed Sample Article PDF"): ByteArray {
            val safeTitle = headline.replace(Regex("[^\\x20-\\x7E]"), " ")
                .replace("\\", "\\\\")
                .replace("(", "\\(")
                .replace(")", "\\)")
                .take(72)
            val streamText = "BT /F1 14 Tf 36 360 Td ($safeTitle) Tj 0 -24 Td /F1 11 Tf (Ad-free compact A5 PDF synced via Matrix OkioMediaStore.) Tj ET"
            val streamBytes = streamText.toByteArray(StandardCharsets.US_ASCII)

            val out = ByteArrayOutputStream()
            fun writeAscii(s: String) = out.write(s.toByteArray(StandardCharsets.US_ASCII))

            writeAscii("%PDF-1.4\n")
            val offsets = mutableListOf<Int>()

            offsets += out.size()
            writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

            offsets += out.size()
            writeAscii("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")

            offsets += out.size()
            writeAscii("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 420 595] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n")

            offsets += out.size()
            writeAscii("4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")

            offsets += out.size()
            writeAscii("5 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n")
            out.write(streamBytes)
            writeAscii("\nendstream\nendobj\n")

            val xrefStart = out.size()
            writeAscii("xref\n0 ${offsets.size + 1}\n")
            writeAscii("0000000000 65535 f \n")
            for (off in offsets) {
                writeAscii("%010d 00000 n \n".format(off))
            }
            writeAscii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
            return out.toByteArray()
        }
    }

    private val sampleRealEstateProfiles: Map<DripfeedCardDisplayProfile, DripfeedRemoteCardPayload> by lazy {
        val e39Bytes = loadBundledRcResource("sample-realestate-e39_400x234.rc")
        val surfaceBytes = loadBundledRcResource("sample-realestate-surface_rt_1366x768.rc")
        val cardputerBytes = loadBundledRcResource("sample-realestate-cardputer_320x170.rc")
        buildMap {
            if (cardputerBytes.isNotEmpty()) {
                // Delivered via payload_mxc_uri (empty inline bytes) so NewsreaderHomeScreen exercises
                // the live mxc:// download + cache path for photo-rich RemoteCompose cards (#229).
                put(
                    DripfeedCardDisplayProfile.CARDPUTER_320X170,
                    DripfeedRemoteCardPayload(
                        profile = DripfeedCardDisplayProfile.CARDPUTER_320X170,
                        widthPx = 320,
                        heightPx = 170,
                        sizeBytes = cardputerBytes.size,
                        payloadB64 = "",
                        bytes = ByteArray(0),
                        payloadMxcUri = MXC_SAMPLE_CARDPUTER_RC,
                    ),
                )
            }
            if (e39Bytes.isNotEmpty()) {
                put(
                    DripfeedCardDisplayProfile.E39_400X234,
                    DripfeedRemoteCardPayload(
                        profile = DripfeedCardDisplayProfile.E39_400X234,
                        widthPx = 400,
                        heightPx = 234,
                        sizeBytes = e39Bytes.size,
                        bytes = e39Bytes,
                    ),
                )
            }
            if (surfaceBytes.isNotEmpty()) {
                put(
                    DripfeedCardDisplayProfile.SURFACE_RT_1366X768,
                    DripfeedRemoteCardPayload(
                        profile = DripfeedCardDisplayProfile.SURFACE_RT_1366X768,
                        widthPx = 1366,
                        heightPx = 768,
                        sizeBytes = surfaceBytes.size,
                        bytes = surfaceBytes,
                    ),
                )
            }
        }
    }

    private val initialArticles by lazy {
        listOf(
            DripfeedMatrixArticle(
                accountId = FAKE_ACCOUNT_ID,
                roomId = ROOM_TECH,
                roomName = "Tech News",
                eventId = EventId("\$fake_art_1"),
                originTimestampMs = 1_797_800_300_000L,
                articleId = 101L,
                feedId = "feed_hn",
                source = "Hacker News",
                title = "Linux 7.1 CAN/IBus zero-copy telemetry ring",
                summary = "Streamlined zero-copy ring buffer for embedded automotive HMI displays.",
                canonicalUrl = "https://lwn.net/Articles/101",
                publishedAtMs = 1_797_800_300_000L,
                hasHnComments = true,
                pdfMode = DripfeedPdfMode.PRE_UPLOAD,
                pdfMxcUri = "mxc://local/fake_pdf_101",
                defaultProfile = DripfeedCardDisplayProfile.E39_400X234,
                actions = listOf(DripfeedMatrixActions.MATRIX_REACT, DripfeedMatrixActions.DRIPFEED_VIEW_MORE),
                remoteCardProfiles = emptyMap(),
            ),
            DripfeedMatrixArticle(
                accountId = FAKE_ACCOUNT_ID,
                roomId = ROOM_REAL_ESTATE,
                roomName = "Kanata Real Estate",
                eventId = EventId("\$fake_art_listing_1"),
                originTimestampMs = 1_797_800_250_000L,
                articleId = 104L,
                feedId = "feed_kanata_redfin",
                source = "Redfin Kanata",
                title = "42 Maple Grove Rd — \$789,900 (Price Drop -\$35K)",
                summary = "4 bd · 3 ba · 2,340 sf in Kanata Lakes. Was \$824,900 (-4.2%). 2021 Sold \$640k -> 2026 -\$35k.",
                canonicalUrl = "https://www.redfin.ca/on/ottawa/42-maple-grove-rd",
                publishedAtMs = 1_797_800_250_000L,
                hasHnComments = false,
                pdfMode = DripfeedPdfMode.ON_DEMAND,
                pdfMxcUri = null,
                defaultProfile = DripfeedCardDisplayProfile.E39_400X234,
                actions = listOf(
                    DripfeedMatrixActions.MATRIX_REACT,
                    DripfeedMatrixActions.DRIPFEED_VIEW_MORE,
                    DripfeedMatrixActions.MAP_SHOW_POI,
                ),
                remoteCardProfiles = sampleRealEstateProfiles,
            ),
            DripfeedMatrixArticle(
                accountId = FAKE_ACCOUNT_ID,
                roomId = ROOM_TECH,
                roomName = "Tech News",
                eventId = EventId("\$fake_art_2"),
                originTimestampMs = 1_797_800_200_000L,
                articleId = 102L,
                feedId = "feed_ars",
                source = "Ars Technica",
                title = "Matrix offline sync on 512 MB Linux handhelds",
                summary = "How Trixnity and H2 keep news cards and PDFs readable through cellular dead zones.",
                canonicalUrl = "https://arstechnica.com/102",
                publishedAtMs = 1_797_800_200_000L,
                hasHnComments = true,
                pdfMode = DripfeedPdfMode.ON_DEMAND,
                pdfMxcUri = null,
                defaultProfile = DripfeedCardDisplayProfile.E39_400X234,
                actions = listOf(DripfeedMatrixActions.MATRIX_REACT, DripfeedMatrixActions.DRIPFEED_VIEW_MORE),
                remoteCardProfiles = emptyMap(),
            ),
            DripfeedMatrixArticle(
                accountId = FAKE_ACCOUNT_ID,
                roomId = ROOM_LOCAL,
                roomName = "Local News",
                eventId = EventId("\$fake_art_3"),
                originTimestampMs = 1_797_800_100_000L,
                articleId = 103L,
                feedId = "feed_cbc",
                source = "CBC Ottawa",
                title = "Winter highway telemetry upgrade across Eastern Ontario",
                summary = "New roadside weather stations publish real-time conditions along Highway 417.",
                canonicalUrl = "https://cbc.ca/news/canada/ottawa/103",
                publishedAtMs = 1_797_800_100_000L,
                hasHnComments = false,
                pdfMode = DripfeedPdfMode.PRE_UPLOAD,
                pdfMxcUri = "mxc://local/fake_pdf_103",
                defaultProfile = DripfeedCardDisplayProfile.E39_400X234,
                actions = listOf(DripfeedMatrixActions.MATRIX_REACT, DripfeedMatrixActions.DRIPFEED_VIEW_MORE),
                remoteCardProfiles = emptyMap(),
            ),
        )
    }

    private val articlesFlow by lazy { MutableStateFlow(initialArticles) }
    private val rpcResultsFlow = MutableStateFlow<List<DripfeedRpcResult>>(
        listOf(
            DripfeedRpcResult(
                eventId = EventId("\$fake_rpc_reader_1"),
                requestId = "seed-reader-101",
                op = "reader",
                ok = true,
                targetEventId = EventId("\$fake_art_1"),
                articleId = 101L,
                error = null,
                reader = DripfeedReaderContent(
                    articleId = 101L,
                    title = "Linux 7.1 CAN/IBus zero-copy telemetry ring",
                    byline = "Jonathan Corbet",
                    siteName = "LWN",
                    sourceUrl = "https://lwn.net/Articles/101",
                    excerpt = null,
                    paragraphs = listOf(
                        "Kernel developers merged a streamlined ring buffer tailored for embedded automotive displays.",
                        "By keeping all message serialization inside Matrix rooms, the head unit stays completely offline-capable.",
                        "Compact A5 PDFs pre-fetched on home Wi-Fi open instantaneously in PdfViewerScreen.",
                        "Rotary knob focus remains deterministic across both the split feed and NorthButtonRow reader bar.",
                    ),
                    wordCount = 52,
                    fetchedAtEpochMs = 1_797_800_301_000L,
                ),
                originTimestampMs = 1_797_800_301_000L,
            ),
            DripfeedRpcResult(
                eventId = EventId("\$fake_rpc_comments_1"),
                requestId = "seed-comments-101",
                op = "comments",
                ok = true,
                targetEventId = EventId("\$fake_art_1"),
                articleId = 101L,
                error = null,
                comments = DripfeedCommentThread(
                    source = "Hacker News",
                    found = true,
                    itemId = "50900101",
                    itemUrl = "https://news.ycombinator.com/item?id=50900101",
                    title = "Linux 7.1 CAN/IBus zero-copy telemetry ring",
                    author = "linster",
                    points = 184,
                    totalComments = 2,
                    comments = listOf(
                        DripfeedCommentNode(
                            id = "c1",
                            author = "e39_driver",
                            text = "This looks awesome on the factory 400x234 BMW BMBT screen!",
                            createdAtEpochMs = 1_797_800_310_000L,
                            depth = 0,
                            children = listOf(
                                DripfeedCommentNode(
                                    id = "c2",
                                    author = "cardputer_fan",
                                    text = "And the 320x170 CardputerZero layout stays super legible too.",
                                    createdAtEpochMs = 1_797_800_320_000L,
                                    depth = 1,
                                    children = emptyList(),
                                ),
                            ),
                        ),
                    ),
                ),
                originTimestampMs = 1_797_800_302_000L,
            ),
        )
    )

    override fun observeConnectionState(): Flow<NewsreaderConnectionState> =
        MutableStateFlow(
            NewsreaderConnectionState.Connected(
                accountId = FAKE_ACCOUNT_ID,
                identityLabel = "@stefan:fake.local",
                syncState = SyncState.RUNNING,
            )
        )

    override fun observeAvailableRooms(): Flow<List<NewsreaderRoomSummary>> =
        MutableStateFlow(
            listOf(
                NewsreaderRoomSummary(FAKE_ACCOUNT_ID, ROOM_TECH, "Tech News", "#news-tech:local", isPinned = false),
                NewsreaderRoomSummary(FAKE_ACCOUNT_ID, ROOM_LOCAL, "Local News", "#news-local:local", isPinned = false),
                NewsreaderRoomSummary(FAKE_ACCOUNT_ID, ROOM_REAL_ESTATE, "Kanata Real Estate", "#kanata-listings:local", isPinned = false),
            )
        )

    override fun observeUnreadArticles(maxEventsPerRoom: Int): Flow<List<DripfeedMatrixArticle>> = articlesFlow

    override fun observeRpcResults(
        accountId: MatrixAccountId,
        roomId: RoomId,
        targetEventId: EventId,
        maxEvents: Int,
    ): Flow<List<DripfeedRpcResult>> =
        rpcResultsFlow.map { list -> list.filter { it.targetEventId == targetEventId } }

    override suspend fun sendReaction(
        accountId: MatrixAccountId,
        roomId: RoomId,
        eventId: EventId,
        key: String,
    ): Result<String> {
        if (key in setOf("✅", "🗑️", "🗑", "❌", "🔖", "⭐", "📌")) {
            articlesFlow.value = articlesFlow.value.filterNot { it.eventId == eventId }
        }
        return Result.success("fake_txn_${UUID.randomUUID().toString().take(8)}")
    }

    override suspend fun redactEvent(
        accountId: MatrixAccountId,
        roomId: RoomId,
        eventId: EventId,
        reason: String,
    ): Result<EventId> {
        articlesFlow.value = articlesFlow.value.filterNot { it.eventId == eventId }
        return Result.success(EventId("\$fake_redact_${UUID.randomUUID().toString().take(8)}"))
    }

    override suspend fun sendCardRpc(
        accountId: MatrixAccountId,
        roomId: RoomId,
        op: String,
        targetEventId: EventId?,
        args: Map<String, JsonElement>,
    ): Result<String> {
        val reqId = "fake-req-${UUID.randomUUID().toString().take(8)}"
        val art = targetEventId?.let { id -> initialArticles.firstOrNull { it.eventId == id } }
        val now = System.currentTimeMillis()
        val result = when (op.lowercase()) {
            "reader" -> DripfeedRpcResult(
                eventId = EventId("\$fake_res_$reqId"),
                requestId = reqId,
                op = "reader",
                ok = art != null,
                targetEventId = targetEventId,
                articleId = art?.articleId,
                error = if (art == null) "Article not found" else null,
                reader = art?.let {
                    DripfeedReaderContent(
                        articleId = it.articleId,
                        title = it.title,
                        byline = it.source,
                        siteName = it.source,
                        sourceUrl = it.canonicalUrl,
                        excerpt = it.summary,
                        paragraphs = listOf(it.summary, "Full ad-free reader body delivered via Matrix RPC."),
                        wordCount = 24,
                        fetchedAtEpochMs = now,
                    )
                },
                originTimestampMs = now,
            )

            "comments" -> DripfeedRpcResult(
                eventId = EventId("\$fake_res_$reqId"),
                requestId = reqId,
                op = "comments",
                ok = true,
                targetEventId = targetEventId,
                articleId = art?.articleId,
                error = null,
                comments = DripfeedCommentThread(
                    source = "Hacker News",
                    found = art?.hasHnComments == true,
                    itemId = "50900102",
                    itemUrl = null,
                    title = art?.title,
                    author = "linster",
                    points = 42,
                    totalComments = if (art?.hasHnComments == true) 1 else 0,
                    comments = if (art?.hasHnComments == true) {
                        listOf(DripfeedCommentNode("fc1", "hn_reader", "Great writeup on offline Matrix sync!", now, 0, emptyList()))
                    } else {
                        emptyList()
                    },
                ),
                originTimestampMs = now,
            )

            "pdf" -> {
                val layout = args["layout"]?.jsonPrimitive?.contentOrNull ?: "compact"
                val incHn = args["include_comments"]?.jsonPrimitive?.booleanOrNull ?: false
                DripfeedRpcResult(
                    eventId = EventId("\$fake_res_$reqId"),
                    requestId = reqId,
                    op = "pdf",
                    ok = art != null,
                    targetEventId = targetEventId,
                    articleId = art?.articleId,
                    error = if (art == null) "Article not found" else null,
                    pdfMxcUri = art?.let { "mxc://local/fake_pdf_${it.articleId}" },
                    pdfFilename = art?.let { "article-${it.articleId}.pdf" },
                    pdfLayout = layout,
                    pdfIncludesComments = incHn,
                    pdfCached = false,
                    originTimestampMs = now,
                )
            }

            else -> DripfeedRpcResult(
                eventId = EventId("\$fake_res_$reqId"),
                requestId = reqId,
                op = op,
                ok = true,
                targetEventId = targetEventId,
                articleId = art?.articleId,
                error = null,
                originTimestampMs = now,
            )
        }
        rpcResultsFlow.value = listOf(result) + rpcResultsFlow.value
        return Result.success(reqId)
    }

    override suspend fun downloadMxcToFile(
        accountId: MatrixAccountId,
        mxcUri: String,
        targetFile: File,
    ): Result<File> = runCatching {
        targetFile.parentFile?.mkdirs()
        if (mxcUri.endsWith(".rc")) {
            val fileName = mxcUri.substringAfterLast('/')
            val rcBytes = loadBundledRcResource(fileName)
            check(rcBytes.isNotEmpty()) { "Missing bundled sample RemoteCompose fixture: $fileName" }
            targetFile.writeBytes(rcBytes)
            return@runCatching targetFile
        }
        val headline = initialArticles.firstOrNull { mxcUri.contains(it.articleId.toString()) }?.title
            ?: "Dripfeed Sample Article"
        targetFile.writeBytes(buildMinimalValidPdfBytes(headline))
        targetFile
    }

    override suspend fun retryConnection(): Boolean = true
}
