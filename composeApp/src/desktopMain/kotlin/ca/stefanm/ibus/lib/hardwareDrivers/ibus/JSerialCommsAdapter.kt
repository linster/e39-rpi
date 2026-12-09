package ca.stefanm.ibus.lib.hardwareDrivers.ibus

import ca.stefanm.ibus.car.di.ConfiguredCarScope
import ca.stefanm.ibus.car.platform.ForegroundPlatform
import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.messages.IBusMessage
import ca.stefanm.ibus.lib.messages.IBusMessage.Companion.toIbusMessage
import com.fazecast.jSerialComm.SerialPort
import com.fazecast.jSerialComm.SerialPortDataListener
import com.fazecast.jSerialComm.SerialPortEvent
import com.fazecast.jSerialComm.SerialPortInvalidPortException
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

interface SerialPortReader {
    fun readMessages() : Flow<IBusMessage>
}

interface SerialPortWriter {
    suspend fun writeRawBytes(bytes : ByteArray)
}

/** Minimal serial-port handle so [EventDrivenJSerialCommsReader] can be unit-tested without real hardware. */
internal interface SerialPortHandle {
    val isOpen: Boolean
    fun bytesAvailable(): Int
    fun attachListener(onData: (ByteArray) -> Unit, onDisconnected: () -> Unit): Boolean
    fun detachListener()
    fun closePort(): Boolean
}

internal interface SerialPortSource {
    fun openOrGet(): SerialPortHandle?
    fun reopen(): SerialPortHandle?
    fun close()
}

private class JSerialCommPortHandle(private val port: SerialPort) : SerialPortHandle {
    override val isOpen: Boolean get() = port.isOpen
    override fun bytesAvailable(): Int = port.bytesAvailable()

    override fun attachListener(onData: (ByteArray) -> Unit, onDisconnected: () -> Unit): Boolean {
        val disconnected = AtomicBoolean(false)
        return port.addDataListener(object : SerialPortDataListener {
            override fun getListeningEvents(): Int =
                SerialPort.LISTENING_EVENT_DATA_RECEIVED or SerialPort.LISTENING_EVENT_PORT_DISCONNECTED

            override fun serialEvent(event: SerialPortEvent) {
                val type = event.eventType
                if ((type and SerialPort.LISTENING_EVENT_DATA_RECEIVED) != 0) {
                    val data = event.receivedData
                    if (data != null && data.isNotEmpty()) {
                        onData(data)
                    }
                }
                if ((type and SerialPort.LISTENING_EVENT_PORT_DISCONNECTED) != 0) {
                    if (disconnected.compareAndSet(false, true)) {
                        onDisconnected()
                    }
                }
            }
        })
    }

    override fun detachListener() {
        port.removeDataListener()
    }

    override fun closePort(): Boolean = port.closePort()
}

