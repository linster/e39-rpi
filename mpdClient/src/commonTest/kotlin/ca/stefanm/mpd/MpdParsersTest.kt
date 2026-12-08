package ca.stefanm.mpd

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MpdParsersTest {

    @Test
    fun `parseStatus parses modern fields including mixer volume and single oneshot`() {
        val response = MpdResponse(
            listOf(
                "volume" to "68",
                "repeat" to "1",
                "random" to "0",
                "single" to "oneshot",
                "consume" to "1",
                "playlist" to "42",
                "playlistlength" to "12",
                "state" to "play",
                "song" to "3",
                "songid" to "104",
                "nextsong" to "4",
                "nextsongid" to "105",
                "elapsed" to "64.125",
                "duration" to "215.500",
                "bitrate" to "320",
                "updating_db" to "2",
            )
        )
        val status = MpdParsers.parseStatus(response)
        assertEquals(MpdPlayState.PLAY, status.state)
        assertEquals(68, status.volume)
        assertEquals(true, status.repeat)
        assertEquals(false, status.random)
        assertEquals(MpdSingleMode.ONESHOT, status.single)
        assertEquals(true, status.consume)
        assertEquals(42, status.playlistVersion)
        assertEquals(12, status.playlistLength)
        assertEquals(3, status.songPos)
        assertEquals(104, status.songId)
        assertEquals(4, status.nextSongPos)
        assertEquals(105, status.nextSongId)
        assertEquals(64.125, status.elapsedSeconds)
        assertEquals(215.5, status.durationSeconds)
        assertEquals(320, status.bitrate)
        assertEquals(2, status.updatingDb)
        assertNull(status.error)
    }

    @Test
    fun `parseStatus treats volume -1 as null and falls back to legacy time field`() {
        val response = MpdResponse(
            listOf(
                "volume" to "-1",
                "state" to "pause",
                "time" to "30:180",
                "error" to "Output failed",
            )
        )
        val status = MpdParsers.parseStatus(response)
        assertEquals(MpdPlayState.PAUSE, status.state)
        assertNull(status.volume)
        assertEquals(30.0, status.elapsedSeconds)
        assertEquals(180.0, status.durationSeconds)
        assertEquals("Output failed", status.error)
    }

    @Test
    fun `parseSongs joins repeated artists, prefers duration over Time, and falls back displayTitle`() {
        val songs = MpdParsers.parseSongs(
            listOf(
                "file" to "USB/Daft Punk/01 One More Time.flac",
                "Title" to "One More Time",
                "Artist" to "Daft Punk",
                "Artist" to "Romanthony",
                "Artist" to "Daft Punk",
                "Album" to "Discovery",
                "Time" to "320",
                "duration" to "320.360",
                "Pos" to "0",
                "Id" to "11",
                "file" to "USB/untagged.mp3",
                "Time" to "185",
                "Pos" to "1",
                "Id" to "12",
            )
        )
        assertEquals(2, songs.size)
        assertEquals("One More Time", songs[0].displayTitle)
        assertEquals("Daft Punk, Romanthony", songs[0].artist)
        assertEquals(320.36, songs[0].durationSeconds)
        assertEquals(0, songs[0].pos)
        assertEquals(11, songs[0].id)

        assertEquals("untagged.mp3", songs[1].displayTitle)
        assertNull(songs[1].title)
        assertEquals(185.0, songs[1].durationSeconds)
    }

    @Test
    fun `parseDirectoryEntries handles mixed directories, songs, and playlists`() {
        val response = MpdResponse(
            listOf(
                "directory" to "USB/Stick",
                "Last-Modified" to "2026-12-01T12:00:00Z",
                "file" to "USB/01.mp3",
                "Title" to "Track One",
                "Last-Modified" to "2026-12-02T12:00:00Z",
                "playlist" to "Favorites",
                "Last-Modified" to "2026-12-03T12:00:00Z",
            )
        )
        val entries = MpdParsers.parseDirectoryEntries(response)
        assertEquals(
            listOf(
                MpdDirectoryEntry.Directory("USB/Stick", "2026-12-01T12:00:00Z"),
                MpdDirectoryEntry.Song(
                    MpdSong(file = "USB/01.mp3", title = "Track One", lastModified = "2026-12-02T12:00:00Z")
                ),
                MpdDirectoryEntry.Playlist("Favorites", "2026-12-03T12:00:00Z"),
            ),
            entries,
        )
    }

    @Test
    fun `parseTagValues filters blank entries and parseChangedSubsystems maps wire names`() {
        val tags = MpdParsers.parseTagValues(
            MpdResponse(listOf("Artist" to "", "Artist" to "Boards of Canada", "Artist" to "Daft Punk")),
            "Artist",
        )
        assertEquals(listOf("Boards of Canada", "Daft Punk"), tags)

        val changed = MpdParsers.parseChangedSubsystems(
            MpdResponse(listOf("changed" to "player", "changed" to "mixer", "changed" to "future_sub"))
        )
        assertEquals(setOf(MpdSubsystem.PLAYER, MpdSubsystem.MIXER, MpdSubsystem.UNKNOWN), changed)
    }
}
