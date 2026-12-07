package ca.stefanm.mpd

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration

actual fun defaultMpdTransportFactory(): MpdTransportFactory = JvmSocketMpdTransportFactory

internal actual val mpdIoDispatcher: CoroutineDispatcher = Dispatchers.IO

/**
 * JVM TCP socket transport backed by [java.net.Socket] and Okio buffered streams.
 */
object JvmSocketMpdTransportFactory : MpdTransportFactory {

    override suspend fun connect(
        host: String,
        port: Int,
        connectTimeout: Duration,
        readTimeout: Duration?,
    ): MpdTransport = withContext(Dispatchers.IO) {
        val socket = Socket()
        try {
            socket.keepAlive = true
            socket.tcpNoDelay = true
            socket.soTimeout = readTimeout?.inWholeMilliseconds?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0
            val connectMs = connectTimeout.inWholeMilliseconds.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
            socket.connect(InetSocketAddress(host, port), connectMs)
            JvmSocketMpdTransport(socket)
        } catch (e: IOException) {
            runCatching { socket.close() }
            throw MpdConnectionException("Failed to connect to MPD at $host:$port: ${e.message}", e)
        }
    }
}

private class JvmSocketMpdTransport(
    private val socket: Socket,
) : MpdTransport {
    override val source: BufferedSource = socket.source().buffer()
    override val sink: BufferedSink = socket.sink().buffer()

    override fun close() {
        // Close the socket first so any blocked read() unblocks immediately.
        runCatching { socket.close() }
        runCatching { source.close() }
        runCatching { sink.close() }
    }
}
