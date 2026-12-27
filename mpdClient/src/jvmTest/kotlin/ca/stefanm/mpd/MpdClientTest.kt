package ca.stefanm.mpd

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okio.BufferedSink
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class MpdClientTest {

    /**
     * Minimal in-process TCP fake MPD server on `127.0.0.1:0` for testing real socket behavior.
     */
    private class FakeMpdServer(
        private val greeting: String = "OK MPD 0.23.15",
        private val handler: (connNumber: Int, line: String, source: BufferedSource, sink: BufferedSink, socket: Socket) -> Boolean,
    ) : Closeable {
        val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = serverSocket.localPort
        val connectionCount = AtomicInteger(0)
        val receivedLines = CopyOnWriteArrayList<String>()
        private val activeSockets = CopyOnWriteArrayList<Socket>()

        private val acceptThread = Thread {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                activeSockets.add(socket)
                val connNum = connectionCount.incrementAndGet()
                Thread {
                    socket.use { s ->
                        val source = s.source().buffer()
                        val sink = s.sink().buffer()
                        try {
                            sink.writeUtf8("$greeting\n")
                            sink.flush()
                            while (!s.isClosed) {
                                val line = source.readUtf8Line() ?: break
                                receivedLines.add(line)
                                val keepOpen = handler(connNum, line, source, sink, s)
                                if (!keepOpen) break
                            }
                        } catch (_: Exception) {
                            // Socket closed by client or test teardown.
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }

        fun closeAllClientSockets() {
            activeSockets.forEach { runCatching { it.close() } }
            activeSockets.clear()
        }

        override fun close() {
            closeAllClientSockets()
            runCatching { serverSocket.close() }
            acceptThread.join(1000)
        }
    }

    @Test
    fun `password authentication succeeds and rejects bad password with MpdCommandException`() = runBlocking {
        FakeMpdServer { _, line, _, sink, _ ->
            when (line) {
                "password secret" -> {
                    sink.writeUtf8("OK\n"); sink.flush()
                }
                "ping" -> {
                    sink.writeUtf8("OK\n"); sink.flush()
                }
                else -> {
                    sink.writeUtf8("ACK [3@0] {password} incorrect password\n"); sink.flush()
                }
            }
            true
        }.use { server ->
            MpdClient(MpdConnectionConfig("127.0.0.1", server.port, password = "secret")).use { client ->
                client.ping()
            }
            MpdClient(MpdConnectionConfig("127.0.0.1", server.port, password = "wrong")).use { badClient ->
                val ex = assertFailsWith<MpdCommandException> { badClient.ping() }
                assertEquals(MpdErrorCode.PASSWORD, ex.errorCode)
            }
        }
    }

    @Test
    fun `single commands, commandList, and typed commandListOk work end-to-end`() = runBlocking {
        val nextId = AtomicInteger(100)
        FakeMpdServer { _, line, source, sink, _ ->
            when (line) {
                "status" -> {
                    sink.writeUtf8("state: play\nvolume: 80\nelapsed: 12.5\nduration: 200.0\nOK\n"); sink.flush()
                }
                "command_list_begin" -> {
                    val batch = mutableListOf<String>()
                    while (true) {
                        val sub = source.readUtf8Line() ?: return@FakeMpdServer false
                        if (sub == "command_list_end") break
                        batch.add(sub)
                    }
                    if (batch.any { it.contains("missing.flac") }) {
                        val idx = batch.indexOfFirst { it.contains("missing.flac") }
                        sink.writeUtf8("ACK [50@$idx] {add} No such file\n"); sink.flush()
                    } else {
                        sink.writeUtf8("OK\n"); sink.flush()
                    }
                }
                "command_list_ok_begin" -> {
                    val batch = mutableListOf<String>()
                    while (true) {
                        val sub = source.readUtf8Line() ?: return@FakeMpdServer false
                        if (sub == "command_list_end") break
                        batch.add(sub)
                    }
                    for (sub in batch) {
                        when {
                            sub == "status" -> sink.writeUtf8("state: play\nvolume: 70\nplaylistlength: 2\n")
                            sub == "currentsong" -> sink.writeUtf8("file: USB/a.flac\nTitle: Song A\nArtist: Band\nId: 1\n")
                            sub == "playlistinfo" -> sink.writeUtf8("file: USB/a.flac\nTitle: Song A\nPos: 0\nId: 1\nfile: USB/b.flac\nTitle: Song B\nPos: 1\nId: 2\n")
                            sub.startsWith("addid ") -> sink.writeUtf8("Id: ${nextId.getAndIncrement()}\n")
                        }
                        sink.writeUtf8("list_OK\n")
                    }
                    sink.writeUtf8("OK\n"); sink.flush()
                }
                else -> {
                    sink.writeUtf8("OK\n"); sink.flush()
                }
            }
            true
        }.use { server ->
            MpdClient(MpdConnectionConfig("127.0.0.1", server.port)).use { client ->
                // Single command
                val st = client.status()
                assertEquals(MpdPlayState.PLAY, st.state)
                assertEquals(80, st.volume)

                // Atomic command_list_begin
                client.commandList {
                    clear()
                    add("USB/Album/01.flac")
                    add("USB/Album/02.flac")
                    setRepeat(true)
                    play(0)
                }

                // Mid-batch ACK reports failing commandIndex
                val ack = assertFailsWith<MpdCommandException> {
                    client.commandList {
                        clear()
                        add("USB/Album/01.flac")
                        add("USB/Album/missing.flac")
                    }
                }
                assertEquals(MpdErrorCode.NO_EXIST, ack.errorCode)
                assertEquals(2, ack.commandIndex)

                // Typed command_list_ok_begin returning mixed types in one round trip
                val snapshot = client.commandListOk {
                    object {
                        val status = status()
                        val current = currentSong()
                        val queue = queue()
                    }
                }
                assertEquals(70, snapshot.status.get().volume)
                assertEquals("Song A", snapshot.current.get()?.title)
                assertEquals(listOf("Song A", "Song B"), snapshot.queue.get().map { it.title })

                // Batch addId returning all assigned IDs
                val ids = client.commandListOk {
                    listOf("USB/1.flac", "USB/2.flac", "USB/3.flac").map { addId(it) }
                }.map { it.get() }
                assertEquals(listOf(100, 101, 102), ids)
            }
        }
    }

    @Test
    fun `bulk helpers chunk huge command lists automatically`() = runBlocking {
        val batchSizes = CopyOnWriteArrayList<Int>()
        val nextId = AtomicInteger(1)
        FakeMpdServer { _, line, source, sink, _ ->
            if (line == "command_list_begin" || line == "command_list_ok_begin") {
                val okPerCmd = line == "command_list_ok_begin"
                var count = 0
                while (true) {
                    val sub = source.readUtf8Line() ?: return@FakeMpdServer false
                    if (sub == "command_list_end") break
                    count++
                }
                batchSizes.add(count)
                if (okPerCmd) {
                    repeat(count) {
                        sink.writeUtf8("Id: ${nextId.getAndIncrement()}\nlist_OK\n")
                    }
                }
                sink.writeUtf8("OK\n"); sink.flush()
            } else {
                sink.writeUtf8("OK\n"); sink.flush()
            }
            true
        }.use { server ->
            // Small byte cap forces chunking into multiple command lists.
            MpdClient(
                config = MpdConnectionConfig("127.0.0.1", server.port),
                maxCommandListBytes = 120,
            ).use { client ->
                val uris = (1..7).map { "USB/Folder/Song_$it.flac" }
                client.replaceQueueAndPlay(uris, startPos = 0)
                // clear + 7 adds + play = 9 commands split across multiple chunks.
                assertTrue(batchSizes.size > 1, "Expected multiple chunks, got $batchSizes")
                assertEquals(9, batchSizes.sum())

                batchSizes.clear()
                val ids = client.addAllWithIds(uris)
                assertEquals((1..7).toList(), ids)
                assertTrue(batchSizes.size > 1)

                batchSizes.clear()
                client.replacePlaylist("Road Trip", uris)
                // playlistclear + 7 playlistadd = 8 commands.
                assertEquals(8, batchSizes.sum())
            }
        }
    }

    @Test
    fun `stale command socket dropped by server reconnects and retries once`() = runBlocking {
        FakeMpdServer { connNum, line, _, sink, _ ->
            if (line == "ping" && connNum == 1) {
                sink.writeUtf8("OK\n"); sink.flush()
                // Simulate MPD closing the socket after connection_timeout.
                return@FakeMpdServer false
            }
            if (line == "status") {
                sink.writeUtf8("state: stop\nvolume: 50\nOK\n"); sink.flush()
            }
            true
        }.use { server ->
            MpdClient(MpdConnectionConfig("127.0.0.1", server.port)).use { client ->
                client.ping() // conn 1 opens, server closes right after OK
                // Next command hits closed socket on conn 1, transparently reconnects on conn 2, succeeds.
                val status = client.status()
                assertEquals(50, status.volume)
                assertEquals(2, server.connectionCount.get())
            }
        }
    }

    @Test
    fun `getAlbumArt assembles multi-chunk readpicture and falls back to albumart`() = runBlocking {
        val embeddedArt = ByteArray(10) { i -> (i + 1).toByte() }.also { it[3] = '\n'.code.toByte() }
        val folderArt = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00)
        FakeMpdServer { _, line, _, sink, _ ->
            when {
                line == "readpicture USB/embedded.flac 0" -> {
                    sink.writeUtf8("size: 10\ntype: image/png\nbinary: 6\n")
                    sink.write(embeddedArt, 0, 6)
                    sink.writeUtf8("\nOK\n"); sink.flush()
                }
                line == "readpicture USB/embedded.flac 6" -> {
                    sink.writeUtf8("size: 10\ntype: image/png\nbinary: 4\n")
                    sink.write(embeddedArt, 6, 4)
                    sink.writeUtf8("\nOK\n"); sink.flush()
                }
                line == "readpicture USB/folder.flac 0" -> {
                    sink.writeUtf8("ACK [50@0] {readpicture} No file exists\n"); sink.flush()
                }
                line == "albumart USB/folder.flac 0" -> {
                    sink.writeUtf8("size: ${folderArt.size}\nbinary: ${folderArt.size}\n")
                    sink.write(folderArt)
                    sink.writeUtf8("\nOK\n"); sink.flush()
                }
                else -> {
                    sink.writeUtf8("ACK [50@0] {$line} No file exists\n"); sink.flush()
                }
            }
            true
        }.use { server ->
            MpdClient(MpdConnectionConfig("127.0.0.1", server.port)).use { client ->
                val art1 = client.getAlbumArt("USB/embedded.flac")
                assertEquals("image/png", art1?.mimeType)
                assertContentEquals(embeddedArt, art1?.bytes)

                val art2 = client.getAlbumArt("USB/folder.flac")
                assertNull(art2?.mimeType)
                assertContentEquals(folderArt, art2?.bytes)

                assertNull(client.getAlbumArt("USB/no-art.flac"))
            }
        }
    }

    @Test
    fun `searchSongs sends MPD search command with quoted args and parses matching songs`() = runBlocking {
        assertFailsWith<IllegalArgumentException> {
            MpdRequests.searchSongs()
        }
        assertEquals(
            "search artist \"daft punk\" album disc",
            MpdRequests.searchSongs(artist = " daft punk ", album = "disc").command.formatLine(),
        )
        FakeMpdServer { _, line, _, sink, _ ->
            if (line == "search artist daft") {
                sink.writeUtf8(
                    "file: Daft Punk/Discovery/01.flac\n" +
                        "Artist: Daft Punk\n" +
                        "Album: Discovery\n" +
                        "Title: One More Time\n" +
                        "OK\n",
                )
                sink.flush()
            } else {
                sink.writeUtf8("OK\n")
                sink.flush()
            }
            true
        }.use { server ->
            MpdClient(MpdConnectionConfig("127.0.0.1", server.port)).use { client ->
                val songs = client.searchSongs(artist = "daft")
                assertEquals(1, songs.size)
                assertEquals("Daft Punk", songs.single().artist)
                assertEquals("Discovery", songs.single().album)
                assertEquals("One More Time", songs.single().title)
            }
        }
    }

    @Test
    fun `idleEvents emits Connected, Changed, Disconnected, reconnects, and cancels cleanly`() = runBlocking {
        val idleEntered = CountDownLatch(1)
        val idleCalls = AtomicInteger(0)
        FakeMpdServer { connNum, line, _, sink, _ ->
            if (line.startsWith("idle")) {
                val n = idleCalls.incrementAndGet()
                when (n) {
                    1 -> {
                        sink.writeUtf8("changed: player\nchanged: mixer\nOK\n"); sink.flush()
                        true
                    }
                    2 -> {
                        // Drop connection to force Disconnected + reconnect.
                        false
                    }
                    else -> {
                        // Second connection: stay blocked in idle until cancelled by client.
                        idleEntered.countDown()
                        Thread.sleep(10_000)
                        false
                    }
                }
            } else {
                sink.writeUtf8("OK\n"); sink.flush()
                true
            }
        }.use { server ->
            MpdClient(
                config = MpdConnectionConfig("127.0.0.1", server.port),
                minReconnectBackoff = 20.milliseconds,
                maxReconnectBackoff = 50.milliseconds,
            ).use { client ->
                val firstFour = client.idleEvents(setOf(MpdSubsystem.PLAYER, MpdSubsystem.MIXER))
                    .take(4)
                    .toList()
                assertEquals(MpdIdleEvent.Connected("0.23.15"), firstFour[0])
                assertEquals(MpdIdleEvent.Changed(setOf(MpdSubsystem.PLAYER, MpdSubsystem.MIXER)), firstFour[1])
                assertTrue(firstFour[2] is MpdIdleEvent.Disconnected)
                assertEquals(MpdIdleEvent.Connected("0.23.15"), firstFour[3])

                // Verify cancellation unblocks an active idle read quickly.
                val job = launch(Dispatchers.Default) {
                    client.idleEvents(setOf(MpdSubsystem.PLAYER)).collect {}
                }
                assertTrue(idleEntered.await(3, TimeUnit.SECONDS))
                val startMs = System.currentTimeMillis()
                job.cancelAndJoin()
                val elapsedMs = System.currentTimeMillis() - startMs
                assertTrue(elapsedMs < 2000, "Expected fast cancellation, took ${elapsedMs}ms")
            }
        }
    }
}