@ExperimentalCoroutinesApi
@ConfiguredCarScope
class JSerialCommsAdapter @Inject constructor(
    private val logger: Logger,
    private val deviceConfiguration: CarPlatformConfiguration,
    private val blockingWriter : BlockingJSerialCommsWriter,
    private val nonBlockingWriter : NonBlockingJSerialCommsWriter,
    private val reader : EventDrivenJSerialCommsReader,
    private val serialPortProvider: JSerialCommsSerialPortProvider,
    private val lineMonitor: IBusLineMonitor,
) : SerialPortWriter, SerialPortReader {

    private val rawWriter : SerialPortWriter
        get() = when (deviceConfiguration.serialPortWriteMode) {
            CarPlatformConfiguration.SerialPortWriteMode.BLOCKING -> blockingWriter
            CarPlatformConfiguration.SerialPortWriteMode.NON_BLOCKING -> nonBlockingWriter
        }

    /** On the car bus itself (a USB IBus interface), or on the Pico's point-to-point link. This can't
     *  be told from the baud rate: the Pico's CAR_WITH_PI firmware also runs its Pi link at 9600 8E1. */
    private val transmitter = IBusTransmitter(
        directOnBus = deviceConfiguration.iBusConnection == CarPlatformConfiguration.IBusConnection.DIRECT_BUS,
        monitor = lineMonitor,
        bytesAvailable = { serialPortProvider.serialPort?.bytesAvailable() ?: -1 },
        write = { rawWriter.writeRawBytes(it) },
    )

    // Called by SerialPublisherService only, one packet at a time.
    override suspend fun writeRawBytes(bytes: ByteArray) {
        if (deviceConfiguration.serialPortWriteMode == CarPlatformConfiguration.SerialPortWriteMode.BLOCKING) {
            //Experimentally found to give the BMBT enough time to respond to long packets. (Was in
            //BlockingJSerialCommsWriter; it has to come before the transmitter's wait for an idle bus.)
            delay((bytes.size * 8).toLong())
        }
        when (transmitter.send(bytes)) {
            IBusTransmitter.Outcome.SENT -> Unit
            IBusTransmitter.Outcome.DROPPED_BUS_BUSY -> logger.w(TAG,
                "Dropped packet: the bus never went idle (${transmitter.droppedBusBusy} so far)")
            IBusTransmitter.Outcome.DROPPED_COLLISIONS -> logger.w(TAG,
                "Dropped packet after ${IBusTransmitter.MAX_ATTEMPTS} collisions " +
                        "(${transmitter.droppedAfterRetries} dropped, ${transmitter.collisions} collisions so far)")
        }
    }

    private companion object {
        const val TAG = "JSerialCommsAdapter"
    }

    override fun readMessages(): Flow<IBusMessage> = reader.readMessages()
}

/**
 * Event-driven serial reader backed by jSerialComm's native `SerialPortDataListener` (#72):
 * waits in the kernel (`poll(2)`) with zero timer/polling wakeups while the bus is idle,
 * supports both `NON_BLOCKING` and `BLOCKING` read configs, and automatically reopens the
 * port if `/dev/ttyUSB0` is absent at startup or unplugged (#125).
 */
@ExperimentalCoroutinesApi
@ConfiguredCarScope
class EventDrivenJSerialCommsReader internal constructor(
    private val logger: Logger,
    private val portSource: SerialPortSource,
    private val lineMonitor: IBusLineMonitor,
    private val coroutineScope: CoroutineScope,
    private val reopenDelayMs: Long,
) : SerialPortReader {

    @Inject
    constructor(
        logger: Logger,
        serialPortProvider: JSerialCommsSerialPortProvider,
        lineMonitor: IBusLineMonitor,
        coroutineScope: CoroutineScope,
    ) : this(
        logger = logger,
        portSource = serialPortProvider.asPortSource(),
        lineMonitor = lineMonitor,
        coroutineScope = coroutineScope,
        reopenDelayMs = REOPEN_DELAY_MS,
    )

    internal companion object {
        const val TAG = "SerialReader"
        const val REOPEN_DELAY_MS = 500L
    }

    private val rawSerialPackets = Channel<UByteArray>(capacity = Channel.UNLIMITED)
    private val packetizer = IBusPacketizer()
    private val packetizerLock = Any()
    private var reportedDropped = 0L

    private var supervisorJob: Job? = null

    override fun readMessages(): Flow<IBusMessage> {
        return rawSerialPackets.consumeAsFlow()
            .flowOn(Dispatchers.IO)
            .mapNotNull { it.toIbusMessage() }
            .onStart { startListening() }
            .onCompletion {
                withContext(NonCancellable) {
                    supervisorJob?.cancel(ForegroundPlatform.PlatformShutdownCancellationException())
                    supervisorJob?.join()
                    portSource.close()
                }
            }
    }

    private fun onBytes(bytes: ByteArray) {
        lineMonitor.onBytesReceived(bytes) // bus activity + echo check for IBusTransmitter
        val packets: List<UByteArray>
        var droppedWarning: Long? = null
        synchronized(packetizerLock) {
            packets = packetizer.add(bytes, bytes.size)
            if (packetizer.droppedBytes - reportedDropped >= 1000) {
                reportedDropped = packetizer.droppedBytes
                droppedWarning = reportedDropped
            }
        }
        droppedWarning?.let { dropped ->
            // E.g. the wrong SerialPortBaudRate for the Pico's bus topology.
            logger.w(TAG, "Dropped $dropped bytes that weren't IBus packets so far " +
                    "(line noise, or the wrong SerialPortBaudRate for the link?)")
        }
        for (packet in packets) {
            rawSerialPackets.trySend(packet)
        }
    }

    private fun startListening() {
        logger.v(TAG, "Starting event-driven serial reader.")
        supervisorJob = coroutineScope.launch(Dispatchers.IO) {
            var activePort: SerialPortHandle? = null
            try {
                while (currentCoroutineContext().isActive) {
                    val port = portSource.openOrGet()
                    if (port == null || !port.isOpen || port.bytesAvailable() == -1) {
                        portSource.reopen()
                        delay(reopenDelayMs)
                        continue
                    }

                    val disconnected = CompletableDeferred<Unit>()
                    val attached = port.attachListener(
                        onData = ::onBytes,
                        onDisconnected = { disconnected.complete(Unit) },
                    )
                    if (!attached) {
                        logger.w(TAG, "Failed to attach serial data listener; retrying")
                        portSource.reopen()
                        delay(reopenDelayMs)
                        continue
                    }
                    activePort = port

                    // Parked completely while the port is open: jSerialComm's native poll(2)
                    // thread delivers bytes via onBytes() and completes [disconnected] on unplug.
                    disconnected.await()

                    logger.w(TAG, "Serial port disconnected; reopening")
                    port.detachListener()
                    activePort = null
                    portSource.reopen().let { reopened ->
                        logger.d(TAG, "Port opening was successful: ${reopened?.isOpen == true}")
                    }
                    delay(reopenDelayMs)
                }
            } finally {
                activePort?.detachListener()
                portSource.close()
            }
        }
    }
}

