package ca.stefanm.mpd

/**
 * A typed MPD command paired with its response parser.
 * Shared across single commands, [MpdCommandListBuilder], and [MpdCommandListOkBuilder].
 */
data class MpdRequest<T>(
    val command: MpdCommand,
    val parse: (MpdResponse) -> T,
)

/**
 * Handle for one command's parsed result inside [MpdClient.commandListOk].
 * Resolved once the surrounding `commandListOk` block finishes executing.
 */
class MpdResult<T> internal constructor(
    private val parse: (MpdResponse) -> T,
) {
    private var resolved = false
    private var value: Any? = null

    internal fun resolve(response: MpdResponse) {
        value = parse(response)
        resolved = true
    }

    @Suppress("UNCHECKED_CAST")
    fun get(): T {
        check(resolved) { "MpdResult cannot be read before commandListOk finishes executing" }
        return value as T
    }
}

/**
 * Typed factories for MPD commands and response parsers.
 */
object MpdRequests {

    private val unitParser: (MpdResponse) -> Unit = { Unit }

    // --- Status & Playback ---

    fun status(): MpdRequest<MpdStatus> =
        MpdRequest(MpdCommand("status"), MpdParsers::parseStatus)

    fun currentSong(): MpdRequest<MpdSong?> =
        MpdRequest(MpdCommand("currentsong"), MpdParsers::parseSingleSong)

    fun play(pos: Int? = null): MpdRequest<Unit> =
        MpdRequest(
            if (pos != null) MpdCommand("play", pos.toString()) else MpdCommand("play"),
            unitParser,
        )

    fun playId(id: Int): MpdRequest<Unit> =
        MpdRequest(MpdCommand("playid", id.toString()), unitParser)

    fun pause(paused: Boolean? = null): MpdRequest<Unit> =
        MpdRequest(
            if (paused != null) MpdCommand("pause", if (paused) "1" else "0") else MpdCommand("pause"),
            unitParser,
        )

    fun stop(): MpdRequest<Unit> =
        MpdRequest(MpdCommand("stop"), unitParser)

    fun next(): MpdRequest<Unit> =
        MpdRequest(MpdCommand("next"), unitParser)

    fun previous(): MpdRequest<Unit> =
        MpdRequest(MpdCommand("previous"), unitParser)

    fun seekCur(seconds: Double): MpdRequest<Unit> =
        MpdRequest(MpdCommand("seekcur", seconds.toString()), unitParser)

    fun setVolume(volume: Int): MpdRequest<Unit> {
        require(volume in 0..100) { "MPD volume must be in 0..100, got $volume" }
        return MpdRequest(MpdCommand("setvol", volume.toString()), unitParser)
    }

    fun setRepeat(enabled: Boolean): MpdRequest<Unit> =
        MpdRequest(MpdCommand("repeat", if (enabled) "1" else "0"), unitParser)

    fun setRandom(enabled: Boolean): MpdRequest<Unit> =
        MpdRequest(MpdCommand("random", if (enabled) "1" else "0"), unitParser)

    fun setSingle(mode: MpdSingleMode): MpdRequest<Unit> =
        MpdRequest(MpdCommand("single", mode.wireValue), unitParser)

    fun setConsume(enabled: Boolean): MpdRequest<Unit> =
        MpdRequest(MpdCommand("consume", if (enabled) "1" else "0"), unitParser)

    // --- Queue ---

    fun queue(): MpdRequest<List<MpdSong>> =
        MpdRequest(MpdCommand("playlistinfo")) { MpdParsers.parseSongs(it.fields) }

    fun add(uri: String): MpdRequest<Unit> =
        MpdRequest(MpdCommand("add", uri), unitParser)

    fun addId(uri: String, pos: Int? = null): MpdRequest<Int> =
        MpdRequest(
            if (pos != null) MpdCommand("addid", uri, pos.toString()) else MpdCommand("addid", uri),
            MpdParsers::parseAddedId,
        )

    fun clear(): MpdRequest<Unit> =
        MpdRequest(MpdCommand("clear"), unitParser)

    fun deleteId(id: Int): MpdRequest<Unit> =
        MpdRequest(MpdCommand("deleteid", id.toString()), unitParser)

