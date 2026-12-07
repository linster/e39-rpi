package ca.stefanm.ibus.gui.apps.music.repo

import ca.stefanm.mpd.MpdDirectoryEntry
import ca.stefanm.mpd.MpdPlayState
import ca.stefanm.mpd.MpdSingleMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeMpdRepositoryTest {

    @Test
    fun `starts with populated queue and paused track, and reset restores defaults`() = runBlocking {
        val repo = FakeMpdRepository()
        assertTrue(repo.connectionState.value is MpdConnectionState.Connected)
        assertEquals(MpdPlayState.PAUSE, repo.playbackState.value.playState)
        assertEquals(4, repo.queue.value.size)
        assertEquals("One More Time", repo.playbackState.value.currentSong?.title)

        repo.clearQueue()
        assertTrue(repo.queue.value.isEmpty())
        assertEquals(MpdPlayState.STOP, repo.playbackState.value.playState)

        repo.reset()
        assertEquals(4, repo.queue.value.size)
        assertEquals(MpdPlayState.PAUSE, repo.playbackState.value.playState)
    }

    @Test
    fun `playback, volume, and option toggles update playbackState`() = runBlocking {
        val repo = FakeMpdRepository()

        repo.togglePlayPause()
        assertEquals(MpdPlayState.PLAY, repo.playbackState.value.playState)
        assertTrue(repo.playbackState.value.isPlaying)

        repo.next()
        assertEquals("Aerodynamic", repo.playbackState.value.currentSong?.title)
        assertEquals(0.0, repo.playbackState.value.elapsedSeconds, 0.001)

        repo.previous()
        assertEquals("One More Time", repo.playbackState.value.currentSong?.title)

        repo.seekCur(99.5)
        assertEquals(99.5, repo.playbackState.value.elapsedSeconds, 0.001)

        repo.setVolume(85)
        assertEquals(85, repo.playbackState.value.volume)
        repo.adjustVolume(50)
        assertEquals(100, repo.playbackState.value.volume)
        repo.adjustVolume(-200)
        assertEquals(0, repo.playbackState.value.volume)

        repo.toggleRepeat()
        assertTrue(repo.playbackState.value.repeat)
        repo.toggleRandom()
        assertTrue(repo.playbackState.value.random)
        repo.cycleSingle()
        assertEquals(MpdSingleMode.ON, repo.playbackState.value.single)
        repo.cycleSingle()
        assertEquals(MpdSingleMode.ONESHOT, repo.playbackState.value.single)
        repo.cycleSingle()
        assertEquals(MpdSingleMode.OFF, repo.playbackState.value.single)
        repo.toggleConsume()
        assertTrue(repo.playbackState.value.consume)

        repo.stop()
        assertEquals(MpdPlayState.STOP, repo.playbackState.value.playState)
        assertFalse(repo.playbackState.value.hasActiveTrack)
    }

    @Test
    fun `queue and stored playlist operations work cleanly`() = runBlocking {
        val repo = FakeMpdRepository()
        val songs = repo.findSongs(artist = "Kraftwerk").getOrThrow()
        assertEquals(2, songs.size)

        repo.replaceQueueAndPlay(songs.map { it.file }, startPos = 1)
        assertEquals(MpdPlayState.PLAY, repo.playbackState.value.playState)
        assertEquals("Europe Endless", repo.playbackState.value.currentSong?.title)

        val currentId = repo.playbackState.value.currentSong?.id
        assertNotNull(currentId)
        repo.removeFromQueue(currentId!!)
        assertEquals(1, repo.queue.value.size)
        assertNull(repo.playbackState.value.currentSong)

        repo.replacePlaylist("Autobahn Mix", songs.map { it.file })
        assertTrue(repo.listPlaylists().getOrThrow().any { it.name == "Autobahn Mix" })
        assertEquals(2, repo.listPlaylistSongs("Autobahn Mix").getOrThrow().size)

        repo.removePlaylist("Autobahn Mix")
        assertFalse(repo.listPlaylists().getOrThrow().any { it.name == "Autobahn Mix" })
    }

    @Test
    fun `library browse covers artists, albums, directories, and recursive songs`() = runBlocking {
        val repo = FakeMpdRepository()
        assertEquals(listOf("Boards of Canada", "Daft Punk", "Kraftwerk"), repo.listArtists().getOrThrow())
        assertEquals(listOf("Discovery", "Random Access Memories"), repo.listAlbums("Daft Punk").getOrThrow())

        val root = repo.listDirectory("").getOrThrow()
        assertEquals(listOf(MpdDirectoryEntry.Directory("USB")), root)

        val daftDirs = repo.listDirectory("USB/Daft Punk").getOrThrow()
        assertEquals(
            listOf(
                MpdDirectoryEntry.Directory("USB/Daft Punk/Discovery"),
                MpdDirectoryEntry.Directory("USB/Daft Punk/Random Access Memories"),
            ),
            daftDirs,
        )

        val discoveryEntries = repo.listDirectory("USB/Daft Punk/Discovery").getOrThrow()
        assertEquals(3, discoveryEntries.filterIsInstance<MpdDirectoryEntry.Song>().size)
        assertEquals(4, repo.listAllSongs("USB/Daft Punk").getOrThrow().size)
    }
}
