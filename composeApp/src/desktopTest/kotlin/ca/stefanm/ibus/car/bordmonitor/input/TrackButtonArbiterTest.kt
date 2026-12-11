package ca.stefanm.ibus.car.bordmonitor.input

import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class TrackButtonArbiterTest {

    private val silentLogger = object : Logger {
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) {}
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    @Test
    fun `foreground app beats background media, and yields when inactive or unregistered`() = runBlocking {
        val events = MutableSharedFlow<InputEvent>()
        val arbiter = TrackButtonArbiter(events, silentLogger, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        try {
            val received = mutableListOf<String>()
            var mpdPlaying = true
            var btConnected = true
            var pdfScrolling = true

            val btReg = arbiter.register(
                name = "Bluetooth",
                priority = TrackButtonPriority.BACKGROUND_FALLBACK,
                isActive = { btConnected },
            ) { received.add("BT:$it") }

            val mpdReg = arbiter.register(
                name = "MPD",
                priority = TrackButtonPriority.BACKGROUND_MEDIA,
                isActive = { mpdPlaying },
            ) { received.add("MPD:$it") }

            val pdfReg = arbiter.register(
                name = "PdfViewer",
                priority = TrackButtonPriority.FOREGROUND_APP,
                isActive = { pdfScrolling },
            ) { received.add("PDF:$it") }

            // Foreground active -> PDF wins exclusively.
            assertEquals("PdfViewer", arbiter.dispatch(TrackButton.NEXT))
            assertEquals(listOf("PDF:NEXT"), received)

            // Foreground disables scrolling -> yields to MPD (higher than Bluetooth fallback).
            pdfScrolling = false
            assertEquals("MPD", arbiter.dispatch(TrackButton.NEXT))
            assertEquals(listOf("PDF:NEXT", "MPD:NEXT"), received)

            // MPD stops -> yields to Bluetooth fallback.
            mpdPlaying = false
            assertEquals("Bluetooth", arbiter.dispatch(TrackButton.PREV))
            assertEquals(listOf("PDF:NEXT", "MPD:NEXT", "BT:PREV"), received)

            // All inactive -> unhandled (returns null, no crash).
            btConnected = false
            assertNull(arbiter.dispatch(TrackButton.NEXT))

            // Re-enable MPD, unregister PDF -> MPD wins.
            pdfReg.unregister()
            mpdPlaying = true
            assertEquals("MPD", arbiter.currentWinner()?.name)

            mpdReg.unregister()
            btReg.unregister()
            assertNull(arbiter.currentWinner())
        } finally {
            arbiter.close()
        }
    }

    @Test
    fun `nested foreground apps resolve in LIFO order`() = runBlocking {
        val events = MutableSharedFlow<InputEvent>()
        val arbiter = TrackButtonArbiter(events, silentLogger, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        try {
            val outer = arbiter.register("MailReader", TrackButtonPriority.FOREGROUND_APP) {}
            val inner = arbiter.register("PdfOverlay", TrackButtonPriority.FOREGROUND_APP) {}

            assertEquals("PdfOverlay", arbiter.currentWinner()?.name)
            inner.unregister()
            assertEquals("MailReader", arbiter.currentWinner()?.name)
            outer.unregister()
            assertNull(arbiter.currentWinner())
        } finally {
            arbiter.close()
        }
    }

    @Test
    fun `collects NextTrack and PrevTrack from inputEvents flow and ignores other events`() = runBlocking {
        val events = MutableSharedFlow<InputEvent>(extraBufferCapacity = 16)
        val arbiter = TrackButtonArbiter(events, silentLogger, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        try {
            val log = CopyOnWriteArrayList<TrackButton>()
            arbiter.register("MPD", TrackButtonPriority.BACKGROUND_MEDIA) { log.add(it) }

            // Wait briefly for collector subscription.
            while (events.subscriptionCount.value == 0) delay(10)

            events.emit(InputEvent.NavKnobPressed)
            events.emit(InputEvent.NextTrack)
            events.emit(InputEvent.PrevTrack)

            val deadline = System.currentTimeMillis() + 2000
            while (log.size < 2 && System.currentTimeMillis() < deadline) delay(10)

            assertEquals(listOf(TrackButton.NEXT, TrackButton.PREV), log.toList())
        } finally {
            arbiter.close()
        }
    }

    @Test
    fun `throwing handler does not break subsequent dispatches`() = runBlocking {
        val events = MutableSharedFlow<InputEvent>()
        val arbiter = TrackButtonArbiter(events, silentLogger, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        try {
            var shouldThrow = true
            val calls = mutableListOf<TrackButton>()
            arbiter.register("Flaky", TrackButtonPriority.FOREGROUND_APP) { button ->
                if (shouldThrow) error("boom")
                calls.add(button)
            }
            assertEquals("Flaky", arbiter.dispatch(TrackButton.NEXT))
            shouldThrow = false
            assertEquals("Flaky", arbiter.dispatch(TrackButton.PREV))
            assertEquals(listOf(TrackButton.PREV), calls)
        } finally {
            arbiter.close()
        }
    }

    @Test
    fun `inputEvents flow routes NextTrack and PrevTrack exclusively to active foreground media viewer and falls back when disabled or unregistered`() = runBlocking {
        val events = MutableSharedFlow<InputEvent>(extraBufferCapacity = 32)
        val arbiter = TrackButtonArbiter(events, silentLogger, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        try {
            val received = CopyOnWriteArrayList<String>()
            var overlayHidden = true
            var mpdPlaying = true

            val btReg = arbiter.register(
                name = "Bluetooth",
                priority = TrackButtonPriority.BACKGROUND_FALLBACK,
                isActive = { true },
            ) { received.add("BT:$it") }

            val mpdReg = arbiter.register(
                name = "MPD",
                priority = TrackButtonPriority.BACKGROUND_MEDIA,
                isActive = { mpdPlaying },
            ) { received.add("MPD:$it") }

            val viewerReg = arbiter.register(
                name = "VideoPlayerScreen",
                priority = TrackButtonPriority.FOREGROUND_APP,
                isActive = { overlayHidden },
            ) { received.add("VIDEO:$it") }

            while (events.subscriptionCount.value == 0) delay(10)

            suspend fun emitAndWait(event: InputEvent, expectedSize: Int) {
                events.emit(event)
                val deadline = System.currentTimeMillis() + 2000
                while (received.size < expectedSize && System.currentTimeMillis() < deadline) delay(10)
            }

            // Overlay hidden: foreground viewer receives NextTrack/PrevTrack exclusively.
            emitAndWait(InputEvent.NextTrack, 1)
            emitAndWait(InputEvent.PrevTrack, 2)
            assertEquals(listOf("VIDEO:NEXT", "VIDEO:PREV"), received.toList())

            // Overlay shown: foreground viewer yields cleanly to background MPD.
            overlayHidden = false
            emitAndWait(InputEvent.NextTrack, 3)
            assertEquals(listOf("VIDEO:NEXT", "VIDEO:PREV", "MPD:NEXT"), received.toList())

            // Viewer closed and MPD paused: falls back to Bluetooth.
            viewerReg.unregister()
            mpdPlaying = false
            emitAndWait(InputEvent.PrevTrack, 4)
            assertEquals(listOf("VIDEO:NEXT", "VIDEO:PREV", "MPD:NEXT", "BT:PREV"), received.toList())

            mpdReg.unregister()
            btReg.unregister()
        } finally {
            arbiter.close()
        }
    }
}
