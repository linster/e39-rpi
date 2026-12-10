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
import javax.inject.Inject

/**
 * Abstraction for CardputerZero USB Host / Device (Gadget) mode switching (#144).
 *
 * Production uses [SystemUsbModeRepository] talking to `e39rpi-usb-mode` via
 * `/run/e39rpi-usb-mode/request` (`systemd .path`) and `/var/lib/e39rpi-usb-mode/{state,result}`;
 * desktop dev and `uitest` use [FakeUsbModeRepository].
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
 * with injectable directories and timeout for deterministic unit tests.
 */
class SystemUsbModeRepository internal constructor(
    private val logger: Logger,
    private val requestDir: File,
    private val stateDir: File,
    private val pollTimeoutMs: Long,
) : UsbModeRepository {

    constructor(logger: Logger) : this(
        logger = logger,
        requestDir = DEFAULT_REQUEST_DIR,
        stateDir = DEFAULT_STATE_DIR,
        pollTimeoutMs = DEFAULT_TIMEOUT_MS,
    )

    companion object {
        const val TAG = "SystemUsbModeRepo"
        val DEFAULT_REQUEST_DIR = File("/run/e39rpi-usb-mode")
        val DEFAULT_STATE_DIR = File("/var/lib/e39rpi-usb-mode")
        const val DEFAULT_TIMEOUT_MS = 10_000L
        private const val POLL_INTERVAL_MS = 100L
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
            val err = IllegalStateException("USB mode helper isn't installed on this system")
            _status.value = _status.value.copy(busy = false, lastError = err.message)
            return@withContext Result.failure(err)
        }

        _status.value = _status.value.copy(busy = true, lastError = null)
        val beforeMtime = if (resultFile.isFile) resultFile.lastModified() else -1L
        val beforeText = runCatching { resultFile.readText().trim() }.getOrNull()

        val outcome = runCatching {
            val tmp = File(requestDir, "request.new")
            tmp.writeText("${mode.wireToken}\n")
            check(tmp.renameTo(requestFile)) { "Could not write ${requestFile.path}" }

            val deadline = System.currentTimeMillis() + pollTimeoutMs
            var resultLine: String? = null
            while (System.currentTimeMillis() < deadline) {
                val requestConsumed = !requestFile.exists()
                val curMtime = if (resultFile.isFile) resultFile.lastModified() else -1L
                val curText = if (resultFile.isFile) runCatching { resultFile.readText().trim() }.getOrNull() else null
                if (requestConsumed && curText != null && (curMtime != beforeMtime || curText != beforeText)) {
                    resultLine = curText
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
        }.onFailure { err ->
            logger.w(TAG, "setMode(${mode.wireToken}) failed: ${err.message}")
            _status.value = readStateFile().copy(busy = false, lastError = err.message ?: err.toString())
        }
        outcome
    }

    private fun readStateFile(): UsbModeStatus = runCatching {
        if (stateFile.isFile && stateFile.canRead()) {
            UsbModeStatus.parseStateFile(stateFile.readText())
        } else {
            UsbModeStatus()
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
        nextErrorMessage?.let { msg ->
            nextErrorMessage = null
            _status.value = _status.value.copy(lastError = msg)
            return Result.failure(IllegalStateException(msg))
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
            UsbPortMode.GADGET_STORAGE -> UsbModeStatus(
                mode = UsbPortMode.GADGET_STORAGE,
                usb0Ip = null,
                vbus5vEnabled = false,
                simulated = true,
            )
        }
        logger.i(TAG, "Simulated USB mode -> ${mode.wireToken}")
        _status.value = next
        return Result.success(next)
    }
}
