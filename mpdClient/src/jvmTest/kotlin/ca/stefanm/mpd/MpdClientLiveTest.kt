package ca.stefanm.mpd

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Live integration tests against a running MPD daemon (e.g. QEMU arm64's forwarded port 6600).
 *
 * Automatically skipped via [Assume.assumeTrue] when MPD is not reachable at `mpd.host:mpd.port`
 * (defaults to `127.0.0.1:6600`), so CI / offline `:mpdClient:jvmTest` runs stay green.
 */
class MpdClientLiveTest {

    private val host: String = System.getProperty("mpd.host") ?: "127.0.0.1"
    private val port: Int = System.getProperty("mpd.port")?.toIntOrNull() ?: 6600

    private fun assumeMpdReachable() {
        val reachable = try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 500)
                true
            }
        } catch (_: Exception) {
            false
        }
        assumeTrue("Skipping live MPD test: $host:$port is not reachable", reachable)
    }

    private fun newClient() = MpdClient(MpdConnectionConfig(host = host, port = port))

    @Test
    fun `live status, commandList, typed commandListOk, and mixer volume round-trip`() = runBlocking {
        assumeMpdReachable()
        newClient().use { client ->
            client.ping()

            val initial = client.status()
            // Read-only browse calls should succeed even on an empty library.
            client.listDirectory()
            client.listArtists()
            client.listAlbums()

            // Typed commandListOk snapshot in a single TCP round trip.
            val snapshot = client.commandListOk {
                object {
                    val status = status()
                    val current = currentSong()
                    val queue = queue()
                    val playlists = listPlaylists()
                }
            }
            assertEquals(initial.state, snapshot.status.get().state)
            assertEquals(initial.playlistLength, snapshot.queue.get().size)

            val toggledRepeat = !initial.repeat
            val toggledRandom = !initial.random
            val targetVol = initial.volume?.let { if (it >= 50) it - 10 else it + 10 }

            try {
                client.commandList {
                    setRepeat(toggledRepeat)
                    setRandom(toggledRandom)
                    if (targetVol != null) setVolume(targetVol)
                }

                val updated = client.status()
                assertEquals(toggledRepeat, updated.repeat)
                assertEquals(toggledRandom, updated.random)
                if (targetVol != null) {
                    assertEquals(targetVol, updated.volume)
                }
            } finally {
                client.commandList {
                    setRepeat(initial.repeat)
                    setRandom(initial.random)
                    if (initial.volume != null) setVolume(initial.volume!!)
                }
            }
        }
    }

    @Test
    fun `live idleEvents wakes immediately when options change on the command socket`() = runBlocking {
        assumeMpdReachable()
        newClient().use { client ->
            val initial = client.status()
            val connected = CompletableDeferred<String>()
            val optionsChanged = CompletableDeferred<Set<MpdSubsystem>>()

            val collector = launch(Dispatchers.Default) {
                client.idleEvents(setOf(MpdSubsystem.OPTIONS, MpdSubsystem.MIXER)).collect { event ->
                    when (event) {
                        is MpdIdleEvent.Connected -> connected.complete(event.serverVersion)
                        is MpdIdleEvent.Changed -> {
                            if (MpdSubsystem.OPTIONS in event.subsystems) {
                                optionsChanged.complete(event.subsystems)
                            }
                        }
                        is MpdIdleEvent.Disconnected -> {}
                    }
                }
            }

            try {
                val version = withTimeout(5.seconds) { connected.await() }
                assertTrue(version.isNotBlank(), "Expected non-blank MPD version")

                // Flip repeat on the command socket and verify the dedicated idle socket wakes up.
                client.setRepeat(!initial.repeat)
                val changed = withTimeout(5.seconds) { optionsChanged.await() }
                assertTrue(MpdSubsystem.OPTIONS in changed)
            } finally {
                collector.cancelAndJoin()
                client.setRepeat(initial.repeat)
            }
        }
    }

    @Test
    fun `live bulk queue, stored playlist, and album art round-trip`() = runBlocking {
        assumeMpdReachable()
        val tempPlaylist = "__mpdClient_live_test__"
        newClient().use { client ->
            // Clean up any leftover test playlist first.
            runCatching { client.removePlaylist(tempPlaylist) }

            val allSongs = client.listAllSongs()
            if (allSongs.isEmpty()) {
                // Even with an empty library, save/list/remove of an empty playlist works on MPD.
                try {
                    client.savePlaylist(tempPlaylist)
                    assertTrue(client.listPlaylists().any { it.name == tempPlaylist })
                } finally {
                    runCatching { client.removePlaylist(tempPlaylist) }
                }
                assertFalse(client.listPlaylists().any { it.name == tempPlaylist })
                return@use
            }

            val sampleUris = allSongs.take(5).map { it.file }
            var addedIds: List<Int> = emptyList()
            try {
                // Bulk playlist replace via command list + verify + cleanup.
                client.replacePlaylist(tempPlaylist, sampleUris)
                assertTrue(client.listPlaylists().any { it.name == tempPlaylist })
                val storedSongs = client.listPlaylistInfo(tempPlaylist)
                assertEquals(sampleUris, storedSongs.map { it.file })

                // Bulk add with returned song IDs via command_list_ok_begin.
                val beforeQueueSize = client.queue().size
                addedIds = client.addAllWithIds(sampleUris)
                assertEquals(sampleUris.size, addedIds.size)
                assertEquals(beforeQueueSize + sampleUris.size, client.queue().size)

                // Album art call succeeds (returns art or null cleanly, never throws on NO_EXIST).
                val art = client.getAlbumArt(sampleUris.first())
                if (art != null) {
                    assertTrue(art.bytes.isNotEmpty())
                }
            } finally {
                if (addedIds.isNotEmpty()) {
                    runCatching { client.deleteIds(addedIds) }
                }
                runCatching { client.removePlaylist(tempPlaylist) }
            }
        }
    }
}
