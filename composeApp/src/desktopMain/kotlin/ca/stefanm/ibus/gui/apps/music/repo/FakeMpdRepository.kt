package ca.stefanm.ibus.gui.apps.music.repo

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.mpd.MpdAlbumArt
import ca.stefanm.mpd.MpdDirectoryEntry
import ca.stefanm.mpd.MpdPlayState
import ca.stefanm.mpd.MpdPlaylistSummary
import ca.stefanm.mpd.MpdResponse
import ca.stefanm.mpd.MpdSingleMode
import ca.stefanm.mpd.MpdSong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * In-memory [MpdRepository] with sample tracks, artists, albums, folders, and playlists for
 * offline screen development and automated UI tests (`E39Config.MpdConfig.useFakeData = true`).
 */
@ApplicationScope
class FakeMpdRepository @Inject constructor() : MpdRepository {

    companion object {
        val SAMPLE_LIBRARY: List<MpdSong> = listOf(
            MpdSong(
                file = "USB/Daft Punk/Discovery/01 One More Time.flac",
                title = "One More Time",
                artist = "Daft Punk",
                album = "Discovery",
                track = "1",
                date = "2001",
                genre = "Electronic",
                durationSeconds = 320.0,
            ),
            MpdSong(
                file = "USB/Daft Punk/Discovery/02 Aerodynamic.flac",
                title = "Aerodynamic",
                artist = "Daft Punk",
                album = "Discovery",
                track = "2",
                date = "2001",
                genre = "Electronic",
                durationSeconds = 207.0,
            ),
            MpdSong(
                file = "USB/Daft Punk/Discovery/03 Digital Love.flac",
                title = "Digital Love",
                artist = "Daft Punk",
                album = "Discovery",
                track = "3",
                date = "2001",
                genre = "Electronic",
                durationSeconds = 298.0,
            ),
            MpdSong(
                file = "USB/Daft Punk/Random Access Memories/01 Give Life Back to Music.flac",
                title = "Give Life Back to Music",
                artist = "Daft Punk",
                album = "Random Access Memories",
                track = "1",
                date = "2013",
                genre = "Electronic",
                durationSeconds = 274.0,
            ),
            MpdSong(
                file = "USB/Boards of Canada/Music Has the Right to Children/02 Roygbiv.flac",
                title = "Roygbiv",
                artist = "Boards of Canada",
                album = "Music Has the Right to Children",
                track = "2",
                date = "1998",
                genre = "IDM",
                durationSeconds = 151.0,
            ),
            MpdSong(
                file = "USB/Boards of Canada/Music Has the Right to Children/03 Turquoise Hexagon Sun.flac",
                title = "Turquoise Hexagon Sun",
                artist = "Boards of Canada",
                album = "Music Has the Right to Children",
                track = "3",
                date = "1998",
                genre = "IDM",
                durationSeconds = 309.0,
            ),
            MpdSong(
                file = "USB/Kraftwerk/Autobahn/01 Autobahn.mp3",
                title = "Autobahn",
                artist = "Kraftwerk",
                album = "Autobahn",
                track = "1",
                date = "1974",
                genre = "Electronic",
                durationSeconds = 1363.0,
            ),
            MpdSong(
                file = "USB/Kraftwerk/Trans-Europe Express/01 Europe Endless.mp3",
                title = "Europe Endless",
                artist = "Kraftwerk",
                album = "Trans-Europe Express",
                track = "1",
                date = "1977",
                genre = "Electronic",
                durationSeconds = 580.0,
            ),
        )
    }

    private val lock = Any()
    private var nextSongId = 1
    private var nextUpdateJob = 1
    private var playlistVersion = 1
    private val storedPlaylists = linkedMapOf<String, MutableList<String>>()
    private val libraryByUri = SAMPLE_LIBRARY.associateBy { it.file }

    private val _connectionState = MutableStateFlow<MpdConnectionState>(MpdConnectionState.Connected("0.23.5-fake"))
    override val connectionState: StateFlow<MpdConnectionState> = _connectionState.asStateFlow()

