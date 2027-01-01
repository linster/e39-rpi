package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/**
 * Tiny loopback-only (`127.0.0.1`) HTTP streaming proxy for Immich video playback (#285).
 *
 * Bridges GStreamer (`ComposeMediaPlayer` / `souphttpsrc`) to Immich's authenticated video endpoints
 * without exposing `x-api-key` in URIs or logs, and without downloading entire video files into RAM
 * or flash storage:
 * - Binds lazily on first video playback to `127.0.0.1:0` (ephemeral port).
 * - Requires an unguessable per-session UUID token in the path (`/immich-video/<token>`).
 * - Forwards `GET`/`HEAD` and HTTP `Range` requests verbatim so GStreamer `qtdemux` can start
 *   playback immediately and seek freely (`206 Partial Content`, `Content-Range`, `Accept-Ranges`).
 * - Streams chunks through a fixed machine-type-sized copy buffer ([ImmichVideoBufferProfile.streamCopyBufferBytes],
 *   16 KiB on 512 MB `CARDPUTER_ZERO`, 64 KiB on 2 GB+ targets) and a bounded daemon worker pool.
 */
@ApplicationScope
class ImmichVideoLoopbackProxy @Inject constructor(
    private val immichClient: ImmichClient,
    val bufferProfile: ImmichVideoBufferProfile,
    private val logger: Logger,
) {
    companion object {
        const val TAG = "ImmichVideoLoopbackProxy"
        private const val PATH_PREFIX = "/immich-video/"
        private const val MAX_REGISTERED_STREAMS = 8
    }

    data class RegisteredStream(
        val token: String,
        val url: String,
        val source: ImmichResolvedVideoSource,
    )

    private val lifecycleLock = Any()
    private val streamsLock = Any()
    private val activeStreams = object : LinkedHashMap<String, ImmichResolvedVideoSource>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, ImmichResolvedVideoSource>?,
        ): Boolean = size > MAX_REGISTERED_STREAMS
    }

    @Volatile
    private var server: HttpServer? = null

    @Volatile
    private var executor: ExecutorService? = null

    @Volatile
    private var boundPort: Int = -1

    private val shutdownHookRegistered = java.util.concurrent.atomic.AtomicBoolean(false)

    val isRunning: Boolean get() = server != null && boundPort > 0

    val activeStreamCount: Int
        get() = synchronized(streamsLock) { activeStreams.size }

    fun registerStream(source: ImmichResolvedVideoSource): RegisteredStream {
        val port = ensureStarted()
        val token = UUID.randomUUID().toString()
        synchronized(streamsLock) {
            activeStreams[token] = source
        }
        val url = "http://127.0.0.1:$port$PATH_PREFIX$token"
        logger.d(
            TAG,
            "Registered Immich video stream token=${token.take(8)} endpoint=${source.endpoint} " +
                "buf=${bufferProfile.streamCopyBufferBytes / 1024}KiB threads=${bufferProfile.maxConcurrentProxyStreams}"
        )
        return RegisteredStream(token = token, url = url, source = source)
    }

    fun unregisterStream(token: String) {
        synchronized(streamsLock) {
            activeStreams.remove(token)
        }
    }

    fun shutdown() {
        synchronized(lifecycleLock) {
            synchronized(streamsLock) {
                activeStreams.clear()
            }
            server?.stop(0)
            server = null
            boundPort = -1
            executor?.shutdownNow()
            executor = null
        }
    }

    private fun ensureStarted(): Int {
        val currentPort = boundPort
        if (server != null && currentPort > 0) return currentPort

        synchronized(lifecycleLock) {
            if (server != null && boundPort > 0) return boundPort

            val threadIdx = AtomicInteger(1)
            val pool = Executors.newFixedThreadPool(bufferProfile.maxConcurrentProxyStreams) { runnable ->
                Thread(runnable, "immich-video-proxy-${threadIdx.getAndIncrement()}").apply {
                    isDaemon = true
                }
            }
            val httpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 8)
            httpServer.executor = pool
            httpServer.createContext(PATH_PREFIX) { exchange -> handleRequest(exchange) }
            httpServer.start()

            server = httpServer
            executor = pool
            boundPort = httpServer.address.port

            if (shutdownHookRegistered.compareAndSet(false, true)) {
                runCatching {
                    Runtime.getRuntime().addShutdownHook(Thread { shutdown() })
                }
            }
            logger.i(
                TAG,
                "Started Immich loopback video proxy on 127.0.0.1:$boundPort " +
                    "(copyBuffer=${bufferProfile.streamCopyBufferBytes / 1024} KiB, workers=${bufferProfile.maxConcurrentProxyStreams})"
            )
            return boundPort
        }
    }

    private fun handleRequest(exchange: HttpExchange) {
        try {
            val method = exchange.requestMethod.uppercase()
            val isHead = method == "HEAD"
            if (method != "GET" && !isHead) {
                sendSimpleError(exchange, 405, "Method Not Allowed")
                return
            }

            val path = exchange.requestURI.path.orEmpty()
            val token = path.removePrefix(PATH_PREFIX).trim()
            if (token.isEmpty() || token.contains('/')) {
                sendSimpleError(exchange, 404, "Not Found")
                return
            }

            val source = synchronized(streamsLock) { activeStreams[token] }
            if (source == null) {
                sendSimpleError(exchange, 404, "Stream Not Found")
                return
            }

            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            logger.d(TAG, "Proxy $method token=${token.take(8)} endpoint=${source.endpoint} range=${rangeHeader ?: "full"}")
            val openResult = runBlocking {
                immichClient.openVideoStream(
                    assetId = source.assetId,
                    endpoint = source.endpoint,
                    rangeHeader = rangeHeader,
                    headOnly = isHead,
                )
            }

            openResult.fold(
                onSuccess = { upstream ->
                    upstream.use { stream ->
                        forwardResponse(exchange, source, stream, isHead)
                    }
                },
                onFailure = { err ->
                    val status = (err as? ImmichApiException)?.statusCode ?: 502
                    logger.w(TAG, "Upstream Immich video stream failed (HTTP $status): ${err.message}")
                    sendSimpleError(exchange, status, err.message ?: "Upstream error")
                },
            )
        } catch (e: IOException) {
            // Expected when GStreamer closes a socket mid-stream during seek or stop.
            logger.d(TAG, "Downstream client closed Immich video stream: ${e.message}")
        } catch (t: Throwable) {
            logger.w(TAG, "Unexpected error in Immich loopback video proxy: ${t.message}")
            runCatching { sendSimpleError(exchange, 500, "Internal proxy error") }
        } finally {
            runCatching { exchange.close() }
        }
    }

    private fun forwardResponse(
        exchange: HttpExchange,
        source: ImmichResolvedVideoSource,
        upstream: ImmichVideoStreamResponse,
        isHead: Boolean,
    ) {
        val headers = exchange.responseHeaders
        headers.set("Content-Type", upstream.contentType.ifBlank { source.contentType })
        headers.set("Cache-Control", "no-store")
        val acceptRanges = upstream.acceptRanges ?: if (source.acceptsRanges) "bytes" else null
        if (!acceptRanges.isNullOrBlank()) {
            headers.set("Accept-Ranges", acceptRanges)
        }
        if (!upstream.contentRange.isNullOrBlank()) {
            headers.set("Content-Range", upstream.contentRange)
        }

        if (isHead || upstream.statusCode == 416) {
            upstream.contentLength?.takeIf { it >= 0L }?.let { len ->
                headers.set("Content-Length", len.toString())
            }
            exchange.sendResponseHeaders(upstream.statusCode, -1L)
            return
        }

        val responseLength = upstream.contentLength?.takeIf { it > 0L } ?: 0L
        exchange.sendResponseHeaders(upstream.statusCode, responseLength)

        val body = upstream.body ?: return
        val buf = ByteArray(bufferProfile.streamCopyBufferBytes)
        exchange.responseBody.use { out ->
            while (true) {
                val n = body.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            out.flush()
        }
    }

    private fun sendSimpleError(exchange: HttpExchange, statusCode: Int, message: String) {
        val bytes = message.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "text/plain; charset=utf-8")
        exchange.sendResponseHeaders(statusCode, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}
