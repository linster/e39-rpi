package ca.stefanm.mpd

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okio.Closeable
import okio.IOException
import kotlin.time.Duration

/**
 * A single open MPD TCP connection: handles the `OK MPD` greeting, optional `password` auth,
 * single commands, command lists, and binary responses.
 *
 * Not thread-safe on its own; [MpdClient] serializes command-socket access with a `Mutex`.
 */
class MpdConnection private constructor(
    private val transport: MpdTransport,
    val serverVersion: String,
    private val ioDispatcher: CoroutineDispatcher,
) : Closeable {

    companion object {
        suspend fun open(
            config: MpdConnectionConfig,
            transportFactory: MpdTransportFactory,
            connectTimeout: Duration,
            readTimeout: Duration?,
            ioDispatcher: CoroutineDispatcher = mpdIoDispatcher,
        ): MpdConnection {
            val transport = transportFactory.connect(
                host = config.host,
                port = config.port,
                connectTimeout = connectTimeout,
                readTimeout = readTimeout,
            )
            return try {
                val version = withContext(ioDispatcher) {
                    val greetingLine = try {
                        transport.source.readUtf8Line()
                    } catch (e: IOException) {
                        throw MpdConnectionException("Failed to read MPD greeting", e)
                    }
                    MpdProtocol.parseGreeting(greetingLine)
                }
                val conn = MpdConnection(transport, version, ioDispatcher)
                if (config.password.isNotEmpty()) {
                    conn.executeRaw(MpdCommand("password", config.password))
                }
                conn
            } catch (e: Throwable) {
                runCatching { transport.close() }
                throw e
            }
        }
    }

    suspend fun <T> execute(request: MpdRequest<T>): T {
        val response = executeRaw(request.command)
        return request.parse(response)
    }

    suspend fun executeRaw(
        command: MpdCommand,
        maxBinaryBytes: Int = MpdProtocol.DEFAULT_MAX_BINARY_BYTES,
    ): MpdResponse = withContext(ioDispatcher) {
        MpdProtocol.writeCommand(transport.sink, command)
        MpdProtocol.readSingleResponse(transport.source, maxBinaryBytes)
    }

    suspend fun executeCommandList(commands: List<MpdCommand>): MpdResponse = withContext(ioDispatcher) {
        MpdProtocol.writeCommandList(transport.sink, commands, okPerCommand = false)
        MpdProtocol.readSingleResponse(transport.source)
    }

    suspend fun executeCommandListOk(commands: List<MpdCommand>): List<MpdResponse> = withContext(ioDispatcher) {
        MpdProtocol.writeCommandList(transport.sink, commands, okPerCommand = true)
        MpdProtocol.readCommandListOkResponses(transport.source, expectedCount = commands.size)
    }

    override fun close() {
        runCatching { transport.close() }
    }
}