    private val _playbackState = MutableStateFlow(MpdPlaybackState())
    override val playbackState: StateFlow<MpdPlaybackState> = _playbackState.asStateFlow()

    private val _queue = MutableStateFlow<List<MpdSong>>(emptyList())
    override val queue: StateFlow<List<MpdSong>> = _queue.asStateFlow()

    init {
        reset()
    }

    /** Resets queue, playback state, and stored playlists to the initial sample state (for UI tests). */
    fun reset() {
        synchronized(lock) {
            nextSongId = 1
            playlistVersion = 1
            storedPlaylists.clear()
            storedPlaylists["Night Drive"] = mutableListOf(
                SAMPLE_LIBRARY[0].file,
                SAMPLE_LIBRARY[4].file,
                SAMPLE_LIBRARY[6].file,
            )
            storedPlaylists["Daft Punk Mix"] = mutableListOf(
                SAMPLE_LIBRARY[0].file,
                SAMPLE_LIBRARY[1].file,
                SAMPLE_LIBRARY[2].file,
                SAMPLE_LIBRARY[3].file,
            )

            val initialQueue = SAMPLE_LIBRARY.take(4).mapIndexed { pos, song ->
                song.copy(pos = pos, id = nextSongId++)
            }
            _queue.value = initialQueue
            _connectionState.value = MpdConnectionState.Connected("0.23.5-fake")
            _playbackState.value = MpdPlaybackState(
                playState = MpdPlayState.PAUSE,
                currentSong = initialQueue.first(),
                elapsedSeconds = 42.0,
                durationSeconds = initialQueue.first().durationSeconds ?: 0.0,
                volume = 70,
                repeat = false,
                random = false,
                single = MpdSingleMode.OFF,
                consume = false,
                playlistVersion = playlistVersion,
                playlistLength = initialQueue.size,
            )
        }
    }

    /** Test helper to simulate disconnects/reconnects. */
    fun setConnectionState(state: MpdConnectionState) {
        _connectionState.value = state
    }

    private fun reindexQueue(items: List<MpdSong>): List<MpdSong> =
        items.mapIndexed { index, song -> song.copy(pos = index) }

    private fun syncQueueAndCurrent(newQueue: List<MpdSong>, currentPos: Int?, newPlayState: MpdPlayState? = null, resetElapsed: Boolean = false) {
        val indexed = reindexQueue(newQueue)
        playlistVersion++
        _queue.value = indexed
        val prev = _playbackState.value
        val validPos = currentPos?.takeIf { it in indexed.indices }
        val song = validPos?.let { indexed[it] }
        val state = when {
            indexed.isEmpty() -> MpdPlayState.STOP
            newPlayState != null -> newPlayState
            else -> prev.playState
        }
        _playbackState.value = prev.copy(
            playState = state,
            currentSong = song,
            elapsedSeconds = if (resetElapsed || song == null) 0.0 else prev.elapsedSeconds,
            durationSeconds = song?.durationSeconds ?: 0.0,
            playlistVersion = playlistVersion,
            playlistLength = indexed.size,
        )
    }

    private fun songForUri(uri: String): MpdSong =
        libraryByUri[uri] ?: MpdSong(file = uri, durationSeconds = 180.0)

    // --- Playback ---

    override suspend fun play(pos: Int?): Result<Unit> = synchronized(lock) {
        val q = _queue.value
        if (q.isEmpty()) return Result.success(Unit)
        val targetPos = (pos ?: _playbackState.value.currentSong?.pos ?: 0).coerceIn(q.indices)
        val changedTrack = targetPos != _playbackState.value.currentSong?.pos
        syncQueueAndCurrent(q, currentPos = targetPos, newPlayState = MpdPlayState.PLAY, resetElapsed = changedTrack)
        Result.success(Unit)
    }

    override suspend fun playId(id: Int): Result<Unit> = synchronized(lock) {
        val idx = _queue.value.indexOfFirst { it.id == id }
        if (idx < 0) return Result.failure(NoSuchElementException("No song with id $id in queue"))
        syncQueueAndCurrent(_queue.value, currentPos = idx, newPlayState = MpdPlayState.PLAY, resetElapsed = true)
        Result.success(Unit)
    }

