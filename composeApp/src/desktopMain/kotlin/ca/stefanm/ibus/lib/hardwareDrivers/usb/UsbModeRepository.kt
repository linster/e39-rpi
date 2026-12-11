package ca.stefanm.ibus.lib.hardwareDrivers.usb

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import javax.inject.Inject

/**
 * Abstraction for CardputerZero USB Host / Device (USB Ethernet) mode switching (#144).
 *
 * Production uses [SystemUsbModeRepository] talking to `e39rpi-usb-mode` via
 * `/run/e39rpi-usb-mode/request` (`systemd .path`) and `/var/lib/e39rpi-usb-mode/{state,result}`,
 * while querying the live `usb0` IPv4 address so NetworkManager profile edits (#166) are
 * reflected immediately; desktop dev and `uitest` use [FakeUsbModeRepository].
 */
interface UsbModeRepository {
    val isFake: Boolean
    val status: StateFlow<UsbModeStatus>

    fun canChange(): Boolean
    suspend fun refresh(): UsbModeStatus
    suspend fun setMode(mode: UsbPortMode): Result<UsbModeStatus>
}

/**
 * File-IPC implementation matching `e39rpi-timezone` / `e39rpi-display` (`e39-rpi-yocto#31`),
 * with injectable directories, timeout, and `usb0` IP lookup for deterministic unit tests.
 */