    fun moveId(id: Int, toPos: Int): MpdRequest<Unit> =
        MpdRequest(MpdCommand("moveid", id.toString(), toPos.toString()), unitParser)

    fun loadPlaylist(name: String): MpdRequest<Unit> =
        MpdRequest(MpdCommand("load", name), unitParser)

    // --- Stored Playlists ---

    fun listPlaylists(): MpdRequest<List<MpdPlaylistSummary>> =
        MpdRequest(MpdCommand("listplaylists"), MpdParsers::parsePlaylists)

    fun listPlaylistInfo(name: String): MpdRequest<List<MpdSong>> =
        MpdRequest(MpdCommand("listplaylistinfo", name)) { MpdParsers.parseSongs(it.fields) }

    fun savePlaylist(name: String): MpdRequest<Unit> =
        MpdRequest(MpdCommand("save", name), unitParser)

    fun playlistAdd(name: String, uri: String): MpdRequest<Unit> =
        MpdRequest(MpdCommand("playlistadd", name, uri), unitParser)

    fun playlistClear(name: String): MpdRequest<Unit> =
        MpdRequest(MpdCommand("playlistclear", name), unitParser)

    fun playlistDelete(name: String, pos: Int): MpdRequest<Unit> =
        MpdRequest(MpdCommand("playlistdelete", name, pos.toString()), unitParser)

    fun removePlaylist(name: String): MpdRequest<Unit> =
        MpdRequest(MpdCommand("rm", name), unitParser)

    fun renamePlaylist(oldName: String, newName: String): MpdRequest<Unit> =
        MpdRequest(MpdCommand("rename", oldName, newName), unitParser)

    // --- Music Library ---

    fun listArtists(): MpdRequest<List<String>> =
        MpdRequest(MpdCommand("list", "artist")) { MpdParsers.parseTagValues(it, "Artist") }

    fun listAlbums(artist: String? = null): MpdRequest<List<String>> {
        val args = if (artist != null) listOf("album", "artist", artist) else listOf("album")
        return MpdRequest(MpdCommand("list", args)) { MpdParsers.parseTagValues(it, "Album") }
    }

    fun findSongs(artist: String? = null, album: String? = null): MpdRequest<List<MpdSong>> {
        val args = buildList {
            if (artist != null) {
                add("artist")
                add(artist)
            }
            if (album != null) {
                add("album")
                add(album)
            }
        }
        require(args.isNotEmpty()) { "findSongs requires at least an artist or album filter" }
        return MpdRequest(MpdCommand("find", args)) { MpdParsers.parseSongs(it.fields) }
    }

    /**
     * Case-insensitive substring search in MPD's database (`search <tag> <needle> ...`).
     * Works across all MPD versions (0.12+, including 0.23.x without PCRE2).
     */
    fun searchSongs(
        artist: String? = null,
        album: String? = null,
        title: String? = null,
        any: String? = null,
    ): MpdRequest<List<MpdSong>> {
        val args = buildList {
            if (!artist.isNullOrBlank()) {
                add("artist")
                add(artist.trim())
            }
            if (!album.isNullOrBlank()) {
                add("album")
                add(album.trim())
            }
            if (!title.isNullOrBlank()) {
                add("title")
                add(title.trim())
            }
            if (!any.isNullOrBlank()) {
                add("any")
                add(any.trim())
            }
        }
        require(args.isNotEmpty()) { "searchSongs requires at least one non-blank filter" }
        return MpdRequest(MpdCommand("search", args)) { MpdParsers.parseSongs(it.fields) }
    }

    fun listDirectory(path: String = ""): MpdRequest<List<MpdDirectoryEntry>> =
        MpdRequest(
            if (path.isEmpty()) MpdCommand("lsinfo") else MpdCommand("lsinfo", path),
            MpdParsers::parseDirectoryEntries,
        )

    fun listAllSongs(path: String = ""): MpdRequest<List<MpdSong>> =
        MpdRequest(
            if (path.isEmpty()) MpdCommand("listallinfo") else MpdCommand("listallinfo", path),
        ) { MpdParsers.parseSongs(it.fields) }

