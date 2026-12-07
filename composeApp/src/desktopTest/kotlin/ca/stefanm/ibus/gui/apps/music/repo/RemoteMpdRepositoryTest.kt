package ca.stefanm.ibus.gui.apps.music.repo

import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdClient
import ca.stefanm.mpd.MpdCommandException
import ca.stefanm.mpd.MpdPlayState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.BufferedSink
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RemoteMpdRepositoryTest {

    private val silentLogger = object : Logger {
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) {}
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    private class MockMpdDaemon(
        private val version: String = "0.23.5",
    ) : Closeable {
        val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = serverSocket.localPort
        val idleWakeups = LinkedBlockingQueue<String>()
        val stateText = AtomicReference("play")
        val volumeValue = AtomicInteger(65)
        val elapsedText = AtomicReference("10.0")
        val durationText = AtomicReference("120.0")
        val playlistVersion = AtomicInteger(1)
        val currentTitle = AtomicReference("Track One")
        val artFetchCount = AtomicInteger(0)
        val receivedCommands = CopyOnWriteArrayList<String>()
        private val activeSockets = CopyOnWriteArrayList<Socket>()

        private val acceptThread = Thread {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                activeSockets.add(socket)
                Thread {
                    socket.use { s ->
                        val source = s.source().buffer()
                        val sink = s.sink().buffer()
                        try {
                            sink.writeUtf8("OK MPD $version\n")
                            sink.flush()
                            while (!s.isClosed) {
                                val line = source.readUtf8Line() ?: break
                                receivedCommands.add(line)
                                if (!handleLine(line, source, sink)) break
                            }
                        } catch (_: Exception) {
                            // Closed by client or teardown.
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }

        private fun handleLine(line: String, source: BufferedSource, sink: BufferedSink): Boolean {
            when {
                line.startsWith("idle") -> {
                    val subsystem = idleWakeups.take()
                    if (subsystem == "__DROP__") return false
                    sink.writeUtf8("changed: $subsystem\nOK\n")
                    sink.flush()
                }
                line == "command_list_ok_begin" -> {
                    val batch = mutableListOf<String>()
                    while (true) {
                        val sub = source.readUtf8Line() ?: return false
                        if (sub == "command_list_end") break
                        batch.add(sub)
                    }
                    for (sub in batch) {
                        writeSingleBody(sub, sink)
                        sink.writeUtf8("list_OK\n")
                    }
                    sink.writeUtf8("OK\n")
                    sink.flush()
                }
                line.startsWith("readpicture ") -> {
                    artFetchCount.incrementAndGet()
                    val artBytes = byteArrayOf(1, 2, 3, 4)
                    sink.writeUtf8("size: 4\ntype: image/png\nbinary: 4\n")
                    sink.write(artBytes)
                    sink.writeUtf8("\nOK\n")
                    sink.flush()
                }
                line == "failcmd" -> {
                    sink.writeUtf8("ACK [5@0] {failcmd} unknown command\n")
                    sink.flush()
                }
                else -> {
                    writeSingleBody(line, sink)
                    sink.writeUtf8("OK\n")
                    sink.flush()
                }
            }
            return true
        }

        private fun writeSingleBody(cmd: String, sink: BufferedSink) {
            when (cmd) {
                "status" -> {
                    sink.writeUtf8(
                        "state: ${stateText.get()}\n" +
                            "volume: ${volumeValue.get()}\n" +
                            "playlist: ${playlistVersion.get()}\n" +
                            "playlistlength: 1\n" +
                            "song: 0\n" +
                            "songid: 1\n" +
                            "elapsed: ${elapsedText.get()}\n" +
                            "duration: ${durationText.get()}\n"
                    )
                }
                "currentsong", "playlistinfo" -> {
                    sink.writeUtf8(
                        "file: USB/track1.flac\n" +
                            "Title: ${currentTitle.get()}\n" +
                            "Artist: Test Artist\n" +
                            "duration: ${durationText.get()}\n" +
                            "Pos: 0\n" +
                            "Id: 1\n"
                    )
                }
            }
        }

        override fun close() {
            idleWakeups.offer("__DROP__")
            activeSockets.forEach { runCatching { it.close() } }
            runCatching { serverSocket.close() }
            acceptThread.join(1000)
        }
    }

    @Test
    fun `connects, refreshes on idle, ticks elapsed while playing, caches album art, and reconnects on settings change`() = runBlocking<Unit> {
        MockMpdDaemon("0.23.5-first").use { first ->
            MockMpdDaemon("0.23.5-second").use { second ->
                val settingsFlow = MutableStateFlow(MpdSettings("127.0.0.1", first.port))
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                val repo = RemoteMpdRepository(
                    settings = settingsFlow,
                    logger = silentLogger,
                    clientFactory = { cfg ->
                        MpdClient(
                            config = cfg,
                            minReconnectBackoff = 20.milliseconds,
                            maxReconnectBackoff = 50.milliseconds,
                        )
                    },
                    scope = scope,
                    tickInterval = 50.milliseconds,
                )

                try {
                    // Initial snapshot loaded on Connected.
                    withTimeout(5.seconds) {
                        repo.connectionState.first { it == MpdConnectionState.Connected("0.23.5-first") }
                        repo.playbackState.first { it.currentSong?.title == "Track One" }
                    }
                    assertEquals(MpdPlayState.PLAY, repo.playbackState.value.playState)
                    assertEquals(65, repo.playbackState.value.volume)
                    assertEquals(1, repo.queue.value.size)

                    // Local elapsed ticker advances while PLAY without extra network polls.
                    val elapsedBefore = repo.playbackState.value.elapsedSeconds
                    delay(180)
                    assertTrue(
                        "Expected elapsed to advance from $elapsedBefore, got ${repo.playbackState.value.elapsedSeconds}",
                        repo.playbackState.value.elapsedSeconds > elapsedBefore,
                    )

                    // Pushing an idle event refreshes playbackState reactively.
                    first.currentTitle.set("Track Two")
                    first.stateText.set("pause")
                    first.elapsedText.set("45.0")
                    first.idleWakeups.offer("player")

                    withTimeout(5.seconds) {
                        repo.playbackState.first { it.currentSong?.title == "Track Two" && it.playState == MpdPlayState.PAUSE }
                    }
                    // Ticker stops advancing while PAUSE.
                    val pausedElapsed = repo.playbackState.value.elapsedSeconds
                    delay(150)
                    assertEquals(pausedElapsed, repo.playbackState.value.elapsedSeconds, 0.001)

                    // Album art is cached after first fetch.
                    val art1 = repo.getAlbumArt("USB/track1.flac").getOrThrow()
                    val art2 = repo.getAlbumArt("USB/track1.flac").getOrThrow()
                    assertArrayEquals(byteArrayOf(1, 2, 3, 4), art1?.bytes)
                    assertEquals(art1, art2)
                    assertEquals(1, first.artFetchCount.get())

                    // ACK error returns Result.failure rather than throwing.
                    val failed = repo.rawCommand("failcmd")
                    assertTrue(failed.isFailure)
                    assertTrue(failed.exceptionOrNull() is MpdCommandException)

                    // Changing settings switches cleanly to the second daemon.
                    second.currentTitle.set("Second Daemon Track")
                    settingsFlow.value = MpdSettings("127.0.0.1", second.port)
                    try {
                        withTimeout(5.seconds) {
                            repo.connectionState.first { it == MpdConnectionState.Connected("0.23.5-second") }
                            repo.playbackState.first { it.currentSong?.title == "Second Daemon Track" }
                        }
                    } catch (e: Throwable) {
                        throw AssertionError(
                            "Switch failed: conn=${repo.connectionState.value}, pb=${repo.playbackState.value}, " +
                                "firstCmds=${first.receivedCommands}, secondCmds=${second.receivedCommands}",
                            e,
                        )
                    }
                } finally {
                    repo.close()
                }
            }
        }
    }

    @Test
    fun `live RemoteMpdRepository connects to running MPD and observes idle state updates`() = runBlocking<Unit> {
        val host = System.getProperty("mpd.host") ?: "127.0.0.1"
        val port = System.getProperty("mpd.port")?.toIntOrNull() ?: 6600
        val reachable = try {
            Socket().use { it.connect(InetSocketAddress(host, port), 500); true }
        } catch (_: Exception) {
            false
        }
        assumeTrue("Skipping live RemoteMpdRepository test: $host:$port not reachable", reachable)

        val settingsFlow = MutableStateFlow(MpdSettings(host, port))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val repo = RemoteMpdRepository(
            settings = settingsFlow,
            logger = silentLogger,
            clientFactory = { cfg -> MpdClient(cfg) },
            scope = scope,
        )
        try {
            withTimeout(5.seconds) {
                repo.connectionState.first { it is MpdConnectionState.Connected }
            }
            val initialRepeat = repo.playbackState.value.repeat
            try {
                assertTrue(repo.toggleRepeat().isSuccess)
                withTimeout(5.seconds) {
                    repo.playbackState.first { it.repeat == !initialRepeat }
                }
            } finally {
                if (repo.playbackState.value.repeat != initialRepeat) {
                    repo.toggleRepeat()
                }
            }
        } finally {
            repo.close()
        }
    }
}