    override suspend fun pause(paused: Boolean?): Result<Unit> = synchronized(lock) {
        val cur = _playbackState.value
        if (cur.playState == MpdPlayState.STOP) return Result.success(Unit)
        val nextState = when (paused) {
            true -> MpdPlayState.PAUSE
            false -> MpdPlayState.PLAY
            null -> if (cur.playState == MpdPlayState.PLAY) MpdPlayState.PAUSE else MpdPlayState.PLAY
        }
        _playbackState.value = cur.copy(playState = nextState)
        Result.success(Unit)
    }

    override suspend fun togglePlayPause(): Result<Unit> = when (_playbackState.value.playState) {
        MpdPlayState.PLAY -> pause(true)
        MpdPlayState.PAUSE -> pause(false)
        MpdPlayState.STOP -> play()
    }

    override suspend fun stop(): Result<Unit> = synchronized(lock) {
        _playbackState.value = _playbackState.value.copy(
            playState = MpdPlayState.STOP,
            elapsedSeconds = 0.0,
        )
        Result.success(Unit)
    }

    override suspend fun next(): Result<Unit> = synchronized(lock) {
        val q = _queue.value
        if (q.isEmpty()) return Result.success(Unit)
        val curPos = _playbackState.value.currentSong?.pos ?: -1
        val nextPos = if (curPos + 1 < q.size) curPos + 1 else if (_playbackState.value.repeat) 0 else -1
        if (nextPos < 0) {
            _playbackState.value = _playbackState.value.copy(
                playState = MpdPlayState.STOP,
                elapsedSeconds = 0.0,
            )
            Result.success(Unit)
        } else {
            syncQueueAndCurrent(q, currentPos = nextPos, newPlayState = MpdPlayState.PLAY, resetElapsed = true)
            Result.success(Unit)
        }
    }

    override suspend fun previous(): Result<Unit> = synchronized(lock) {
        val q = _queue.value
        if (q.isEmpty()) return Result.success(Unit)
        val curPos = _playbackState.value.currentSong?.pos ?: 0
        val prevPos = if (curPos > 0) curPos - 1 else if (_playbackState.value.repeat) q.lastIndex else 0
        syncQueueAndCurrent(q, currentPos = prevPos, newPlayState = MpdPlayState.PLAY, resetElapsed = true)
        Result.success(Unit)
    }

    override suspend fun seekCur(seconds: Double): Result<Unit> = synchronized(lock) {
        val cur = _playbackState.value
        val clamped = if (cur.durationSeconds > 0.0) seconds.coerceIn(0.0, cur.durationSeconds) else seconds.coerceAtLeast(0.0)
        _playbackState.value = cur.copy(elapsedSeconds = clamped)
        Result.success(Unit)
    }

    override suspend fun setVolume(volume: Int): Result<Unit> = synchronized(lock) {
        _playbackState.value = _playbackState.value.copy(volume = volume.coerceIn(0, 100))
        Result.success(Unit)
    }

    override suspend fun adjustVolume(delta: Int): Result<Unit> = synchronized(lock) {
        val cur = _playbackState.value.volume ?: 50
        _playbackState.value = _playbackState.value.copy(volume = (cur + delta).coerceIn(0, 100))
        Result.success(Unit)
    }

    override suspend fun toggleRepeat(): Result<Unit> = synchronized(lock) {
        _playbackState.value = _playbackState.value.copy(repeat = !_playbackState.value.repeat)
        Result.success(Unit)
    }

    override suspend fun toggleRandom(): Result<Unit> = synchronized(lock) {
        _playbackState.value = _playbackState.value.copy(random = !_playbackState.value.random)
        Result.success(Unit)
    }

    override suspend fun cycleSingle(): Result<Unit> = synchronized(lock) {
        val next = when (_playbackState.value.single) {
            MpdSingleMode.OFF -> MpdSingleMode.ON
            MpdSingleMode.ON -> MpdSingleMode.ONESHOT
            MpdSingleMode.ONESHOT -> MpdSingleMode.OFF
        }
        _playbackState.value = _playbackState.value.copy(single = next)
        Result.success(Unit)
    }

