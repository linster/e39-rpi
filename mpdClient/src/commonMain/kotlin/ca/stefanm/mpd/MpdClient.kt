package ca.stefanm.mpd

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import okio.Buffer
import okio.Closeable
import okio.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Two-socket Kotlin-coroutines MPD client:
 * - A `Mutex`-serialized command socket for playback, queue, playlist, library, and album-art
 *   commands (with transparent single reconnect/retry on stale connections).
 * - A dedicated `idle` socket via [idleEvents] for zero-polling push notifications.
 */
class MpdClient(
    private val config: MpdConnectionConfig = MpdConnectionConfig(),
    private val transportFactory: MpdTransportFactory = defaultMpdTransportFactory(),
    private val connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
    private val commandReadTimeout: Duration = DEFAULT_COMMAND_READ_TIMEOUT,
    private val minReconnectBackoff: Duration = DEFAULT_MIN_BACKOFF,
    private val maxReconnectBackoff: Duration = DEFAULT_MAX_BACKOFF,
    private val maxCommandListBytes: Int = MpdProtocol.DEFAULT_MAX_COMMAND_LIST_BYTES,
    private val ioDispatcher: CoroutineDispatcher = mpdIoDispatcher,
    private val onLog: ((String) -> Unit)? = null,
) : Closeable {

    companion object {
        val DEFAULT_CONNECT_TIMEOUT = 3.seconds
        val DEFAULT_COMMAND_READ_TIMEOUT = 10.seconds
        val DEFAULT_MIN_BACKOFF = 1.seconds
        val DEFAULT_MAX_BACKOFF = 30.seconds
        const val DEFAULT_MAX_ALBUM_ART_BYTES = 5 * 1024 * 1024

        val DEFAULT_IDLE_SUBSYSTEMS: Set<MpdSubsystem> = setOf(
            MpdSubsystem.PLAYER,
            MpdSubsystem.PLAYLIST,
            MpdSubsystem.MIXER,
            MpdSubsystem.OPTIONS,
            MpdSubsystem.DATABASE,
            MpdSubsystem.STORED_PLAYLIST,
            MpdSubsystem.UPDATE,
        )
    }

    private val commandMutex = Mutex()
    private var commandConnection: MpdConnection? = null

    // --- Single Commands ---

    suspend fun status(): MpdStatus = execute(MpdRequests.status())
    suspend fun currentSong(): MpdSong? = execute(MpdRequests.currentSong())
    suspend fun play(pos: Int? = null) = execute(MpdRequests.play(pos))
    suspend fun playId(id: Int) = execute(MpdRequests.playId(id))
    suspend fun pause(paused: Boolean? = null) = execute(MpdRequests.pause(paused))
    suspend fun stop() = execute(MpdRequests.stop())
    suspend fun next() = execute(MpdRequests.next())
    suspend fun previous() = execute(MpdRequests.previous())
    suspend fun seekCur(seconds: Double) = execute(MpdRequests.seekCur(seconds))
    suspend fun setVolume(volume: Int) = execute(MpdRequests.setVolume(volume))
    suspend fun setRepeat(enabled: Boolean) = execute(MpdRequests.setRepeat(enabled))
    suspend fun setRandom(enabled: Boolean) = execute(MpdRequests.setRandom(enabled))
    suspend fun setSingle(mode: MpdSingleMode) = execute(MpdRequests.setSingle(mode))
    suspend fun setConsume(enabled: Boolean) = execute(MpdRequests.setConsume(enabled))

    suspend fun queue(): List<MpdSong> = execute(MpdRequests.queue())
    suspend fun add(uri: String) = execute(MpdRequests.add(uri))
    suspend fun addId(uri: String, pos: Int? = null): Int = execute(MpdRequests.addId(uri, pos))
    suspend fun clear() = execute(MpdRequests.clear())
    suspend fun deleteId(id: Int) = execute(MpdRequests.deleteId(id))
    suspend fun moveId(id: Int, toPos: Int) = execute(MpdRequests.moveId(id, toPos))
    suspend fun loadPlaylist(name: String) = execute(MpdRequests.loadPlaylist(name))

    suspend fun listPlaylists(): List<MpdPlaylistSummary> = execute(MpdRequests.listPlaylists())
    suspend fun listPlaylistInfo(name: String): List<MpdSong> = execute(MpdRequests.listPlaylistInfo(name))
    suspend fun savePlaylist(name: String) = execute(MpdRequests.savePlaylist(name))
    suspend fun playlistAdd(name: String, uri: String) = execute(MpdRequests.playlistAdd(name, uri))
    suspend fun playlistClear(name: String) = execute(MpdRequests.playlistClear(name))
    suspend fun playlistDelete(name: String, pos: Int) = execute(MpdRequests.playlistDelete(name, pos))
    suspend fun removePlaylist(name: String) = execute(MpdRequests.removePlaylist(name))
    suspend fun renamePlaylist(oldName: String, newName: String) = execute(MpdRequests.renamePlaylist(oldName, newName))

    suspend fun listArtists(): List<String> = execute(MpdRequests.listArtists())
    suspend fun listAlbums(artist: String? = null): List<String> = execute(MpdRequests.listAlbums(artist))
    suspend fun findSongs(artist: String? = null, album: String? = null): List<MpdSong> =
        execute(MpdRequests.findSongs(artist, album))
    suspend fun searchSongs(
        artist: String? = null,
        album: String? = null,
        title: String? = null,
        any: String? = null,
    ): List<MpdSong> =
        execute(MpdRequests.searchSongs(artist, album, title, any))
    suspend fun listDirectory(path: String = ""): List<MpdDirectoryEntry> = execute(MpdRequests.listDirectory(path))
    suspend fun listAllSongs(path: String = ""): List<MpdSong> = execute(MpdRequests.listAllSongs(path))
    suspend fun update(path: String? = null): Int = execute(MpdRequests.update(path))

    suspend fun ping() = execute(MpdRequests.ping())
    suspend fun raw(name: String, vararg args: String): MpdResponse = execute(MpdRequests.raw(name, *args))

    suspend fun <T> execute(request: MpdRequest<T>): T =
        withCommandConnection { conn -> conn.execute(request) }

    // --- Command Lists ---

    /**
     * Executes an atomic `command_list_begin` ... `command_list_end` batch.
     * No-op if [block] adds no commands.
     */
    suspend fun commandList(block: MpdCommandListBuilder.() -> Unit) {
        val builder = MpdCommandListBuilder().apply(block)
        if (builder.commands.isEmpty()) return
        withCommandConnection { conn -> conn.executeCommandList(builder.commands) }
    }

    /**
     * Executes a `command_list_ok_begin` ... `command_list_end` batch, resolving every
     * [MpdResult] handle created inside [block] before returning [block]'s result.
     */
    suspend fun <R> commandListOk(block: MpdCommandListOkBuilder.() -> R): R {
        val builder = MpdCommandListOkBuilder()
        val returned = builder.block()
        if (builder.entries.isEmpty()) return returned
        val commands = builder.entries.map { it.first }
        val responses = withCommandConnection { conn -> conn.executeCommandListOk(commands) }
        for (i in builder.entries.indices) {
            builder.entries[i].second.resolve(responses[i])
        }
        return returned
    }

    // --- Chunked Bulk Queue & Playlist Helpers ---

    /** Adds all [uris] to the queue using byte-bounded command lists. */
    suspend fun addAll(uris: List<String>) {
        if (uris.isEmpty()) return
        executeChunkedCommandList(uris.map { MpdRequests.add(it).command })
    }

    /** Adds all [uris] to the queue and returns every assigned song ID in order. */
    suspend fun addAllWithIds(uris: List<String>): List<Int> {
        if (uris.isEmpty()) return emptyList()
        val commands = uris.map { MpdRequests.addId(it).command }
        val chunks = MpdProtocol.chunkCommandsByByteSize(commands, maxCommandListBytes)
        val ids = ArrayList<Int>(uris.size)
        for (chunk in chunks) {
            val responses = withCommandConnection { conn -> conn.executeCommandListOk(chunk) }
            for (resp in responses) {
                ids.add(MpdParsers.parseAddedId(resp))
            }
        }
        return ids
    }

    /** Replaces the queue with [uris] and starts playback at [startPos] (or just clears if empty). */
    suspend fun replaceQueueAndPlay(uris: List<String>, startPos: Int = 0) {
        if (uris.isEmpty()) {
            clear()
            return
        }
        val commands = buildList(uris.size + 2) {
            add(MpdRequests.clear().command)
            for (uri in uris) add(MpdRequests.add(uri).command)
            add(MpdRequests.play(startPos).command)
        }
        executeChunkedCommandList(commands)
    }

    /** Removes all [songIds] from the queue using byte-bounded command lists. */
    suspend fun deleteIds(songIds: List<Int>) {
        if (songIds.isEmpty()) return
        executeChunkedCommandList(songIds.map { MpdRequests.deleteId(it).command })
    }

    /** Appends all [uris] to stored playlist [name] using byte-bounded command lists. */
    suspend fun playlistAddAll(name: String, uris: List<String>) {
        if (uris.isEmpty()) return
        executeChunkedCommandList(uris.map { MpdRequests.playlistAdd(name, it).command })
    }

    /** Replaces stored playlist [name] with [uris] (clears first, then appends in byte-bounded batches). */
    suspend fun replacePlaylist(name: String, uris: List<String>) {
        if (uris.isEmpty()) {
            playlistClear(name)
            return
        }
        val commands = buildList(uris.size + 1) {
            add(MpdRequests.playlistClear(name).command)
            for (uri in uris) add(MpdRequests.playlistAdd(name, uri).command)
        }
        executeChunkedCommandList(commands)
    }

    private suspend fun executeChunkedCommandList(commands: List<MpdCommand>) {
        val chunks = MpdProtocol.chunkCommandsByByteSize(commands, maxCommandListBytes)
        for (chunk in chunks) {
            withCommandConnection { conn -> conn.executeCommandList(chunk) }
        }
    }

    // --- Album Art ---

    /**
     * Fetches album artwork for [uri]: tries `readpicture` (embedded art) first, falling back to
     * `albumart` (folder cover image). Returns `null` if no artwork exists or if it exceeds [maxBytes].
     */
    suspend fun getAlbumArt(
        uri: String,
        maxBytes: Int = DEFAULT_MAX_ALBUM_ART_BYTES,
    ): MpdAlbumArt? {
        val embedded = fetchArtChunks("readpicture", uri, maxBytes)
        if (embedded != null) return embedded
        return fetchArtChunks("albumart", uri, maxBytes)
    }

    private suspend fun fetchArtChunks(
        commandName: String,
        uri: String,
        maxBytes: Int,
    ): MpdAlbumArt? {
        val buffer = Buffer()
        var offset = 0
        var totalSize: Int? = null
        var mimeType: String? = null

        while (true) {
            val response = try {
                withCommandConnection { conn ->
                    conn.executeRaw(MpdCommand(commandName, uri, offset.toString()), maxBinaryBytes = maxBytes)
                }
            } catch (e: MpdCommandException) {
                if (e.errorCode == MpdErrorCode.NO_EXIST || e.errorCode == MpdErrorCode.UNKNOWN) {
                    return null
                }
                throw e
            }

            if (mimeType == null) {
                mimeType = response.firstValue("type")
            }
            val size = response.firstValue("size")?.toIntOrNull()
            if (size == null || size <= 0) {
                return null
            }
            if (size > maxBytes) {
                onLog?.invoke("$commandName for '$uri' size $size exceeds maxBytes $maxBytes; skipping")
                return null
            }
            totalSize = size

            val chunk = response.binary
            if (chunk == null || chunk.isEmpty()) {
                return if (buffer.size > 0) MpdAlbumArt(buffer.readByteArray(), mimeType) else null
            }
            if (buffer.size + chunk.size > maxBytes) {
                onLog?.invoke("$commandName for '$uri' accumulated bytes exceed maxBytes $maxBytes; skipping")
                return null
            }
            buffer.write(chunk)
            offset += chunk.size
            if (offset >= totalSize) {
                return MpdAlbumArt(buffer.readByteArray(), mimeType)
            }
        }
    }

    // --- Idle Push Stream ---

    /**
     * Opens a dedicated MPD connection running `idle` on [subsystems] and emits [MpdIdleEvent]s.
     *
     * Automatically reconnects with exponential backoff ([minReconnectBackoff] .. [maxReconnectBackoff])
     * when the connection drops or fails. Cancelling the collecting coroutine closes the socket
     * immediately to unblock any pending read.
     */
    fun idleEvents(
        subsystems: Set<MpdSubsystem> = DEFAULT_IDLE_SUBSYSTEMS,
    ): Flow<MpdIdleEvent> = flow {
        // Yield once so callers using collectLatest on the same dispatcher as ioDispatcher
        // always finish starting the coroutine before the first blocking socket call.
        yield()
        val idleCmd = MpdCommand("idle", subsystems.map { it.wireName })
        var backoff = minReconnectBackoff
        var wasConnected = false

        while (currentCoroutineContext().isActive) {
            var conn: MpdConnection? = null
            try {
                conn = MpdConnection.open(
                    config = config,
                    transportFactory = transportFactory,
                    connectTimeout = connectTimeout,
                    readTimeout = null,
                    ioDispatcher = ioDispatcher,
                )
                val openedConn = conn
                backoff = minReconnectBackoff
                wasConnected = true
                emit(MpdIdleEvent.Connected(openedConn.serverVersion))

                coroutineScope {
                    val closeOnCancel = launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            openedConn.close()
                        }
                    }
                    try {
                        while (isActive) {
                            val response = openedConn.executeRaw(idleCmd)
                            val changed = MpdParsers.parseChangedSubsystems(response)
                            if (changed.isNotEmpty()) {
                                emit(MpdIdleEvent.Changed(changed))
                            }
                        }
                    } finally {
                        closeOnCancel.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentCoroutineContext().ensureActive()
                val reason = e.message ?: e::class.simpleName ?: "MPD idle error"
                onLog?.invoke("MPD idle disconnected: $reason")
                if (wasConnected || backoff == minReconnectBackoff) {
                    emit(MpdIdleEvent.Disconnected(reason))
                    wasConnected = false
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(maxReconnectBackoff)
            } finally {
                conn?.close()
            }
        }
    }

    // --- Command Connection Management ---

    private suspend fun <T> withCommandConnection(block: suspend (MpdConnection) -> T): T {
        return commandMutex.withLock {
            var attemptedReconnect = false
            while (true) {
                val hadExisting = commandConnection != null
                val conn = commandConnection ?: MpdConnection.open(
                    config = config,
                    transportFactory = transportFactory,
                    connectTimeout = connectTimeout,
                    readTimeout = commandReadTimeout,
                    ioDispatcher = ioDispatcher,
                ).also { commandConnection = it }

                try {
                    return@withLock block(conn)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: MpdCommandException) {
                    // Valid server-side ACK: the connection is healthy, never retry.
                    throw e
                } catch (e: Throwable) {
                    // Close the dead/broken socket. Retry once if we were reusing a cached socket
                    // (e.g. MPD's default 60s connection_timeout dropped it between commands).
                    conn.close()
                    commandConnection = null
                    val isConnectionFailure = e is MpdConnectionException || e is IOException
                    if (hadExisting && !attemptedReconnect && isConnectionFailure) {
                        attemptedReconnect = true
                        onLog?.invoke("MPD command connection dropped (${e.message}); reconnecting once")
                        continue
                    }
                    throw e
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        }
    }

    override fun close() {
        commandConnection?.close()
        commandConnection = null
    }
}
