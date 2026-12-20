package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import javax.inject.Inject

/**
 * Resolves an article's Matrix `mxc://` PDF (supporting both per-feed `PRE_UPLOAD` and
 * `ON_DEMAND` Matrix RPC modes from `linster/nix-dripfeed#14`) and downloads it through
 * Trixnity's `OkioMediaStore` into a local file ready for `PdfViewerScreen` (#205).
 */
@ApplicationScope
class NewsreaderPdfResolver @Inject constructor(
    private val repository: MatrixNewsreaderRepository,
) {
    companion object {
        const val DEFAULT_RPC_TIMEOUT_MS = 30_000L

        fun defaultPdfCacheDir(): File = File(ConfigurationStorage.e39BaseFolder, "matrix/mxc-pdf-cache")

        fun localPdfFilename(
            title: String,
            articleId: Long,
            layout: E39Config.NewsreaderConfig.PdfLayout,
            includeComments: Boolean,
        ): String {
            val slug = title.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .take(40)
                .ifBlank { "article" }
            val layoutSuffix = if (layout == E39Config.NewsreaderConfig.PdfLayout.STANDARD) "-std" else ""
            val hnSuffix = if (includeComments) "-hn" else ""
            return "$slug-$articleId$layoutSuffix$hnSuffix.pdf"
        }
    }

    /**
     * Returns an already-known `mxc://` URI for [article] if available either from `PRE_UPLOAD`
     * on the article event or from a previously synced `dev.esquilax.card.rpc_result` in H2.
     */
    fun findKnownPdfMxcUri(
        article: DripfeedMatrixArticle,
        cachedRpcResults: List<DripfeedRpcResult>,
        layout: E39Config.NewsreaderConfig.PdfLayout,
        includeComments: Boolean,
    ): String? {
        if (!includeComments && layout == E39Config.NewsreaderConfig.PdfLayout.COMPACT && !article.pdfMxcUri.isNullOrBlank()) {
            return article.pdfMxcUri
        }
        return cachedRpcResults.firstOrNull { res ->
            res.ok &&
                res.op == "pdf" &&
                !res.pdfMxcUri.isNullOrBlank() &&
                res.pdfIncludesComments == includeComments &&
                (res.pdfLayout == null || res.pdfLayout.equals(layout.wireValue, ignoreCase = true))
        }?.pdfMxcUri
    }

    suspend fun resolveAndDownloadPdf(
        article: DripfeedMatrixArticle,
        cachedRpcResults: List<DripfeedRpcResult>,
        layout: E39Config.NewsreaderConfig.PdfLayout,
        includeComments: Boolean,
        isOnline: Boolean,
        cacheDir: File = defaultPdfCacheDir(),
        rpcTimeoutMs: Long = DEFAULT_RPC_TIMEOUT_MS,
        onStatus: (String) -> Unit = {},
    ): Result<File> {
        val targetFile = File(cacheDir, localPdfFilename(article.title, article.articleId, layout, includeComments))

        // Fast path 1: already extracted to local file
        if (targetFile.isFile && targetFile.length() > 0L) {
            return Result.success(targetFile)
        }

        // Fast path 2: known mxc:// URI (PRE_UPLOAD or prior ON_DEMAND rpc_result in H2)
        val knownMxc = findKnownPdfMxcUri(article, cachedRpcResults, layout, includeComments)
        if (knownMxc != null) {
            onStatus("Loading PDF from Matrix...")
            return repository.downloadMxcToFile(article.accountId, knownMxc, targetFile)
        }

        // On-demand path: request PDF generation over Matrix RPC
        if (!isOnline) {
            return Result.failure(IllegalStateException("Offline — PDF not cached locally"))
        }

        onStatus("Generating PDF via Matrix...")
        val requestId = repository.sendCardRpc(
            accountId = article.accountId,
            roomId = article.roomId,
            op = "pdf",
            targetEventId = article.eventId,
            args = mapOf(
                "layout" to JsonPrimitive(layout.wireValue),
                "include_comments" to JsonPrimitive(includeComments),
            ),
        ).getOrElse { err ->
            return Result.failure(err)
        }

        val reply = withTimeoutOrNull(rpcTimeoutMs) {
            repository.observeRpcResults(article.accountId, article.roomId, article.eventId)
                .first { list -> list.any { it.requestId == requestId } }
                .first { it.requestId == requestId }
        } ?: return Result.failure(IllegalStateException("Timed out waiting for Matrix PDF reply"))

        if (!reply.ok || reply.pdfMxcUri.isNullOrBlank()) {
            return Result.failure(IllegalStateException(reply.error ?: "Server failed to render PDF"))
        }

        onStatus("Downloading PDF...")
        return repository.downloadMxcToFile(article.accountId, reply.pdfMxcUri, targetFile)
    }
}