    override suspend fun toggleConsume(): Result<Unit> = synchronized(lock) {
        _playbackState.value = _playbackState.value.copy(consume = !_playbackState.value.consume)
        Result.success(Unit)
    }

    // --- Queue ---

    override suspend fun add(uri: String): Result<Unit> = addAll(listOf(uri))

    override suspend fun addAll(uris: List<String>): Result<Unit> = synchronized(lock) {
        val additions = uris.map { uri -> songForUri(uri).copy(id = nextSongId++) }
        val newQueue = _queue.value + additions
        syncQueueAndCurrent(newQueue, currentPos = _playbackState.value.currentSong?.pos)
        Result.success(Unit)
    }

    override suspend fun replaceQueueAndPlay(uris: List<String>, startPos: Int): Result<Unit> = synchronized(lock) {
        val newQueue = uris.map { uri -> songForUri(uri).copy(id = nextSongId++) }
        if (newQueue.isEmpty()) {
            syncQueueAndCurrent(emptyList(), currentPos = null, newPlayState = MpdPlayState.STOP, resetElapsed = true)
        } else {
            syncQueueAndCurrent(
                newQueue,
                currentPos = startPos.coerceIn(newQueue.indices),
                newPlayState = MpdPlayState.PLAY,
                resetElapsed = true,
            )
        }
        Result.success(Unit)
    }

    override suspend fun clearQueue(): Result<Unit> = synchronized(lock) {
        syncQueueAndCurrent(emptyList(), currentPos = null, newPlayState = MpdPlayState.STOP, resetElapsed = true)
        Result.success(Unit)
    }

    override suspend fun removeFromQueue(songId: Int): Result<Unit> = synchronized(lock) {
        val currentId = _playbackState.value.currentSong?.id
        val remaining = _queue.value.filterNot { it.id == songId }
        val newPos = if (currentId == songId) {
            null
        } else {
            remaining.indexOfFirst { it.id == currentId }.takeIf { it >= 0 }
        }
        syncQueueAndCurrent(
            remaining,
            currentPos = newPos,
            newPlayState = if (currentId == songId) MpdPlayState.STOP else null,
            resetElapsed = currentId == songId,
        )
        Result.success(Unit)
    }

    override suspend fun loadPlaylist(name: String): Result<Unit> = synchronized(lock) {
        val uris = storedPlaylists[name]
            ?: return Result.failure(NoSuchElementException("No playlist '$name'"))
        val additions = uris.map { uri -> songForUri(uri).copy(id = nextSongId++) }
        syncQueueAndCurrent(_queue.value + additions, currentPos = _playbackState.value.currentSong?.pos)
        Result.success(Unit)
    }

    // --- Stored Playlists ---

    override suspend fun listPlaylists(): Result<List<MpdPlaylistSummary>> = synchronized(lock) {
        Result.success(storedPlaylists.keys.map { MpdPlaylistSummary(it) })
    }

    override suspend fun listPlaylistSongs(name: String): Result<List<MpdSong>> = synchronized(lock) {
        val uris = storedPlaylists[name]
            ?: return Result.failure(NoSuchElementException("No playlist '$name'"))
        Result.success(uris.map(::songForUri))
    }

    override suspend fun savePlaylist(name: String): Result<Unit> = synchronized(lock) {
        storedPlaylists[name] = _queue.value.mapTo(mutableListOf()) { it.file }
        Result.success(Unit)
    }

    override suspend fun playlistAddAll(name: String, uris: List<String>): Result<Unit> = synchronized(lock) {
        storedPlaylists.getOrPut(name) { mutableListOf() }.addAll(uris)
        Result.success(Unit)
    }

    override suspend fun replacePlaylist(name: String, uris: List<String>): Result<Unit> = synchronized(lock) {
        storedPlaylists[name] = uris.toMutableList()
        Result.success(Unit)
    }