    fun update(path: String? = null): MpdRequest<Int> =
        MpdRequest(
            if (path != null) MpdCommand("update", path) else MpdCommand("update"),
            MpdParsers::parseUpdateJobId,
        )

    // --- Connection & Escape Hatch ---

    fun ping(): MpdRequest<Unit> =
        MpdRequest(MpdCommand("ping"), unitParser)

    fun raw(name: String, vararg args: String): MpdRequest<MpdResponse> =
        MpdRequest(MpdCommand(name, args.toList())) { it }
}

/**
 * DSL builder for `command_list_begin` ... `command_list_end` (atomic fire-and-forget batch).
 */
class MpdCommandListBuilder internal constructor() {
    internal val commands = mutableListOf<MpdCommand>()

    private fun enqueue(request: MpdRequest<*>) {
        commands.add(request.command)
    }

    fun play(pos: Int? = null) = enqueue(MpdRequests.play(pos))
    fun playId(id: Int) = enqueue(MpdRequests.playId(id))
    fun pause(paused: Boolean? = null) = enqueue(MpdRequests.pause(paused))
    fun stop() = enqueue(MpdRequests.stop())
    fun next() = enqueue(MpdRequests.next())
    fun previous() = enqueue(MpdRequests.previous())
    fun seekCur(seconds: Double) = enqueue(MpdRequests.seekCur(seconds))
    fun setVolume(volume: Int) = enqueue(MpdRequests.setVolume(volume))
    fun setRepeat(enabled: Boolean) = enqueue(MpdRequests.setRepeat(enabled))
    fun setRandom(enabled: Boolean) = enqueue(MpdRequests.setRandom(enabled))
    fun setSingle(mode: MpdSingleMode) = enqueue(MpdRequests.setSingle(mode))
    fun setConsume(enabled: Boolean) = enqueue(MpdRequests.setConsume(enabled))

    fun add(uri: String) = enqueue(MpdRequests.add(uri))
    fun addId(uri: String, pos: Int? = null) = enqueue(MpdRequests.addId(uri, pos))
    fun clear() = enqueue(MpdRequests.clear())
    fun deleteId(id: Int) = enqueue(MpdRequests.deleteId(id))
    fun moveId(id: Int, toPos: Int) = enqueue(MpdRequests.moveId(id, toPos))
    fun loadPlaylist(name: String) = enqueue(MpdRequests.loadPlaylist(name))

    fun savePlaylist(name: String) = enqueue(MpdRequests.savePlaylist(name))
    fun playlistAdd(name: String, uri: String) = enqueue(MpdRequests.playlistAdd(name, uri))
    fun playlistClear(name: String) = enqueue(MpdRequests.playlistClear(name))
    fun playlistDelete(name: String, pos: Int) = enqueue(MpdRequests.playlistDelete(name, pos))
    fun removePlaylist(name: String) = enqueue(MpdRequests.removePlaylist(name))
    fun renamePlaylist(oldName: String, newName: String) = enqueue(MpdRequests.renamePlaylist(oldName, newName))

    fun update(path: String? = null) = enqueue(MpdRequests.update(path))
    fun ping() = enqueue(MpdRequests.ping())
    fun raw(name: String, vararg args: String) = enqueue(MpdRequests.raw(name, *args))
}

/**
 * DSL builder for `command_list_ok_begin` ... `command_list_end` (per-command typed [MpdResult]s).
 */
class MpdCommandListOkBuilder internal constructor() {
    internal val entries = mutableListOf<Pair<MpdCommand, MpdResult<*>>>()

    fun <T> enqueue(request: MpdRequest<T>): MpdResult<T> {
        val result = MpdResult(request.parse)
        entries.add(request.command to result)
        return result
    }

