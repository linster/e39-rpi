package ca.stefanm.mpd

/**
 * Connection details for an MPD daemon.
 */
data class MpdConnectionConfig(
    val host: String = "localhost",
    val port: Int = 6600,
    val password: String = "",
)

enum class MpdPlayState {
    PLAY,
    PAUSE,
    STOP,
}

enum class MpdSingleMode(val wireValue: String) {
    OFF("0"),
    ON("1"),
    ONESHOT("oneshot"),
}

enum class MpdSubsystem(val wireName: String) {
    DATABASE("database"),
    UPDATE("update"),
    STORED_PLAYLIST("stored_playlist"),
    PLAYLIST("playlist"),
    PLAYER("player"),
    MIXER("mixer"),
    OUTPUT("output"),
    OPTIONS("options"),
    PARTITION("partition"),
    STICKER("sticker"),
    SUBSCRIPTION("subscription"),
    MESSAGE("message"),
    NEIGHBOR("neighbor"),
    MOUNT("mount"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String): MpdSubsystem = when (value.lowercase()) {
            "database" -> DATABASE
            "update" -> UPDATE
            "stored_playlist" -> STORED_PLAYLIST
            "playlist" -> PLAYLIST
            "player" -> PLAYER
            "mixer" -> MIXER
            "output" -> OUTPUT
            "options" -> OPTIONS
            "partition" -> PARTITION
            "sticker" -> STICKER
            "subscription" -> SUBSCRIPTION
            "message" -> MESSAGE
            "neighbor" -> NEIGHBOR
            "mount" -> MOUNT
            else -> UNKNOWN
        }
    }
}

/**
 * Snapshot returned by MPD's `status` command.
 *
 * [volume] is `0..100` when a mixer is configured, or `null` when MPD reports `-1` / omits it.
 */
data class MpdStatus(
    val state: MpdPlayState = MpdPlayState.STOP,
    val volume: Int? = null,
    val repeat: Boolean = false,
    val random: Boolean = false,
    val single: MpdSingleMode = MpdSingleMode.OFF,
    val consume: Boolean = false,
    val playlistVersion: Int = 0,
    val playlistLength: Int = 0,
    val songPos: Int? = null,
    val songId: Int? = null,
    val nextSongPos: Int? = null,
    val nextSongId: Int? = null,
    val elapsedSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val bitrate: Int? = null,
    val updatingDb: Int? = null,
    val error: String? = null,
)

/**
 * Song entry from `currentsong`, `playlistinfo`, `find`, `lsinfo`, `listallinfo`, or `listplaylistinfo`.
 */
data class MpdSong(
    val file: String,
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val track: String? = null,
    val disc: String? = null,
    val date: String? = null,
    val genre: String? = null,
    val durationSeconds: Double? = null,
    val pos: Int? = null,
    val id: Int? = null,
    val lastModified: String? = null,
) {
    /** Display-friendly title: the tag title if non-blank, otherwise the filename. */
    val displayTitle: String
        get() = title?.takeIf { it.isNotBlank() } ?: file.substringAfterLast('/')
}

/**
 * An entry returned by MPD's `lsinfo`.
 */
sealed interface MpdDirectoryEntry {
    data class Directory(
        val path: String,
        val lastModified: String? = null,
    ) : MpdDirectoryEntry

    data class Song(
        val song: MpdSong,
    ) : MpdDirectoryEntry

    data class Playlist(
        val name: String,
        val lastModified: String? = null,
    ) : MpdDirectoryEntry
}

/**
 * Summary entry returned by `listplaylists`.
 */
data class MpdPlaylistSummary(
    val name: String,
    val lastModified: String? = null,
)

/**
 * Album artwork bytes returned by `readpicture` or `albumart`.
 */
data class MpdAlbumArt(
    val bytes: ByteArray,
    val mimeType: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MpdAlbumArt) return false
        return mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + (mimeType?.hashCode() ?: 0)
        return result
    }
}

/**
 * Events emitted by [MpdClient.idleEvents].
 */
sealed interface MpdIdleEvent {
    data class Connected(val serverVersion: String) : MpdIdleEvent
    data class Changed(val subsystems: Set<MpdSubsystem>) : MpdIdleEvent
    data class Disconnected(val reason: String) : MpdIdleEvent
}

/**
 * MPD ACK error codes (from MPD's `ack.h`).
 */
enum class MpdErrorCode(val code: Int) {
    NOT_LIST(1),
    ARG(2),
    PASSWORD(3),
    PERMISSION(4),
    UNKNOWN(5),
    NO_EXIST(50),
    PLAYLIST_MAX(51),
    SYSTEM(52),
    PLAYLIST_LOAD(53),
    UPDATE_ALREADY(54),
    PLAYER_SYNC(55),
    EXIST(56),
    OTHER(-1);

    companion object {
        fun fromCode(code: Int): MpdErrorCode = entries.firstOrNull { it.code == code } ?: OTHER
    }
}

open class MpdException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

class MpdConnectionException(
    message: String,
    cause: Throwable? = null,
) : MpdException(message, cause)

class MpdProtocolException(
    message: String,
    cause: Throwable? = null,
) : MpdException(message, cause)

class MpdCommandException(
    val code: Int,
    val errorCode: MpdErrorCode,
    val commandIndex: Int,
    val command: String,
    val errorMessage: String,
) : MpdException("MPD ACK [$code@$commandIndex] {$command} $errorMessage")