    override suspend fun removePlaylist(name: String): Result<Unit> = synchronized(lock) {
        storedPlaylists.remove(name)
        Result.success(Unit)
    }

    // --- Library ---

    override suspend fun listArtists(): Result<List<String>> =
        Result.success(SAMPLE_LIBRARY.mapNotNull { it.artist }.distinct().sorted())

    override suspend fun listAlbums(artist: String?): Result<List<String>> = Result.success(
        SAMPLE_LIBRARY
            .filter { artist == null || it.artist == artist }
            .mapNotNull { it.album }
            .distinct()
            .sorted()
    )

    override suspend fun findSongs(artist: String?, album: String?): Result<List<MpdSong>> = Result.success(
        SAMPLE_LIBRARY.filter {
            (artist == null || it.artist == artist) && (album == null || it.album == album)
        }
    )

    override suspend fun searchSongs(
        artist: String?,
        album: String?,
        title: String?,
        any: String?,
    ): Result<List<MpdSong>> {
        val artistNeedle = artist?.trim()?.takeIf { it.isNotEmpty() }
        val albumNeedle = album?.trim()?.takeIf { it.isNotEmpty() }
        val titleNeedle = title?.trim()?.takeIf { it.isNotEmpty() }
        val anyNeedle = any?.trim()?.takeIf { it.isNotEmpty() }
        if (artistNeedle == null && albumNeedle == null && titleNeedle == null && anyNeedle == null) {
            return Result.failure(IllegalArgumentException("searchSongs requires at least one non-blank filter"))
        }
        return Result.success(
            SAMPLE_LIBRARY.filter { song ->
                (artistNeedle == null || (song.artist?.contains(artistNeedle, ignoreCase = true) == true)) &&
                    (albumNeedle == null || (song.album?.contains(albumNeedle, ignoreCase = true) == true)) &&
                    (titleNeedle == null || (song.title?.contains(titleNeedle, ignoreCase = true) == true)) &&
                    (
                        anyNeedle == null ||
                            song.artist?.contains(anyNeedle, ignoreCase = true) == true ||
                            song.album?.contains(anyNeedle, ignoreCase = true) == true ||
                            song.title?.contains(anyNeedle, ignoreCase = true) == true ||
                            song.file.contains(anyNeedle, ignoreCase = true)
                    )
            }
        )
    }

    override suspend fun listDirectory(path: String): Result<List<MpdDirectoryEntry>> {
        val prefix = if (path.isEmpty()) "" else "${path.trimEnd('/')}/"
        val dirs = linkedSetOf<String>()
        val songs = mutableListOf<MpdSong>()
        for (song in SAMPLE_LIBRARY) {
            if (!song.file.startsWith(prefix)) continue
            val rest = song.file.removePrefix(prefix)
            val slash = rest.indexOf('/')
            if (slash >= 0) {
                dirs.add(prefix + rest.substring(0, slash))
            } else {
                songs.add(song)
            }
        }
        val entries = dirs.sorted().map { MpdDirectoryEntry.Directory(it) } +
            songs.map { MpdDirectoryEntry.Song(it) }
        return Result.success(entries)
    }

    override suspend fun listAllSongs(path: String): Result<List<MpdSong>> {
        if (path.isEmpty()) return Result.success(SAMPLE_LIBRARY)
        val prefix = "${path.trimEnd('/')}/"
        return Result.success(SAMPLE_LIBRARY.filter { it.file == path || it.file.startsWith(prefix) })
    }

    override suspend fun updateDatabase(path: String?): Result<Int> = synchronized(lock) {
        Result.success(nextUpdateJob++)
    }

    // --- Artwork & Diagnostics ---

    override suspend fun getAlbumArt(uri: String): Result<MpdAlbumArt?> = Result.success(null)

    override suspend fun refresh(): Result<Unit> = Result.success(Unit)

    override suspend fun rawCommand(name: String, vararg args: String): Result<MpdResponse> =
        Result.success(MpdResponse(listOf("fake" to "$name ${args.joinToString(" ")}".trim())))
}
