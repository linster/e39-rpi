package ca.stefanm.ibus.gui.apps.music.services

import ca.stefanm.ibus.car.audio.nowPlayingReader.NowPlayingTextFieldFlows
import ca.stefanm.ibus.car.audio.nowPlayingReader.RadioTextFields
import ca.stefanm.ibus.car.bluetooth.blueZdbus.TrackInfoPrinter
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButton
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonPriority
import ca.stefanm.ibus.gui.apps.music.repo.FakeMpdRepository
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class MpdPlatformServicesTest {

    private val silentLogger = object : Logger {
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) {}
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    private class RecordingTrackInfoPrinter : TrackInfoPrinter {
        val published = CopyOnWriteArrayList<Triple<String, String, String>>()
        override fun onCreate() {}
        override fun onShutdown() {}
        override suspend fun onNewTrackInfo(track: String, artist: String, album: String) {
            published.add(Triple(track, artist, album))
        }
    }

    @Test
    fun `MpdTrackInfoService publishes on play, deduplicates ticks, and stays silent when paused or stopped`() = runBlocking {
        val repo = FakeMpdRepository() // starts PAUSE on "One More Time"
        val printer = RecordingTrackInfoPrinter()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val service = MpdTrackInfoService(repo, printer, silentLogger, scope, Dispatchers.Default)

        try {
            service.onCreate()
            delay(80)
            // Paused on startup: must not overwrite radio/BT text.
            assertTrue(printer.published.isEmpty())

            // Start playing -> publishes current track once.
            repo.play()
            waitUntil { printer.published.size == 1 }
            assertEquals(Triple("One More Time", "Daft Punk", "Discovery"), printer.published[0])

            // Seek/elapsed changes on same track -> deduplicated, no duplicate emission.
            repo.seekCur(80.0)
            delay(80)
            assertEquals(1, printer.published.size)

            // Skip to next track -> publishes new metadata.
            repo.next()
            waitUntil { printer.published.size == 2 }
            assertEquals(Triple("Aerodynamic", "Daft Punk", "Discovery"), printer.published[1])

            // Stop -> does NOT publish empty/blank stomp, and resets dedup so re-playing publishes again.
            repo.stop()
            delay(80)
            assertEquals(2, printer.published.size)

            repo.play()
            waitUntil { printer.published.size == 3 }
            assertEquals(Triple("Aerodynamic", "Daft Punk", "Discovery"), printer.published[2])
        } finally {
            service.onShutdown()
            scope.cancel()
        }
    }

    @Test
    fun `MpdEventDispatcherService handles track buttons while playing, yields to foreground and BT when paused`() = runBlocking {
        val repo = FakeMpdRepository() // starts PAUSE on "One More Time"
        val inputEvents = MutableSharedFlow<InputEvent>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val arbiter = TrackButtonArbiter(inputEvents, silentLogger, scope)
        val service = MpdEventDispatcherService(repo, arbiter, silentLogger, scope, Dispatchers.Default)

        try {
            val btCalls = mutableListOf<TrackButton>()
            arbiter.register("Bluetooth", TrackButtonPriority.BACKGROUND_FALLBACK) { btCalls.add(it) }

            service.onCreate()
            waitUntil { arbiter.registeredNames.value.any { it.startsWith("MpdEventDispatcherService") } }

            // MPD is PAUSE -> yields to Bluetooth fallback.
            assertEquals("Bluetooth", arbiter.dispatch(TrackButton.NEXT))
            assertEquals(listOf(TrackButton.NEXT), btCalls)
            assertEquals("One More Time", repo.playbackState.value.currentSong?.title)

            // MPD starts PLAYING -> MPD beats Bluetooth fallback and skips track.
            repo.play()
            assertEquals("MpdEventDispatcherService", arbiter.dispatch(TrackButton.NEXT))
            assertEquals("Aerodynamic", repo.playbackState.value.currentSong?.title)

            assertEquals("MpdEventDispatcherService", arbiter.dispatch(TrackButton.PREV))
            assertEquals("One More Time", repo.playbackState.value.currentSong?.title)

            // Foreground app registers -> MPD yields even while playing.
            val fgCalls = mutableListOf<TrackButton>()
            val fgReg = arbiter.register("MessageReaderScreen", TrackButtonPriority.FOREGROUND_APP) { fgCalls.add(it) }
            assertEquals("MessageReaderScreen", arbiter.dispatch(TrackButton.NEXT))
            assertEquals(listOf(TrackButton.NEXT), fgCalls)
            assertEquals("One More Time", repo.playbackState.value.currentSong?.title)

            // Foreground app unregisters -> MPD regains control.
            fgReg.unregister()
            assertEquals("MpdEventDispatcherService", arbiter.dispatch(TrackButton.NEXT))
            assertEquals("Aerodynamic", repo.playbackState.value.currentSong?.title)

            // Service shutdown unregisters cleanly.
            service.onShutdown()
            waitUntil { arbiter.registeredNames.value.none { it.startsWith("MpdEventDispatcherService") } }
            assertEquals("Bluetooth", arbiter.currentWinner()?.name)
        } finally {
            service.onShutdown()
            arbiter.close()
            scope.cancel()
        }
    }

    @Test
    fun `MpdTrackInfoPrinter updates NowPlayingTextFieldFlows only while running`() = runBlocking {
        val printer = MpdTrackInfoPrinter(silentLogger)
        val previous = NowPlayingTextFieldFlows.radioTextFieldsFlow.value
        try {
            NowPlayingTextFieldFlows.radioTextFieldsFlow.value = RadioTextFields(t0 = "FM1")
            // Stopped: ignores updates.
            printer.onNewTrackInfo("Ignored Track", "Ignored Artist", "Album")
            assertEquals("", NowPlayingTextFieldFlows.radioTextFieldsFlow.value.t5)

            // Running: updates t5/t6 while preserving existing radio fields (t0).
            printer.onCreate()
            printer.onNewTrackInfo("Autobahn", "Kraftwerk", "Autobahn")
            assertEquals("FM1", NowPlayingTextFieldFlows.radioTextFieldsFlow.value.t0)
            assertEquals("Autobahn", NowPlayingTextFieldFlows.radioTextFieldsFlow.value.t5)
            assertEquals("Kraftwerk", NowPlayingTextFieldFlows.radioTextFieldsFlow.value.t6)

            // Shutdown: stops updating.
            printer.onShutdown()
            printer.onNewTrackInfo("After Shutdown", "Nobody", "")
            assertEquals("Autobahn", NowPlayingTextFieldFlows.radioTextFieldsFlow.value.t5)
        } finally {
            NowPlayingTextFieldFlows.radioTextFieldsFlow.value = previous
        }
    }

    private suspend fun waitUntil(timeoutMs: Long = 2000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            delay(15)
        }
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }
}
