package ca.stefanm.ibus.gui.apps.music.repo

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdAlbumArt
import ca.stefanm.mpd.MpdClient
import ca.stefanm.mpd.MpdConnectionConfig
import ca.stefanm.mpd.MpdDirectoryEntry
import ca.stefanm.mpd.MpdIdleEvent
import ca.stefanm.mpd.MpdPlayState
import ca.stefanm.mpd.MpdPlaylistSummary
import ca.stefanm.mpd.MpdResponse
import ca.stefanm.mpd.MpdSingleMode
import ca.stefanm.mpd.MpdSong
import ca.stefanm.mpd.MpdStatus
import ca.stefanm.mpd.MpdSubsystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.Closeable
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Live [MpdRepository] backed by [MpdClient].
 *
 * Watches [MpdSettingsRepository.settings], automatically reconnecting whenever the host, port,
 * or password changes. Uses MPD's `idle` push stream to refresh status/queue in a single
 * `commandListOk` round trip, and interpolates elapsed playback time locally every second while
 * playing without polling the network.
 */
@ApplicationScope
class RemoteMpdRepository internal constructor(
    private val settings: StateFlow<MpdSettings>,
    private val logger: Logger,
    private val clientFactory: (MpdConnectionConfig) -> MpdClient,
    private val scope: CoroutineScope,
    private val tickInterval: Duration = 1.seconds,
) : MpdRepository, Closeable {

    @Inject constructor(
        settingsRepository: MpdSettingsRepository,
        logger: Logger,
    ) : this(
        settings = settingsRepository.settings,
        logger = logger,
        clientFactory = { cfg ->
            MpdClient(
                config = cfg,
                onLog = { msg -> logger.d(TAG, msg) },
            )
        },
        // Use Dispatchers.Default for flow coordination (collectLatest) so MpdClient's
        // Dispatchers.IO blocking reads always suspend and switch threads cleanly.
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    companion object {
        const val TAG = "RemoteMpdRepository"
        private const val MAX_ART_CACHE_ENTRIES = 24
    }

    private val _connectionState = MutableStateFlow<MpdConnectionState>(MpdConnectionState.Connecting)
    override val connectionState: StateFlow<MpdConnectionState> = _connectionState.asStateFlow()

    private val _playbackState = MutableStateFlow(MpdPlaybackState())
    override val playbackState: StateFlow<MpdPlaybackState> = _playbackState.asStateFlow()

    private val _queue = MutableStateFlow<List<MpdSong>>(emptyList())
    override val queue: StateFlow<List<MpdSong>> = _queue.asStateFlow()

    @Volatile
    private var activeClient: MpdClient? = null

    private data class CachedArt(val art: MpdAlbumArt?)

    private val artCacheLock = Any()
    private val artCache = object : LinkedHashMap<String, CachedArt>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedArt>?): Boolean =
            size > MAX_ART_CACHE_ENTRIES
    }

    init {
        startConnectionWatcher()
        startElapsedTicker()
    }

    private fun startConnectionWatcher() {
        scope.launch {
            settings.collectLatest { currentSettings ->
                clearArtCache()
                _connectionState.value = MpdConnectionState.Connecting
                val client = clientFactory(currentSettings.toConnectionConfig())
                activeClient = client
                try {
                    client.idleEvents().collect { event ->
                        when (event) {
                            is MpdIdleEvent.Connected -> {
                                logger.i(TAG, "Connected to MPD ${event.serverVersion} at ${currentSettings.target}")
                                _connectionState.value = MpdConnectionState.Connected(event.serverVersion)
                                refreshFrom(client, includeQueue = true)
                            }
                            is MpdIdleEvent.Changed -> {
                                if (MpdSubsystem.DATABASE in event.subsystems || MpdSubsystem.UPDATE in event.subsystems) {
                                    clearArtCache()
                                }
                                val needQueue = MpdSubsystem.PLAYLIST in event.subsystems
                                refreshFrom(client, includeQueue = needQueue)
                            }
                            is MpdIdleEvent.Disconnected -> {
                                _connectionState.value = MpdConnectionState.Disconnected(event.reason)
                            }
                        }
                    }
                } finally {
                    if (activeClient === client) {
                        activeClient = null
                    }
                    client.close()
                }
            }
        }
    }

    private fun startElapsedTicker() {
        scope.launch {
            playbackState
                .map { it.playState == MpdPlayState.PLAY }
                .distinctUntilChanged()
                .collectLatest { isPlaying ->
                    if (!isPlaying) return@collectLatest
                    val stepSeconds = tickInterval.inWholeMilliseconds / 1000.0
                    while (true) {
                        delay(tickInterval)
                        _playbackState.update { current ->
                            if (current.playState != MpdPlayState.PLAY) {
                                current
                            } else {
                                val next = current.elapsedSeconds + stepSeconds
                                val clamped = if (current.durationSeconds > 0.0) {
                                    next.coerceAtMost(current.durationSeconds)
                                } else {
                                    next
                                }
                                current.copy(elapsedSeconds = clamped)
                            }
                        }
                    }
                }
        }
    }

    private suspend fun refreshFrom(client: MpdClient, includeQueue: Boolean): Result<Unit> = runCatchingMpd("refresh") {
        val prevPlaylistVersion = _playbackState.value.playlistVersion
        if (includeQueue) {
            val snapshot = client.commandListOk {
                object {
                    val status = status()
                    val current = currentSong()
                    val queue = queue()
                }
            }
            applyPlaybackSnapshot(snapshot.status.get(), snapshot.current.get())
            _queue.value = snapshot.queue.get()
        } else {
            val snapshot = client.commandListOk {
                object {
                    val status = status()
                    val current = currentSong()
                }
            }
            val status = snapshot.status.get()
            applyPlaybackSnapshot(status, snapshot.current.get())
            if (status.playlistVersion != prevPlaylistVersion) {
                _queue.value = client.queue()
            }
        }
    }

    private fun applyPlaybackSnapshot(status: MpdStatus, currentSong: MpdSong?) {
        val duration = when {
            status.durationSeconds > 0.0 -> status.durationSeconds
            currentSong?.durationSeconds != null -> currentSong.durationSeconds!!
            else -> 0.0
        }
        _playbackState.value = MpdPlaybackState(
            playState = status.state,
            currentSong = currentSong,
            elapsedSeconds = status.elapsedSeconds,
            durationSeconds = duration,
            volume = status.volume,
            repeat = status.repeat,
            random = status.random,
            single = status.single,
            consume = status.consume,
            playlistVersion = status.playlistVersion,
            playlistLength = status.playlistLength,
            updatingDb = status.updatingDb != null,
            error = status.error,
        )
    }

    private fun clearArtCache() {
        synchronized(artCacheLock) { artCache.clear() }
    }

    private suspend fun <T> withClient(opName: String, block: suspend (MpdClient) -> T): Result<T> {
        val client = activeClient
            ?: return Result.failure(IllegalStateException("MPD client is not initialized yet"))
        return runCatchingMpd(opName) { block(client) }
    }

    private suspend fun <T> runCatchingMpd(opName: String, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        logger.w(TAG, "MPD '$opName' failed: ${e.message}")
        Result.failure(e)
    }

    // --- Playback ---

    override suspend fun play(pos: Int?): Result<Unit> = withClient("play") { it.play(pos) }
    override suspend fun playId(id: Int): Result<Unit> = withClient("playId") { it.playId(id) }
    override suspend fun pause(paused: Boolean?): Result<Unit> = withClient("pause") { it.pause(paused) }

    override suspend fun togglePlayPause(): Result<Unit> = when (_playbackState.value.playState) {
        MpdPlayState.PLAY -> pause(true)
        MpdPlayState.PAUSE -> pause(false)
        MpdPlayState.STOP -> play()
    }

    override suspend fun stop(): Result<Unit> = withClient("stop") { it.stop() }
    override suspend fun next(): Result<Unit> = withClient("next") { it.next() }
    override suspend fun previous(): Result<Unit> = withClient("previous") { it.previous() }
    override suspend fun seekCur(seconds: Double): Result<Unit> = withClient("seekCur") { it.seekCur(seconds) }

    override suspend fun setVolume(volume: Int): Result<Unit> =
        withClient("setVolume") { it.setVolume(volume.coerceIn(0, 100)) }

    override suspend fun adjustVolume(delta: Int): Result<Unit> {
        val current = _playbackState.value.volume ?: 50
        return setVolume((current + delta).coerceIn(0, 100))
    }

    override suspend fun toggleRepeat(): Result<Unit> =
        withClient("toggleRepeat") { it.setRepeat(!_playbackState.value.repeat) }

    override suspend fun toggleRandom(): Result<Unit> =
        withClient("toggleRandom") { it.setRandom(!_playbackState.value.random) }

    override suspend fun cycleSingle(): Result<Unit> {
        val nextMode = when (_playbackState.value.single) {
            MpdSingleMode.OFF -> MpdSingleMode.ON
            MpdSingleMode.ON -> MpdSingleMode.ONESHOT
            MpdSingleMode.ONESHOT -> MpdSingleMode.OFF
        }
        return withClient("cycleSingle") { it.setSingle(nextMode) }
    }

    override suspend fun toggleConsume(): Result<Unit> =
        withClient("toggleConsume") { it.setConsume(!_playbackState.value.consume) }

    // --- Queue ---

    override suspend fun add(uri: String): Result<Unit> = withClient("add") { it.add(uri) }
    override suspend fun addAll(uris: List<String>): Result<Unit> = withClient("addAll") { it.addAll(uris) }
    override suspend fun replaceQueueAndPlay(uris: List<String>, startPos: Int): Result<Unit> =
        withClient("replaceQueueAndPlay") { it.replaceQueueAndPlay(uris, startPos) }
    override suspend fun clearQueue(): Result<Unit> = withClient("clearQueue") { it.clear() }
    override suspend fun removeFromQueue(songId: Int): Result<Unit> = withClient("removeFromQueue") { it.deleteId(songId) }
    override suspend fun loadPlaylist(name: String): Result<Unit> = withClient("loadPlaylist") { it.loadPlaylist(name) }

    // --- Stored Playlists ---

    override suspend fun listPlaylists(): Result<List<MpdPlaylistSummary>> = withClient("listPlaylists") { it.listPlaylists() }
    override suspend fun listPlaylistSongs(name: String): Result<List<MpdSong>> = withClient("listPlaylistSongs") { it.listPlaylistInfo(name) }
    override suspend fun savePlaylist(name: String): Result<Unit> = withClient("savePlaylist") { it.savePlaylist(name) }
    override suspend fun playlistAddAll(name: String, uris: List<String>): Result<Unit> =
        withClient("playlistAddAll") { it.playlistAddAll(name, uris) }
    override suspend fun replacePlaylist(name: String, uris: List<String>): Result<Unit> =
        withClient("replacePlaylist") { it.replacePlaylist(name, uris) }
    override suspend fun removePlaylist(name: String): Result<Unit> = withClient("removePlaylist") { it.removePlaylist(name) }

    // --- Library ---

    override suspend fun listArtists(): Result<List<String>> = withClient("listArtists") { it.listArtists() }
    override suspend fun listAlbums(artist: String?): Result<List<String>> = withClient("listAlbums") { it.listAlbums(artist) }
    override suspend fun findSongs(artist: String?, album: String?): Result<List<MpdSong>> =
        withClient("findSongs") { it.findSongs(artist, album) }
    override suspend fun searchSongs(
        artist: String?,
        album: String?,
        title: String?,
        any: String?,
    ): Result<List<MpdSong>> =
        withClient("searchSongs") { it.searchSongs(artist, album, title, any) }
    override suspend fun listDirectory(path: String): Result<List<MpdDirectoryEntry>> =
        withClient("listDirectory") { it.listDirectory(path) }
    override suspend fun listAllSongs(path: String): Result<List<MpdSong>> =
        withClient("listAllSongs") { it.listAllSongs(path) }
    override suspend fun updateDatabase(path: String?): Result<Int> =
        withClient("updateDatabase") { it.update(path) }

    // --- Artwork & Diagnostics ---

    override suspend fun getAlbumArt(uri: String): Result<MpdAlbumArt?> {
        synchronized(artCacheLock) {
            artCache[uri]?.let { return Result.success(it.art) }
        }
        return withClient("getAlbumArt") { client ->
            val art = client.getAlbumArt(uri)
            synchronized(artCacheLock) {
                artCache[uri] = CachedArt(art)
            }
            art
        }
    }

    override suspend fun refresh(): Result<Unit> {
        val client = activeClient
            ?: return Result.failure(IllegalStateException("MPD client is not initialized yet"))
        return refreshFrom(client, includeQueue = true)
    }

    override suspend fun rawCommand(name: String, vararg args: String): Result<MpdResponse> =
        withClient("raw:$name") { it.raw(name, *args) }

    override fun close() {
        scope.cancel()
        activeClient?.close()
        activeClient = null
    }
}
