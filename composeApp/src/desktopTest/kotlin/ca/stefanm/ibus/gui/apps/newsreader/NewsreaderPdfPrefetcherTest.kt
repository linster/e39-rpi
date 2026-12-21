package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.SilentLogger
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class NewsreaderPdfPrefetcherTest {

    private fun article(
        id: Long,
        pdfMode: DripfeedPdfMode,
        mxcUri: String? = null,
        hasHn: Boolean = false,
    ) = DripfeedMatrixArticle(
        accountId = MatrixAccountId("stefan_home"),
        roomId = RoomId("!news:home"),
        roomName = "Tech News",
        eventId = EventId("\$ev_$id"),
        originTimestampMs = 1_797_800_000_000L + id,
        articleId = id,
        feedId = "feed_1",
        source = "LWN",
        title = "Story $id",
        summary = "Summary $id",
        canonicalUrl = "https://lwn.net/$id",
        publishedAtMs = 1_797_800_000_000L + id,
        hasHnComments = hasHn,
        pdfMode = pdfMode,
        pdfMxcUri = mxcUri,
        defaultProfile = DripfeedCardDisplayProfile.E39_400X234,
        actions = emptyList(),
        remoteCardProfiles = emptyMap(),
    )

    @Test
    fun autoPrefetchOnlyDownloadsUncachedPreUploadedPdfsAndManualBatchIncludesOnDemand() = runBlocking {
        val cacheDir = Files.createTempDirectory("prefetcher-test").toFile()
        try {
            val rpcFlows = mutableMapOf<EventId, MutableStateFlow<List<DripfeedRpcResult>>>()
            val downloadedMxc = mutableListOf<String>()
            val sentRpcs = mutableListOf<EventId?>()

            val fakeRepo = object : MatrixNewsreaderRepository {
                override fun observeConnectionState(): Flow<NewsreaderConnectionState> = flowOf(NewsreaderConnectionState.NoAccount)
                override fun observeAvailableRooms(): Flow<List<NewsreaderRoomSummary>> = flowOf(emptyList())
                override fun observeUnreadArticles(maxEventsPerRoom: Int): Flow<List<DripfeedMatrixArticle>> = flowOf(emptyList())
                override fun observeRpcResults(
                    accountId: MatrixAccountId,
                    roomId: RoomId,
                    targetEventId: EventId,
                    maxEvents: Int,
                ): Flow<List<DripfeedRpcResult>> = rpcFlows.getOrPut(targetEventId) { MutableStateFlow(emptyList()) }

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
                    val reqId = "req-${sentRpcs.size + 1}"
                    sentRpcs += targetEventId
                    if (targetEventId != null) {
                        val flow = rpcFlows.getOrPut(targetEventId) { MutableStateFlow(emptyList()) }
                        flow.value = listOf(
                            DripfeedRpcResult(
                                eventId = EventId("\$rpc_${sentRpcs.size}"),
                                requestId = reqId,
                                op = "pdf",
                                ok = true,
                                targetEventId = targetEventId,
                                articleId = 2L,
                                error = null,
                                pdfMxcUri = "mxc://home/ondemand_${targetEventId.full.removePrefix("\$")}",
                                pdfFilename = "story.pdf",
                                pdfLayout = "compact",
                                pdfIncludesComments = false,
                            )
                        )
                    }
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
            val prefetcher = NewsreaderPdfPrefetcher(fakeRepo, resolver, NotificationHub(), SilentLogger)

            val articles = listOf(
                article(1L, DripfeedPdfMode.PRE_UPLOAD, mxcUri = "mxc://home/pre_1"),
                article(2L, DripfeedPdfMode.ON_DEMAND, mxcUri = null),
                article(3L, DripfeedPdfMode.NONE, mxcUri = null),
            )

            // 1. Auto-prefetch only fetches PRE_UPLOAD (#1) and triggers zero RPCs
            val autoRes = prefetcher.prefetchPreUploaded(
                articles = articles,
                layout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
                cacheDir = cacheDir,
            )
            assertEquals(1, autoRes.total)
            assertEquals(1, autoRes.downloaded)
            assertEquals(0, autoRes.alreadyCached)
            assertEquals(0, autoRes.failed)
            assertTrue(sentRpcs.isEmpty())
            assertEquals(listOf("mxc://home/pre_1"), downloadedMxc)

            // 2. Manual download with includeOnDemandRpc = true skips #1 (already cached),
            // fetches #2 via Matrix RPC, and ignores #3 (PdfMode.NONE)
            val manualRes = prefetcher.runBatch(
                articles = articles,
                includeOnDemandRpc = true,
                layout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
                includeComments = false,
                isOnline = true,
                cacheDir = cacheDir,
                postNotifications = true,
            )
            assertFalse(manualRes.running)
            assertEquals(2, manualRes.total)
            assertEquals(1, manualRes.alreadyCached)
            assertEquals(1, manualRes.downloaded)
            assertEquals(0, manualRes.failed)
            assertEquals(listOf(EventId("\$ev_2")), sentRpcs)
            assertEquals(2, prefetcher.countCachedPdfFiles(cacheDir))

            // 3. Clearing local cache removes the exported PDF files
            assertEquals(2, prefetcher.clearLocalPdfCache(cacheDir))
            assertEquals(0, prefetcher.countCachedPdfFiles(cacheDir))
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun cancelingPrefetchBatchResetsRunningStateCleanly() = runBlocking {
        val cacheDir = Files.createTempDirectory("prefetcher-cancel").toFile()
        try {
            val slowRepo = object : MatrixNewsreaderRepository {
                override fun observeConnectionState(): Flow<NewsreaderConnectionState> = flowOf(NewsreaderConnectionState.NoAccount)
                override fun observeAvailableRooms(): Flow<List<NewsreaderRoomSummary>> = flowOf(emptyList())
                override fun observeUnreadArticles(maxEventsPerRoom: Int): Flow<List<DripfeedMatrixArticle>> = flowOf(emptyList())
                override fun observeRpcResults(
                    accountId: MatrixAccountId,
                    roomId: RoomId,
                    targetEventId: EventId,
                    maxEvents: Int,
                ): Flow<List<DripfeedRpcResult>> = flowOf(emptyList())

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
                ) = Result.success("req")

                override suspend fun downloadMxcToFile(
                    accountId: MatrixAccountId,
                    mxcUri: String,
                    targetFile: File,
                ): Result<File> {
                    delay(500)
                    targetFile.parentFile?.mkdirs()
                    targetFile.writeText("%PDF-1.4")
                    return Result.success(targetFile)
                }

                override suspend fun retryConnection(): Boolean = true
            }

            val prefetcher = NewsreaderPdfPrefetcher(slowRepo, NewsreaderPdfResolver(slowRepo), NotificationHub(), SilentLogger)
            val batch = listOf(
                article(10L, DripfeedPdfMode.PRE_UPLOAD, mxcUri = "mxc://home/p10"),
                article(11L, DripfeedPdfMode.PRE_UPLOAD, mxcUri = "mxc://home/p11"),
            )

            val job = launch {
                try {
                    prefetcher.runBatch(
                        articles = batch,
                        includeOnDemandRpc = false,
                        layout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
                        includeComments = false,
                        isOnline = true,
                        cacheDir = cacheDir,
                        postNotifications = false,
                    )
                } catch (_: CancellationException) {
                    // expected
                }
            }
            delay(80)
            job.cancel()
            job.join()

            assertFalse(prefetcher.progress.value.running)
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
