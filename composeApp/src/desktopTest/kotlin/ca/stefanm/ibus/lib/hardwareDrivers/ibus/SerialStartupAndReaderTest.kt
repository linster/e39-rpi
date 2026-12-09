package ca.stefanm.ibus.lib.hardwareDrivers.ibus

import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.configuration.LaptopDeviceConfiguration
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.messages.IBusMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class SerialStartupAndReaderTest {

    private class RecordingLogger : Logger {
        val warnings = CopyOnWriteArrayList<String>()
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) { warnings += "$tag: $msg" }
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    private fun configWithUri(uri: String): CarPlatformConfiguration {
        val base = LaptopDeviceConfiguration()
        return object : CarPlatformConfiguration by base {
            override val iBusInterfaceUri: String = uri
        }
    }

    private class FakeSerialPortHandle : SerialPortHandle {
        override var isOpen: Boolean = true
        var attachedLatch = CountDownLatch(1)
        val detachCount = AtomicInteger(0)
        val bytesAvailableCalls = AtomicInteger(0)

        @Volatile
        var onDataCallback: ((ByteArray) -> Unit)? = null
            private set

        @Volatile
        var onDisconnectedCallback: (() -> Unit)? = null
            private set

        override fun bytesAvailable(): Int {
            bytesAvailableCalls.incrementAndGet()
            return 0
        }

        override fun attachListener(onData: (ByteArray) -> Unit, onDisconnected: () -> Unit): Boolean {
            onDataCallback = onData
            onDisconnectedCallback = onDisconnected
            attachedLatch.countDown()
            return true
        }

        override fun detachListener() {
            detachCount.incrementAndGet()
            onDataCallback = null
            onDisconnectedCallback = null
        }

        override fun closePort(): Boolean {
            isOpen = false
            return true
        }
    }

    // --- #125: Missing serial port never crashes startup or writers --------------

    @Test
    fun `JSerialCommsSerialPortProvider handles missing device without throwing`() = runBlocking {
        val logger = RecordingLogger()
        val provider = JSerialCommsSerialPortProvider(
            logger = logger,
            deviceConfiguration = configWithUri("/dev/e39-nonexistent-serial-port-125"),
        )
        // Constructor must not open the port or throw.
        assertNull(provider.serialPort)
        assertTrue(logger.warnings.isEmpty())

        // Repeated attempts return null cleanly and don't spam identical warnings.
        assertNull(provider.openOrGetSerialPort())
        assertNull(provider.openOrGetSerialPort())
        assertNull(provider.reopenSerialPort())
        assertEquals(1, logger.warnings.size)

        // Writers degrade gracefully instead of crashing when the port is absent.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            BlockingJSerialCommsWriter(logger, provider, scope).writeRawBytes(byteArrayOf(0x01, 0x02))
            NonBlockingJSerialCommsWriter(logger, provider).writeRawBytes(byteArrayOf(0x01, 0x02))
        } finally {
            scope.cancel()
        }
    }

    private fun wirePacket(src: Int, dst: Int, vararg data: Int): ByteArray {
        val body = intArrayOf(src, data.size + 2, dst, *data)
        val xor = body.fold(0) { acc, b -> acc xor b }
        return (body + xor).map { it.toByte() }.toByteArray()
    }

    // --- #72: Event-driven non-blocking reader (zero idle polling) ---------------

    @Test
    fun `EventDrivenJSerialCommsReader delivers packets via listener without polling`() = runBlocking {
        // BMBT knob turned right one click: F0 04 3B 49 81 xx
        val packet = wirePacket(0xF0, 0x3B, 0x49, 0x81)

        val fakePort = FakeSerialPortHandle()
        val source = object : SerialPortSource {
            override fun openOrGet(): SerialPortHandle = fakePort
            override fun reopen(): SerialPortHandle = fakePort
            override fun close() { fakePort.closePort() }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val reader = EventDrivenJSerialCommsReader(
                logger = RecordingLogger(),
                portSource = source,
                lineMonitor = IBusLineMonitor(),
                coroutineScope = scope,
                reopenDelayMs = 10L,
            )
            val result = kotlinx.coroutines.CompletableDeferred<IBusMessage>()
            val collector = launch(Dispatchers.Default) {
                result.complete(reader.readMessages().first())
            }

            assertTrue("listener attached", fakePort.attachedLatch.await(2, TimeUnit.SECONDS))
            // Wait while idle: bytesAvailable() should only have been checked once on open, never polled!
            Thread.sleep(100)
            assertEquals(1, fakePort.bytesAvailableCalls.get())

            // Deliver packet split across two callbacks to verify reassembly + immediate wake.
            fakePort.onDataCallback!!.invoke(packet.copyOfRange(0, 2))
            fakePort.onDataCallback!!.invoke(packet.copyOfRange(2, packet.size))

            val received = withTimeout(2_000) { result.await() }
            assertEquals(packet.toList(), received.toWireBytes().toList())
            collector.join()
            assertTrue("listener detached on completion", fakePort.detachCount.get() >= 1)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `EventDrivenJSerialCommsReader recovers from missing port and reconnects on disconnect`() = runBlocking {
        val packet1 = wirePacket(0xF0, 0x3B, 0x49, 0x81)
        val packet2 = wirePacket(0xF0, 0x3B, 0x49, 0x01)

        val firstPort = FakeSerialPortHandle()
        val secondPort = FakeSerialPortHandle()
        val openAttempts = AtomicInteger(0)
        val reopened = AtomicInteger(0)

        val source = object : SerialPortSource {
            override fun openOrGet(): SerialPortHandle? {
                val n = openAttempts.incrementAndGet()
                return when {
                    n <= 2 -> null // missing /dev/ttyUSB0 at startup
                    reopened.get() == 0 -> firstPort
                    else -> secondPort
                }
            }

            override fun reopen(): SerialPortHandle? {
                if (openAttempts.get() <= 2) return null
                reopened.incrementAndGet()
                return secondPort
            }

            override fun close() {}
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val reader = EventDrivenJSerialCommsReader(
                logger = RecordingLogger(),
                portSource = source,
                lineMonitor = IBusLineMonitor(),
                coroutineScope = scope,
                reopenDelayMs = 10L,
            )
            val received = kotlinx.coroutines.CompletableDeferred<List<IBusMessage>>()
            val collector = launch(Dispatchers.Default) {
                received.complete(reader.readMessages().take(2).toList())
            }

            // First port attaches after initial missing-port retries.
            assertTrue("first port attached", firstPort.attachedLatch.await(2, TimeUnit.SECONDS))
            firstPort.onDataCallback!!.invoke(packet1)

            // Simulate USB disconnect -> listener detaches, provider reopens, second port attaches.
            firstPort.onDisconnectedCallback!!.invoke()
            assertTrue("second port attached", secondPort.attachedLatch.await(2, TimeUnit.SECONDS))
            assertTrue("first port detached", firstPort.detachCount.get() >= 1)

            secondPort.onDataCallback!!.invoke(packet2)

            val messages = withTimeout(2_000) { received.await() }
            assertEquals(2, messages.size)
            assertEquals(packet1.toList(), messages[0].toWireBytes().toList())
            assertEquals(packet2.toList(), messages[1].toWireBytes().toList())
            collector.join()
        } finally {
            scope.cancel()
        }
    }
}
