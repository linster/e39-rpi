package ca.stefanm.ibus.gui.apps.music.repo

import ca.stefanm.mpd.MpdAlbumArt
import ca.stefanm.mpd.MpdDirectoryEntry
import ca.stefanm.mpd.MpdPlayState
import ca.stefanm.mpd.MpdPlaylistSummary
import ca.stefanm.mpd.MpdResponse
import ca.stefanm.mpd.MpdSingleMode
import ca.stefanm.mpd.MpdSong
import kotlinx.coroutines.flow.StateFlow

sealed interface MpdConnectionState {
    data object Connecting : MpdConnectionState
    data class Connected(val serverVersion: String) : MpdConnectionState
    data class Disconnected(val reason: String) : MpdConnectionState
}

/**
 * Combined playback state and currently loaded track metadata exposed to HMI screens and services.
 */
data class MpdPlaybackState(
    val playState: MpdPlayState = MpdPlayState.STOP,
    val currentSong: MpdSong? = null,
    val elapsedSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val volume: Int? = null,
    val repeat: Boolean = false,
    val random: Boolean = false,
    val single: MpdSingleMode = MpdSingleMode.OFF,
    val consume: Boolean = false,
    val playlistVersion: Int = 0,
    val playlistLength: Int = 0,
    val updatingDb: Boolean = false,
    val error: String? = null,
) {
    val isPlaying: Boolean get() = playState == MpdPlayState.PLAY
    val hasActiveTrack: Boolean get() = currentSong != null && playState != MpdPlayState.STOP
}

/**
 * Application-scoped facade over MPD (implemented by [RemoteMpdRepository] and [FakeMpdRepository]).
 *
 * State flows update reactively via MPD `idle` push notifications (with local 1s elapsed-time
 * interpolation while playing). Command methods return [Result] so UI callers never crash on
 * transient network or MPD errors.
 */
interface MpdRepository {
    val connectionState: StateFlow<MpdConnectionState>
    val playbackState: StateFlow<MpdPlaybackState>
    val queue: StateFlow<List<MpdSong>>

    // --- Playback ---
    suspend fun play(pos: Int? = null): Result<Unit>
    suspend fun playId(id: Int): Result<Unit>
    suspend fun pause(paused: Boolean? = null): Result<Unit>
    suspend fun togglePlayPause(): Result<Unit>
    suspend fun stop(): Result<Unit>
    suspend fun next(): Result<Unit>
    suspend fun previous(): Result<Unit>
    suspend fun seekCur(seconds: Double): Result<Unit>
    suspend fun setVolume(volume: Int): Result<Unit>
    suspend fun adjustVolume(delta: Int): Result<Unit>
    suspend fun toggleRepeat(): Result<Unit>
    suspend fun toggleRandom(): Result<Unit>
    suspend fun cycleSingle(): Result<Unit>
    suspend fun toggleConsume(): Result<Unit>

    // --- Queue ---
    suspend fun add(uri: String): Result<Unit>
    suspend fun addAll(uris: List<String>): Result<Unit>
    suspend fun replaceQueueAndPlay(uris: List<String>, startPos: Int = 0): Result<Unit>
    suspend fun clearQueue(): Result<Unit>
    suspend fun removeFromQueue(songId: Int): Result<Unit>
    suspend fun loadPlaylist(name: String): Result<Unit>

    // --- Stored Playlists ---
    suspend fun listPlaylists(): Result<List<MpdPlaylistSummary>>
    suspend fun listPlaylistSongs(name: String): Result<List<MpdSong>>
    suspend fun savePlaylist(name: String): Result<Unit>
    suspend fun playlistAddAll(name: String, uris: List<String>): Result<Unit>
    suspend fun replacePlaylist(name: String, uris: List<String>): Result<Unit>
    suspend fun removePlaylist(name: String): Result<Unit>

    // --- Library ---
    suspend fun listArtists(): Result<List<String>>
    suspend fun listAlbums(artist: String? = null): Result<List<String>>
    suspend fun findSongs(artist: String? = null, album: String? = null): Result<List<MpdSong>>
    suspend fun searchSongs(
        artist: String? = null,
        album: String? = null,
        title: String? = null,
        any: String? = null,
    ): Result<List<MpdSong>>
    suspend fun listDirectory(path: String = ""): Result<List<MpdDirectoryEntry>>
    suspend fun listAllSongs(path: String = ""): Result<List<MpdSong>>
    suspend fun updateDatabase(path: String? = null): Result<Int>

    // --- Artwork & Diagnostics ---
    suspend fun getAlbumArt(uri: String): Result<MpdAlbumArt?>
    suspend fun refresh(): Result<Unit>
    suspend fun rawCommand(name: String, vararg args: String): Result<MpdResponse>
}
