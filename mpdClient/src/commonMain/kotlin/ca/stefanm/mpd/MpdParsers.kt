package ca.stefanm.mpd

/**
 * Pure parsers converting MPD key-value responses into typed domain models (zero regex).
 */
object MpdParsers {

    fun parseStatus(response: MpdResponse): MpdStatus {
        var state = MpdPlayState.STOP
        var volume: Int? = null
        var repeat = false
        var random = false
        var single = MpdSingleMode.OFF
        var consume = false
        var playlistVersion = 0
        var playlistLength = 0
        var songPos: Int? = null
        var songId: Int? = null
        var nextSongPos: Int? = null
        var nextSongId: Int? = null
        var elapsed: Double? = null
        var duration: Double? = null
        var legacyTime: String? = null
        var bitrate: Int? = null
        var updatingDb: Int? = null
        var error: String? = null

        for ((rawKey, value) in response.fields) {
            when (rawKey.lowercase()) {
                "state" -> state = when (value.lowercase()) {
                    "play" -> MpdPlayState.PLAY
                    "pause" -> MpdPlayState.PAUSE
                    else -> MpdPlayState.STOP
                }
                "volume" -> {
                    val parsed = value.toIntOrNull()
                    volume = if (parsed != null && parsed >= 0) parsed else null
                }
                "repeat" -> repeat = value == "1"
                "random" -> random = value == "1"
                "single" -> single = when (value.lowercase()) {
                    "1" -> MpdSingleMode.ON
                    "oneshot" -> MpdSingleMode.ONESHOT
                    else -> MpdSingleMode.OFF
                }
                "consume" -> consume = value == "1"
                "playlist" -> playlistVersion = value.toIntOrNull() ?: playlistVersion
                "playlistlength" -> playlistLength = value.toIntOrNull() ?: playlistLength
                "song" -> songPos = value.toIntOrNull()
                "songid" -> songId = value.toIntOrNull()
                "nextsong" -> nextSongPos = value.toIntOrNull()
                "nextsongid" -> nextSongId = value.toIntOrNull()
                "elapsed" -> elapsed = value.toDoubleOrNull()
                "duration" -> duration = value.toDoubleOrNull()
                "time" -> legacyTime = value
                "bitrate" -> bitrate = value.toIntOrNull()
                "updating_db" -> updatingDb = value.toIntOrNull()
                "error" -> error = value
            }
        }

        // Fall back to legacy `time: <elapsed>:<total>` if modern fields were omitted.
        if ((elapsed == null || duration == null) && legacyTime != null) {
            val sep = legacyTime.indexOf(':')
            if (sep >= 0) {
                if (elapsed == null) elapsed = legacyTime.substring(0, sep).toDoubleOrNull()
                if (duration == null) duration = legacyTime.substring(sep + 1).toDoubleOrNull()
            }
        }

        return MpdStatus(
            state = state,
            volume = volume,
            repeat = repeat,
            random = random,
            single = single,
            consume = consume,
            playlistVersion = playlistVersion,
            playlistLength = playlistLength,
            songPos = songPos,
            songId = songId,
            nextSongPos = nextSongPos,
            nextSongId = nextSongId,
            elapsedSeconds = elapsed ?: 0.0,
            durationSeconds = duration ?: 0.0,
            bitrate = bitrate,
            updatingDb = updatingDb,
            error = error,
        )
    }

    fun parseSingleSong(response: MpdResponse): MpdSong? = parseSongs(response.fields).firstOrNull()

    fun parseSongs(fields: List<Pair<String, String>>): List<MpdSong> {
        val songs = mutableListOf<MpdSong>()
        var builder: SongBuilder? = null
        for ((key, value) in fields) {
            if (key.equals("file", ignoreCase = true)) {
                builder?.let { songs.add(it.build()) }
                builder = SongBuilder(value)
            } else {
                builder?.applyField(key, value)
            }
        }
        builder?.let { songs.add(it.build()) }
        return songs
    }

