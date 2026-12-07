package ca.stefanm.mpd

import kotlinx.coroutines.CoroutineDispatcher
import okio.BufferedSink
import okio.BufferedSource
import okio.Closeable
import kotlin.time.Duration

/**
 * Platform-independent byte stream connection to an MPD server.
 */
interface MpdTransport : Closeable {
    val source: BufferedSource
    val sink: BufferedSink
}

/**
 * Opens an [MpdTransport] to an MPD host and port.
 *
 * [readTimeout] is `null` for `idle` connections (which block indefinitely waiting for server events).
 */
fun interface MpdTransportFactory {
    suspend fun connect(
        host: String,
        port: Int,
        connectTimeout: Duration,
        readTimeout: Duration?,
    ): MpdTransport
}

/** Platform default [MpdTransportFactory] (TCP sockets on JVM). */
expect fun defaultMpdTransportFactory(): MpdTransportFactory

/** Platform blocking-I/O dispatcher used for socket reads/writes. */
internal expect val mpdIoDispatcher: CoroutineDispatcher