    fun status(): MpdResult<MpdStatus> = enqueue(MpdRequests.status())
    fun currentSong(): MpdResult<MpdSong?> = enqueue(MpdRequests.currentSong())
    fun play(pos: Int? = null): MpdResult<Unit> = enqueue(MpdRequests.play(pos))
    fun playId(id: Int): MpdResult<Unit> = enqueue(MpdRequests.playId(id))
    fun pause(paused: Boolean? = null): MpdResult<Unit> = enqueue(MpdRequests.pause(paused))
    fun stop(): MpdResult<Unit> = enqueue(MpdRequests.stop())
    fun next(): MpdResult<Unit> = enqueue(MpdRequests.next())
    fun previous(): MpdResult<Unit> = enqueue(MpdRequests.previous())
    fun seekCur(seconds: Double): MpdResult<Unit> = enqueue(MpdRequests.seekCur(seconds))
    fun setVolume(volume: Int): MpdResult<Unit> = enqueue(MpdRequests.setVolume(volume))
    fun setRepeat(enabled: Boolean): MpdResult<Unit> = enqueue(MpdRequests.setRepeat(enabled))
    fun setRandom(enabled: Boolean): MpdResult<Unit> = enqueue(MpdRequests.setRandom(enabled))
    fun setSingle(mode: MpdSingleMode): MpdResult<Unit> = enqueue(MpdRequests.setSingle(mode))
    fun setConsume(enabled: Boolean): MpdResult<Unit> = enqueue(MpdRequests.setConsume(enabled))

    fun queue(): MpdResult<List<MpdSong>> = enqueue(MpdRequests.queue())
    fun add(uri: String): MpdResult<Unit> = enqueue(MpdRequests.add(uri))
    fun addId(uri: String, pos: Int? = null): MpdResult<Int> = enqueue(MpdRequests.addId(uri, pos))
    fun clear(): MpdResult<Unit> = enqueue(MpdRequests.clear())
    fun deleteId(id: Int): MpdResult<Unit> = enqueue(MpdRequests.deleteId(id))
    fun moveId(id: Int, toPos: Int): MpdResult<Unit> = enqueue(MpdRequests.moveId(id, toPos))
    fun loadPlaylist(name: String): MpdResult<Unit> = enqueue(MpdRequests.loadPlaylist(name))

    fun listPlaylists(): MpdResult<List<MpdPlaylistSummary>> = enqueue(MpdRequests.listPlaylists())
    fun listPlaylistInfo(name: String): MpdResult<List<MpdSong>> = enqueue(MpdRequests.listPlaylistInfo(name))
    fun savePlaylist(name: String): MpdResult<Unit> = enqueue(MpdRequests.savePlaylist(name))
    fun playlistAdd(name: String, uri: String): MpdResult<Unit> = enqueue(MpdRequests.playlistAdd(name, uri))
    fun playlistClear(name: String): MpdResult<Unit> = enqueue(MpdRequests.playlistClear(name))
    fun playlistDelete(name: String, pos: Int): MpdResult<Unit> = enqueue(MpdRequests.playlistDelete(name, pos))
    fun removePlaylist(name: String): MpdResult<Unit> = enqueue(MpdRequests.removePlaylist(name))
    fun renamePlaylist(oldName: String, newName: String): MpdResult<Unit> = enqueue(MpdRequests.renamePlaylist(oldName, newName))

    fun listArtists(): MpdResult<List<String>> = enqueue(MpdRequests.listArtists())
    fun listAlbums(artist: String? = null): MpdResult<List<String>> = enqueue(MpdRequests.listAlbums(artist))
    fun findSongs(artist: String? = null, album: String? = null): MpdResult<List<MpdSong>> =
        enqueue(MpdRequests.findSongs(artist, album))
    fun searchSongs(
        artist: String? = null,
        album: String? = null,
        title: String? = null,
        any: String? = null,
    ): MpdResult<List<MpdSong>> =
        enqueue(MpdRequests.searchSongs(artist, album, title, any))
    fun listDirectory(path: String = ""): MpdResult<List<MpdDirectoryEntry>> = enqueue(MpdRequests.listDirectory(path))
    fun listAllSongs(path: String = ""): MpdResult<List<MpdSong>> = enqueue(MpdRequests.listAllSongs(path))
    fun update(path: String? = null): MpdResult<Int> = enqueue(MpdRequests.update(path))

    fun ping(): MpdResult<Unit> = enqueue(MpdRequests.ping())
    fun raw(name: String, vararg args: String): MpdResult<MpdResponse> = enqueue(MpdRequests.raw(name, *args))
}