    fun parseDirectoryEntries(response: MpdResponse): List<MpdDirectoryEntry> {
        val entries = mutableListOf<MpdDirectoryEntry>()
        var currentDirPath: String? = null
        var currentDirModified: String? = null
        var currentPlaylistName: String? = null
        var currentPlaylistModified: String? = null
        var currentSong: SongBuilder? = null

        fun flush() {
            currentDirPath?.let { entries.add(MpdDirectoryEntry.Directory(it, currentDirModified)) }
            currentPlaylistName?.let { entries.add(MpdDirectoryEntry.Playlist(it, currentPlaylistModified)) }
            currentSong?.let { entries.add(MpdDirectoryEntry.Song(it.build())) }
            currentDirPath = null
            currentDirModified = null
            currentPlaylistName = null
            currentPlaylistModified = null
            currentSong = null
        }

        for ((key, value) in response.fields) {
            when (key.lowercase()) {
                "directory" -> {
                    flush()
                    currentDirPath = value
                }
                "playlist" -> {
                    flush()
                    currentPlaylistName = value
                }
                "file" -> {
                    flush()
                    currentSong = SongBuilder(value)
                }
                "last-modified" -> when {
                    currentDirPath != null -> currentDirModified = value
                    currentPlaylistName != null -> currentPlaylistModified = value
                    currentSong != null -> currentSong?.applyField(key, value)
                }
                else -> currentSong?.applyField(key, value)
            }
        }
        flush()
        return entries
    }

    fun parsePlaylists(response: MpdResponse): List<MpdPlaylistSummary> {
        val playlists = mutableListOf<MpdPlaylistSummary>()
        var name: String? = null
        var lastModified: String? = null
        for ((key, value) in response.fields) {
            when (key.lowercase()) {
                "playlist" -> {
                    name?.let { playlists.add(MpdPlaylistSummary(it, lastModified)) }
                    name = value
                    lastModified = null
                }
                "last-modified" -> lastModified = value
            }
        }
        name?.let { playlists.add(MpdPlaylistSummary(it, lastModified)) }
        return playlists
    }

    fun parseTagValues(response: MpdResponse, tagName: String): List<String> =
        response.allValues(tagName).filter { it.isNotEmpty() }

    fun parseAddedId(response: MpdResponse): Int =
        response.firstValue("Id")?.toIntOrNull()
            ?: throw MpdProtocolException("Missing integer 'Id' in addid response: ${response.fields}")

    fun parseUpdateJobId(response: MpdResponse): Int =
        response.firstValue("updating_db")?.toIntOrNull()
            ?: throw MpdProtocolException("Missing integer 'updating_db' in update response: ${response.fields}")

    fun parseChangedSubsystems(response: MpdResponse): Set<MpdSubsystem> =
        response.allValues("changed").mapTo(linkedSetOf()) { MpdSubsystem.fromWire(it) }

    private class SongBuilder(private val file: String) {
        private var title: String? = null
        private val artists = mutableListOf<String>()
        private var albumArtist: String? = null
        private var album: String? = null
        private var track: String? = null
        private var disc: String? = null
        private var date: String? = null
        private var genre: String? = null
        private var duration: Double? = null
        private var legacyTime: Double? = null
        private var pos: Int? = null
        private var id: Int? = null
        private var lastModified: String? = null

        fun applyField(key: String, value: String) {
            when (key.lowercase()) {
                "title" -> if (title == null) title = value
                "artist" -> if (value.isNotEmpty() && value !in artists) artists.add(value)
                "albumartist" -> if (albumArtist == null) albumArtist = value
                "album" -> if (album == null) album = value
                "track" -> if (track == null) track = value
                "disc" -> if (disc == null) disc = value
                "date" -> if (date == null) date = value
                "genre" -> if (genre == null) genre = value
                "duration" -> duration = value.toDoubleOrNull()
                "time" -> legacyTime = value.toDoubleOrNull()
                "pos" -> pos = value.toIntOrNull()
                "id" -> id = value.toIntOrNull()
                "last-modified" -> lastModified = value
            }
        }

        fun build() = MpdSong(
            file = file,
            title = title,
            artist = artists.takeIf { it.isNotEmpty() }?.joinToString(", "),
            albumArtist = albumArtist,
            album = album,
            track = track,
            disc = disc,
            date = date,
            genre = genre,
            durationSeconds = duration ?: legacyTime,
            pos = pos,
            id = id,
            lastModified = lastModified,
        )
    }
}