@ConfiguredCarScope
class JSerialCommsSerialPortProvider @Inject constructor(
    private val logger: Logger,
    private val deviceConfiguration: CarPlatformConfiguration
) {

    companion object {
        const val TAG = "SerialPortProvider"
        const val SEND_TIMEOUT_MS = 100
        const val READ_TIMEOUT_NO_DATA_MS = 100
    }

    /**
     * The port in use, or null when the configured device isn't present / not yet opened (#125).
     * Deferred out of the constructor so constructing the service graph never crashes when
     * `/dev/ttyUSB0` doesn't exist. Ask for it on every use rather than caching: [reopenSerialPort] replaces it.
     */
    @Volatile
    var serialPort : SerialPort? = null
        private set

    @Volatile
    private var loggedUnavailable = false

    /** Returns the open port, opening it lazily on first use, or null if the device isn't available. */
    @Synchronized
    fun openOrGetSerialPort() : SerialPort? {
        val current = serialPort
        if (current != null && current.isOpen) return current
        return setupSerialPort().also { serialPort = it }
    }

    /**
     * Closes the port in use and opens a new one (a jSerialComm SerialPort
     * that lost its device, e.g. when the USB adapter was unplugged or
     * another process held it, doesn't reopen). Returns it (or null if unavailable); check isOpen.
     */
    @Synchronized
    fun reopenSerialPort() : SerialPort? {
        serialPort?.removeDataListener()
        serialPort?.closePort()
        serialPort = setupSerialPort()
        return serialPort
    }

    @Synchronized
    fun close() {
        serialPort?.removeDataListener()
        serialPort?.closePort()
        serialPort = null
    }

    internal fun asPortSource(): SerialPortSource = object : SerialPortSource {
        override fun openOrGet(): SerialPortHandle? = openOrGetSerialPort()?.let(::JSerialCommPortHandle)
        override fun reopen(): SerialPortHandle? = reopenSerialPort()?.let(::JSerialCommPortHandle)
        override fun close() = this@JSerialCommsSerialPortProvider.close()
    }

    /** A new port for the configured device, set up and opened (if it can be), or null if missing. */
    private fun setupSerialPort() : SerialPort? {
        val port = try {
            SerialPort.getCommPort(deviceConfiguration.iBusInterfaceUri)
        } catch (e : SerialPortInvalidPortException) {
            if (!loggedUnavailable) {
                logger.w(TAG,
                    "Serial port ${deviceConfiguration.iBusInterfaceUri} not available (${e.message}). " +
                        "Valid ports are: ${SerialPort.getCommPorts().map { it.systemPortName }}")
                loggedUnavailable = true
            }
            return null
        }

        if (port.systemPortName !in SerialPort.getCommPorts().toList().map { it.systemPortName }) {
            logger.w(TAG,
                "Unrecognized serial port ${port.systemPortName} chosen. Valid ports are: ${SerialPort.getCommPorts().map { it.systemPortName }}")
        } else {
            logger.d(TAG, "Opened serial port ${port.systemPortName}")
        }

        when (deviceConfiguration.serialPortBaudRate) {
            CarPlatformConfiguration.PicoSerialBaudRate.SERIAL_115200_8N1 -> {
                port.setComPortParameters(
                    115200, 8, 1, SerialPort.NO_PARITY
                )
            }
            CarPlatformConfiguration.PicoSerialBaudRate.SERIAL_9600_8E1 -> {
                port.setComPortParameters(
                    9600, 8, 1, SerialPort.EVEN_PARITY
                )
            }
        }

        // Event-driven reads use SerialPortDataListener (native poll(2)) with non-blocking read
        // semantics; preserve write blocking/non-blocking per configuration.
        val writeTimeoutMode = when (deviceConfiguration.serialPortWriteMode) {
            CarPlatformConfiguration.SerialPortWriteMode.NON_BLOCKING -> SerialPort.TIMEOUT_NONBLOCKING
            CarPlatformConfiguration.SerialPortWriteMode.BLOCKING -> SerialPort.TIMEOUT_WRITE_BLOCKING
        }
        port.setComPortTimeouts(
            SerialPort.TIMEOUT_NONBLOCKING or writeTimeoutMode,
            READ_TIMEOUT_NO_DATA_MS,
            SEND_TIMEOUT_MS
        )

        if (!port.isOpen && !port.openPort()) {
            if (!loggedUnavailable) {
                logger.w(TAG, "Could not open serial port ${deviceConfiguration.iBusInterfaceUri}")
                loggedUnavailable = true
            }
            return null
        }
        loggedUnavailable = false
        return port
    }
}