class SystemUsbModeRepository internal constructor(
    private val logger: Logger,
    private val requestDir: File,
    private val stateDir: File,
    private val pollTimeoutMs: Long,
    private val usb0IpProvider: () -> String? = ::detectLiveUsb0Ipv4,
) : UsbModeRepository {

    constructor(logger: Logger) : this(
        logger = logger,
        requestDir = DEFAULT_REQUEST_DIR,
        stateDir = DEFAULT_STATE_DIR,
        pollTimeoutMs = DEFAULT_TIMEOUT_MS,
        usb0IpProvider = ::detectLiveUsb0Ipv4,
    )

    companion object {
        const val TAG = "SystemUsbModeRepo"
        val DEFAULT_REQUEST_DIR = File("/run/e39rpi-usb-mode")
        val DEFAULT_STATE_DIR = File("/var/lib/e39rpi-usb-mode")
        const val DEFAULT_TIMEOUT_MS = 10_000L
        private const val POLL_INTERVAL_MS = 100L
        private const val USB_ETHERNET_INTERFACE = "usb0"

        internal fun detectLiveUsb0Ipv4(): String? = runCatching {
            val networkInterface = NetworkInterface.getByName(USB_ETHERNET_INTERFACE) ?: return null
            networkInterface.inetAddresses.asSequence()
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
    }

    override val isFake: Boolean = false

    private val requestFile get() = File(requestDir, "request")
    private val stateFile get() = File(stateDir, "state")
    private val resultFile get() = File(stateDir, "result")

    private val _status = MutableStateFlow(readStateFile())
    override val status: StateFlow<UsbModeStatus> = _status.asStateFlow()

    override fun canChange(): Boolean = requestDir.isDirectory && requestDir.canWrite()

    override suspend fun refresh(): UsbModeStatus = withContext(Dispatchers.IO) {
        val next = readStateFile()
        _status.value = next
        next
    }

    override suspend fun setMode(mode: UsbPortMode): Result<UsbModeStatus> = withContext(Dispatchers.IO) {
        if (!canChange()) {
            val error = IllegalStateException("USB mode helper isn't installed on this system")
            _status.value = _status.value.copy(busy = false, lastError = error.message)
            return@withContext Result.failure(error)
        }

        _status.value = _status.value.copy(busy = true, lastError = null)
        val previousModifiedMs = if (resultFile.isFile) resultFile.lastModified() else -1L
        val previousResultText = runCatching { resultFile.readText().trim() }.getOrNull()

        val outcome = runCatching {
            val tempRequestFile = File(requestDir, "request.new")
            tempRequestFile.writeText("${mode.wireToken}\n")
            check(tempRequestFile.renameTo(requestFile)) { "Could not write ${requestFile.path}" }

            val deadline = System.currentTimeMillis() + pollTimeoutMs
            var resultLine: String? = null
            while (System.currentTimeMillis() < deadline) {
                val requestConsumed = !requestFile.exists()
                val currentModifiedMs = if (resultFile.isFile) resultFile.lastModified() else -1L
                val currentResultText = if (resultFile.isFile) runCatching { resultFile.readText().trim() }.getOrNull() else null
                if (requestConsumed && currentResultText != null && (currentModifiedMs != previousModifiedMs || currentResultText != previousResultText)) {
                    resultLine = currentResultText
                    break
                }
                delay(POLL_INTERVAL_MS)
            }
            val line = resultLine ?: error("Timed out waiting for e39rpi-usb-mode helper")
            if (line.startsWith("error")) {
                error(line.removePrefix("error").trim().ifEmpty { line })
            }
            val next = readStateFile().copy(busy = false, lastError = null)
            _status.value = next
            next
        }.onFailure { error ->
            logger.w(TAG, "setMode(${mode.wireToken}) failed: ${error.message}")
            _status.value = readStateFile().copy(busy = false, lastError = error.message ?: error.toString())
        }
        outcome
    }

    private fun readStateFile(): UsbModeStatus = runCatching {
        val parsed = if (stateFile.isFile && stateFile.canRead()) {
            UsbModeStatus.parseStateFile(stateFile.readText())
        } else {
            UsbModeStatus()
        }
        if (parsed.mode == UsbPortMode.GADGET_ETHERNET && !parsed.simulated) {
            val liveIp = usb0IpProvider()?.takeIf { it.isNotBlank() }
            parsed.copy(usb0Ip = liveIp ?: parsed.usb0Ip)
        } else {
            parsed
        }
    }.getOrDefault(UsbModeStatus())
}

/**
 * Controllable in-memory USB mode repository for desktop dev, `UsbModeDebugWindow`,
 * and `uitest` (#144).
 */
@ApplicationScope
class FakeUsbModeRepository @Inject constructor(
    private val logger: Logger,
) : UsbModeRepository {

    companion object {
        const val TAG = "FakeUsbModeRepo"
        val DEFAULT_STATUS = UsbModeStatus(
            mode = UsbPortMode.HOST,
            usb0Ip = null,
            vbus5vEnabled = true,
            simulated = true,
        )
    }

    override val isFake: Boolean = true

    private var _canChange = true
    private var nextErrorMessage: String? = null
    private val _status = MutableStateFlow(DEFAULT_STATUS)
    override val status: StateFlow<UsbModeStatus> = _status.asStateFlow()

    override fun canChange(): Boolean = _canChange

    fun setCanChange(enabled: Boolean) {
        _canChange = enabled
    }

    fun setFailNext(message: String?) {
        nextErrorMessage = message
    }

    fun simulate(status: UsbModeStatus) {
        _status.value = status
    }

    fun reset() {
        _canChange = true
        nextErrorMessage = null
        _status.value = DEFAULT_STATUS
    }

    override suspend fun refresh(): UsbModeStatus = _status.value

    override suspend fun setMode(mode: UsbPortMode): Result<UsbModeStatus> {
        if (!_canChange) {
            return Result.failure(IllegalStateException("USB mode helper unavailable (simulated)"))
        }
        nextErrorMessage?.let { errorMessage ->
            nextErrorMessage = null
            _status.value = _status.value.copy(lastError = errorMessage)
            return Result.failure(IllegalStateException(errorMessage))
        }
        val next = when (mode) {
            UsbPortMode.HOST -> UsbModeStatus(
                mode = UsbPortMode.HOST,
                usb0Ip = null,
                vbus5vEnabled = true,
                simulated = true,
            )
            UsbPortMode.GADGET_ETHERNET -> UsbModeStatus(
                mode = UsbPortMode.GADGET_ETHERNET,
                usb0Ip = "10.42.0.1",
                vbus5vEnabled = false,
                simulated = true,
            )
        }
        logger.i(TAG, "Simulated USB mode -> ${mode.wireToken}")
        _status.value = next
        return Result.success(next)
    }
}
