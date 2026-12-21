package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class NewsreaderPdfPrefetchProgress(
    val running: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val downloaded: Int = 0,
    val alreadyCached: Int = 0,
    val failed: Int = 0,
    val currentTitle: String? = null,
) {
    fun formatSummary(): String = when {
        total == 0 -> "No unread PDFs to cache"
        running -> "Caching PDFs ($completed/$total)..."
        failed > 0 -> "Cached ${downloaded + alreadyCached}/$total PDFs ($failed failed)"
        alreadyCached > 0 && downloaded == 0 -> "All $total PDF(s) already cached"
        alreadyCached > 0 -> "Cached $downloaded new PDF(s) ($alreadyCached already cached)"
        else -> "Cached $downloaded/$total PDF(s)"
    }
}

/**
 * Warms Trixnity's `OkioMediaStore` and local PDF export cache for unread Dripfeed articles (#208)
 * so opening **View PDF** in `DripFeedCardDetailsScreen` (`#205`) is instant and works offline.
 */
@ApplicationScope
class NewsreaderPdfPrefetcher @Inject constructor(
    private val repository: MatrixNewsreaderRepository,
    private val pdfResolver: NewsreaderPdfResolver,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
) {
    companion object {
        private const val TAG = "NewsreaderPdfPrefetcher"
    }

    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeManualJob: Job? = null

    private val _progress = MutableStateFlow(NewsreaderPdfPrefetchProgress())
    val progress: StateFlow<NewsreaderPdfPrefetchProgress> = _progress.asStateFlow()

    /**
     * Automatically pre-downloads unread articles that already have a `PRE_UPLOAD` `pdf_mxc_uri`
     * without triggering any on-demand RPCs or noisy toast spam.
     */
    suspend fun prefetchPreUploaded(
        articles: List<DripfeedMatrixArticle>,
        layout: E39Config.NewsreaderConfig.PdfLayout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
        includeComments: Boolean = false,
        cacheDir: File = NewsreaderPdfResolver.defaultPdfCacheDir(),
        postNotifications: Boolean = false,
    ): NewsreaderPdfPrefetchProgress {
        val eligible = articles.filter { !it.pdfMxcUri.isNullOrBlank() }
        if (eligible.isEmpty()) return NewsreaderPdfPrefetchProgress()
        return runBatch(
            articles = eligible,
            includeOnDemandRpc = false,
            layout = layout,
            includeComments = includeComments,
            isOnline = true,
            cacheDir = cacheDir,
            postNotifications = postNotifications,
        )
    }

    /**
     * Starts a manual *"Download All Unread PDFs"* batch in the background (with `NotificationHub`
     * progress updates). Cancels any prior manual batch cleanly.
     */
    fun startManualDownloadAll(
        articles: List<DripfeedMatrixArticle>,
        includeOnDemandRpc: Boolean,
        layout: E39Config.NewsreaderConfig.PdfLayout,
        includeComments: Boolean,
        isOnline: Boolean,
        cacheDir: File = NewsreaderPdfResolver.defaultPdfCacheDir(),
    ): Job {
        activeManualJob?.cancel()
        val job = prefetchScope.launch {
            runBatch(
                articles = articles,
                includeOnDemandRpc = includeOnDemandRpc,
                layout = layout,
                includeComments = includeComments,
                isOnline = isOnline,
                cacheDir = cacheDir,
                postNotifications = true,
            )
        }
        activeManualJob = job
        return job
    }

    fun cancelActiveDownload() {
        activeManualJob?.cancel()
        activeManualJob = null
        if (_progress.value.running) {
            _progress.value = _progress.value.copy(running = false, currentTitle = null)
            notificationHub.postNotificationBackground(
                Notification(Notification.NotificationImage.MESSAGE_CIRCLE, "Newsreader", "PDF download canceled")
            )
        }
    }

    suspend fun runBatch(
        articles: List<DripfeedMatrixArticle>,
        includeOnDemandRpc: Boolean,
        layout: E39Config.NewsreaderConfig.PdfLayout,
        includeComments: Boolean,
        isOnline: Boolean,
        cacheDir: File = NewsreaderPdfResolver.defaultPdfCacheDir(),
        postNotifications: Boolean = true,
        rpcTimeoutMs: Long = NewsreaderPdfResolver.DEFAULT_RPC_TIMEOUT_MS,
    ): NewsreaderPdfPrefetchProgress {
        val eligible = articles.filter { art ->
            when {
                !art.pdfMxcUri.isNullOrBlank() -> true
                includeOnDemandRpc && art.pdfMode != DripfeedPdfMode.NONE -> true
                else -> false
            }
        }

        if (eligible.isEmpty()) {
            val empty = NewsreaderPdfPrefetchProgress(running = false, total = 0)
            _progress.value = empty
            if (postNotifications) {
                notificationHub.postNotificationBackground(
                    Notification(Notification.NotificationImage.MESSAGE_CIRCLE, "Newsreader", empty.formatSummary())
                )
            }
            return empty
        }

        var completed = 0
        var downloaded = 0
        var alreadyCached = 0
        var failed = 0

        _progress.value = NewsreaderPdfPrefetchProgress(
            running = true,
            completed = 0,
            total = eligible.size,
        )

        try {
            for (article in eligible) {
                currentCoroutineContext().ensureActive()

                val effectiveIncludeComments = includeComments && article.hasHnComments
                val targetFile = File(
                    cacheDir,
                    NewsreaderPdfResolver.localPdfFilename(article.title, article.articleId, layout, effectiveIncludeComments),
                )

                _progress.value = NewsreaderPdfPrefetchProgress(
                    running = true,
                    completed = completed,
                    total = eligible.size,
                    downloaded = downloaded,
                    alreadyCached = alreadyCached,
                    failed = failed,
                    currentTitle = article.title,
                )

                if (targetFile.isFile && targetFile.length() > 0L) {
                    alreadyCached++
                } else {
                    val cachedRpcs = runCatching {
                        repository.observeRpcResults(article.accountId, article.roomId, article.eventId).first()
                    }.getOrDefault(emptyList())

                    val res = pdfResolver.resolveAndDownloadPdf(
                        article = article,
                        cachedRpcResults = cachedRpcs,
                        layout = layout,
                        includeComments = effectiveIncludeComments,
                        isOnline = isOnline,
                        cacheDir = cacheDir,
                        rpcTimeoutMs = rpcTimeoutMs,
                    )
                    if (res.isSuccess) {
                        downloaded++
                    } else {
                        failed++
                        logger.w(TAG, "Prefetch failed for article #${article.articleId}: ${res.exceptionOrNull()?.message}")
                    }
                }

                completed++
                val step = NewsreaderPdfPrefetchProgress(
                    running = completed < eligible.size,
                    completed = completed,
                    total = eligible.size,
                    downloaded = downloaded,
                    alreadyCached = alreadyCached,
                    failed = failed,
                    currentTitle = if (completed < eligible.size) article.title else null,
                )
                _progress.value = step

                if (postNotifications && (completed == eligible.size || completed % 3 == 0)) {
                    notificationHub.postNotificationBackground(
                        Notification(
                            if (completed == eligible.size && failed == 0) Notification.NotificationImage.MESSAGE_CIRCLE
                            else if (completed == eligible.size && failed > 0) Notification.NotificationImage.ALERT_TRIANGLE
                            else Notification.NotificationImage.MESSAGE_CIRCLE,
                            "Newsreader PDFs",
                            if (completed < eligible.size) "Cached $completed/${eligible.size} PDFs..." else step.formatSummary(),
                        )
                    )
                }
            }
            return _progress.value.copy(running = false, currentTitle = null).also { _progress.value = it }
        } catch (ce: CancellationException) {
            _progress.value = _progress.value.copy(running = false, currentTitle = null)
            throw ce
        }
    }

    fun countCachedPdfFiles(cacheDir: File = NewsreaderPdfResolver.defaultPdfCacheDir()): Int {
        if (!cacheDir.isDirectory) return 0
        return cacheDir.listFiles()?.count { it.isFile && it.name.endsWith(".pdf") && it.length() > 0L } ?: 0
    }

    fun clearLocalPdfCache(cacheDir: File = NewsreaderPdfResolver.defaultPdfCacheDir()): Int {
        if (!cacheDir.isDirectory) return 0
        var removed = 0
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".pdf") || file.name.endsWith(".tmp"))) {
                if (file.delete()) removed++
            }
        }
        return removed
    }
}