@ConfiguredCarScope
class NonBlockingJSerialCommsWriter @Inject constructor(
    private val logger: Logger,
    private val serialPortProvider: JSerialCommsSerialPortProvider
) : SerialPortWriter {

    override suspend fun writeRawBytes(bytes: ByteArray) {
        val port = serialPortProvider.openOrGetSerialPort()
        if (port == null || !port.isOpen) {
            logger.w("NonBlockingJSerialCommsWriter", "Serial port unavailable; dropping ${bytes.size} bytes")
            return
        }
        var bytesWritten = 0
        while (bytesWritten < bytes.size) {
            val written = port.writeBytes(bytes, 1, bytesWritten)
            if (written < 0) {
                logger.w("NonBlockingJSerialCommsWriter", "Write failed after $bytesWritten/${bytes.size} bytes")
                return
            }
            bytesWritten += written
            yield()
        }
    }
}

@ConfiguredCarScope
class BlockingJSerialCommsWriter @Inject constructor(
    private val logger: Logger,
    private val serialPortProvider: JSerialCommsSerialPortProvider,
    private val coroutineScope: CoroutineScope
) : SerialPortWriter {

    private val serialOutCoroutineDispatcher = Executors.newFixedThreadPool(1).asCoroutineDispatcher()

    override suspend fun writeRawBytes(bytes: ByteArray) {
        withContext(coroutineScope.coroutineContext + serialOutCoroutineDispatcher) {
            val port = serialPortProvider.openOrGetSerialPort()
            if (port == null || !port.isOpen) {
                logger.w("BlockingJSerialCommsWriter", "Serial port unavailable; dropping ${bytes.size} bytes")
                return@withContext
            }
            //(The bytes.size * 8 ms delay that was here is now in JSerialCommsAdapter, before the
            //IBusTransmitter's wait for an idle bus.)
            port.writeBytes(bytes, bytes.size)

            logger.d("TAG", "Awaiting write: ${port.bytesAwaitingWrite()}")
        }
    }
}
