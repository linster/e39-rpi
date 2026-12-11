package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Abstraction for hardware PWM backlight brightness and power (`bl_power`) control (#145).
 *
 * Production uses [SysfsBacklightRepository] (reading/writing `/sys/class/backlight/<dev>` or
 * `E39_BACKLIGHT_ROOT`); desktop dev and `uitest` use [FakeBacklightRepository].
 */
interface BacklightRepository {
    val isFake: Boolean
    val state: StateFlow<BacklightState?>

    fun canControl(): Boolean
    suspend fun refresh(): BacklightState?
    suspend fun setPercent(percent: Int, persist: Boolean = true): Result<Unit>
    suspend fun adjustPercent(delta: Int): Result<Unit>
    suspend fun setDimmed(dimmed: Boolean): Result<Unit>
    suspend fun setScreenOn(on: Boolean): Result<Unit>
    fun setTimeoutSeconds(seconds: Int)
}

/**
 * Controls Linux `/sys/class/backlight/<dev>` (`brightness`, `max_brightness`, `bl_power`)
 * or QEMU's virtual backlight (`E39_BACKLIGHT_ROOT=/run/e39rpi-fake-backlight`, `e39-rpi-yocto#32`).
 */
class SysfsBacklightRepository internal constructor(
    private val backlightRoot: File,
    private val logger: Logger,
    private val loadPersistedBrightness: () -> Int,
    private val savePersistedBrightness: (Int) -> Unit,
    private val loadPersistedTimeout: () -> Int,
    private val savePersistedTimeout: (Int) -> Unit,
) : BacklightRepository {

    constructor(
        logger: Logger,
        configurationStorage: ConfigurationStorage,
        backlightRoot: File = defaultRoot(),
    ) : this(
        backlightRoot = backlightRoot,
        logger = logger,
        loadPersistedBrightness = {
            configurationStorage.config[E39Config.BacklightConfig.brightnessPercent]
        },
        savePersistedBrightness = { pct ->
            configurationStorage.config[E39Config.BacklightConfig.brightnessPercent] = pct
        },
        loadPersistedTimeout = {
            configurationStorage.config[E39Config.BacklightConfig.screenTimeoutSeconds]
        },
        savePersistedTimeout = { sec ->
            configurationStorage.config[E39Config.BacklightConfig.screenTimeoutSeconds] = sec
        },
    )

    companion object {
        const val TAG = "SysfsBacklightRepo"
        const val ROOT_ENV = "E39_BACKLIGHT_ROOT"
        const val FB_BLANK_UNBLANK = 0
        const val FB_BLANK_POWERDOWN = 4

        fun defaultRoot(): File {
            val fromEnv = System.getenv(ROOT_ENV)?.trim()?.takeIf { it.isNotEmpty() }
            return File(fromEnv ?: "/sys/class/backlight")
        }
    }

    override val isFake: Boolean = false

    private var userPercent: Int = BacklightMath.clampActivePercent(loadPersistedBrightness())
    private var timeoutSeconds: Int = loadPersistedTimeout().coerceAtLeast(0)
    private var isDimmed: Boolean = false

    private val _state = MutableStateFlow(readState())
    override val state: StateFlow<BacklightState?> = _state.asStateFlow()

    override fun canControl(): Boolean {
        val dev = findDevice() ?: return false
        val brightness = File(dev, "brightness")
        return brightness.isFile && brightness.canWrite()
    }

    override suspend fun refresh(): BacklightState? = withContext(Dispatchers.IO) {
        val next = readState()
        _state.value = next
        next
    }

    override suspend fun setPercent(percent: Int, persist: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dev = findDevice() ?: error("No backlight device under ${backlightRoot.path}")
            val max = readMaxBrightness(dev) ?: error("Cannot read max_brightness in ${dev.path}")
            val clamped = BacklightMath.clampActivePercent(percent)
            val raw = BacklightMath.percentToRaw(clamped, max)

            writeBrightness(dev, raw)
            writeBlPowerIfWritable(dev, FB_BLANK_UNBLANK)

            userPercent = clamped
            isDimmed = false
            if (persist) {
                runCatching { savePersistedBrightness(clamped) }
            }
            _state.value = BacklightState(
                percent = clamped,
                rawBrightness = raw,
                maxBrightness = max,
                screenOn = true,
                dimmed = false,
                timeoutSeconds = timeoutSeconds,
                deviceName = dev.name,
            )
            Unit
        }.onFailure { logger.w(TAG, "setPercent($percent) failed: ${it.message}") }
    }

    override suspend fun adjustPercent(delta: Int): Result<Unit> {
        val base = _state.value?.percent ?: userPercent
        return setPercent(base + delta, persist = true)
    }

    override suspend fun setDimmed(dimmed: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dev = findDevice() ?: error("No backlight device under ${backlightRoot.path}")
            val max = readMaxBrightness(dev) ?: error("Cannot read max_brightness in ${dev.path}")
            val targetPct = if (dimmed) minOf(userPercent, BacklightMath.DIM_PERCENT) else userPercent
            val raw = BacklightMath.percentToRaw(targetPct, max)

            writeBrightness(dev, raw)
            writeBlPowerIfWritable(dev, FB_BLANK_UNBLANK)

            isDimmed = dimmed
            _state.value = BacklightState(
                percent = userPercent,
                rawBrightness = raw,
                maxBrightness = max,
                screenOn = true,
                dimmed = dimmed,
                timeoutSeconds = timeoutSeconds,
                deviceName = dev.name,
            )
            Unit
        }.onFailure { logger.w(TAG, "setDimmed($dimmed) failed: ${it.message}") }
    }

    override suspend fun setScreenOn(on: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dev = findDevice() ?: error("No backlight device under ${backlightRoot.path}")
            val max = readMaxBrightness(dev) ?: error("Cannot read max_brightness in ${dev.path}")

            val raw: Int
            if (on) {
                isDimmed = false
                raw = BacklightMath.percentToRaw(userPercent, max)
                writeBlPowerIfWritable(dev, FB_BLANK_UNBLANK)
                writeBrightness(dev, raw)
            } else {
                isDimmed = false
                val wrotePower = writeBlPowerIfWritable(dev, FB_BLANK_POWERDOWN)
                raw = if (wrotePower) {
                    readInt(dev, "brightness") ?: BacklightMath.percentToRaw(userPercent, max)
                } else {
                    writeBrightness(dev, 0)
                    0
                }
            }

            _state.value = BacklightState(
                percent = userPercent,
                rawBrightness = raw,
                maxBrightness = max,
                screenOn = on,
                dimmed = false,
                timeoutSeconds = timeoutSeconds,
                deviceName = dev.name,
            )
            Unit
        }.onFailure { logger.w(TAG, "setScreenOn($on) failed: ${it.message}") }
    }

    override fun setTimeoutSeconds(seconds: Int) {
        timeoutSeconds = seconds.coerceAtLeast(0)
        runCatching { savePersistedTimeout(timeoutSeconds) }
        _state.value = _state.value?.copy(timeoutSeconds = timeoutSeconds)
    }

    private fun findDevice(): File? = backlightRoot.listFiles()
        ?.filter { it.isDirectory && File(it, "brightness").isFile && File(it, "max_brightness").isFile }
        ?.sortedBy { it.name }
        ?.firstOrNull()

    private fun readState(): BacklightState? {
        val dev = findDevice() ?: return null
        val max = readMaxBrightness(dev) ?: return null
        val raw = readInt(dev, "brightness")?.coerceIn(0, max) ?: return null
        val blPower = readInt(dev, "bl_power") ?: FB_BLANK_UNBLANK
        val screenOn = blPower == FB_BLANK_UNBLANK && raw > 0
        val currentPct = BacklightMath.rawToPercent(raw, max)
        if (screenOn && !isDimmed && currentPct >= BacklightMath.MIN_ACTIVE_PERCENT) {
            userPercent = currentPct
        }
        return BacklightState(
            percent = userPercent,
            rawBrightness = raw,
            maxBrightness = max,
            screenOn = screenOn,
            dimmed = isDimmed && screenOn,
            timeoutSeconds = timeoutSeconds,
            deviceName = dev.name,
        )
    }

    private fun readMaxBrightness(dev: File): Int? = readInt(dev, "max_brightness")?.takeIf { it > 0 }

    private fun readInt(dev: File, attr: String): Int? = runCatching {
        val file = File(dev, attr)
        if (file.isFile && file.canRead()) file.readText().trim().toIntOrNull() else null
    }.getOrNull()

    private fun writeBrightness(dev: File, raw: Int) {
        val file = File(dev, "brightness")
        check(file.isFile && file.canWrite()) { "${file.path} is not writable" }
        file.writeText("$raw\n")
        val actual = File(dev, "actual_brightness")
        if (actual.isFile && actual.canWrite()) {
            runCatching { actual.writeText("$raw\n") }
        }
    }

    private fun writeBlPowerIfWritable(dev: File, value: Int): Boolean {
        val file = File(dev, "bl_power")
        if (!file.isFile || !file.canWrite()) return false
        file.writeText("$value\n")
        return true
    }
}

/**
 * Controllable in-memory hardware backlight for desktop dev, `BacklightDebugWindow`,
 * and `uitest` (#145).
 */
@ApplicationScope
class FakeBacklightRepository @Inject constructor(
    private val logger: Logger,
) : BacklightRepository {

    companion object {
        const val TAG = "FakeBacklightRepo"
        val DEFAULT_STATE = BacklightState(
            percent = 75,
            rawBrightness = 75,
            maxBrightness = 100,
            screenOn = true,
            dimmed = false,
            timeoutSeconds = 60,
            deviceName = "fake_backlight",
        )
    }

    override val isFake: Boolean = true

    private var _canControl = true
    private val _state = MutableStateFlow<BacklightState?>(DEFAULT_STATE)
    override val state: StateFlow<BacklightState?> = _state.asStateFlow()

    override fun canControl(): Boolean = _canControl && _state.value != null

    fun setCanControl(enabled: Boolean) {
        _canControl = enabled
    }

    fun simulate(state: BacklightState?) {
        _state.value = state
    }

    fun simulateMissing() {
        _state.value = null
    }

    fun reset() {
        _canControl = true
        _state.value = DEFAULT_STATE
    }

    override suspend fun refresh(): BacklightState? = _state.value

    override suspend fun setPercent(percent: Int, persist: Boolean): Result<Unit> {
        val cur = _state.value ?: return Result.failure(IllegalStateException("No simulated backlight"))
        if (!_canControl) return Result.failure(IllegalStateException("Backlight control disabled"))
        val clamped = BacklightMath.clampActivePercent(percent)
        val raw = BacklightMath.percentToRaw(clamped, cur.maxBrightness)
        logger.d(TAG, "Simulated brightness -> $clamped% (raw $raw/${cur.maxBrightness})")
        _state.value = cur.copy(
            percent = clamped,
            rawBrightness = raw,
            screenOn = true,
            dimmed = false,
        )
        return Result.success(Unit)
    }

    override suspend fun adjustPercent(delta: Int): Result<Unit> {
        val cur = _state.value ?: return Result.failure(IllegalStateException("No simulated backlight"))
        return setPercent(cur.percent + delta, persist = true)
    }

    override suspend fun setDimmed(dimmed: Boolean): Result<Unit> {
        val cur = _state.value ?: return Result.failure(IllegalStateException("No simulated backlight"))
        if (!_canControl) return Result.failure(IllegalStateException("Backlight control disabled"))
        val targetPct = if (dimmed) minOf(cur.percent, BacklightMath.DIM_PERCENT) else cur.percent
        val raw = BacklightMath.percentToRaw(targetPct, cur.maxBrightness)
        _state.value = cur.copy(
            rawBrightness = raw,
            screenOn = true,
            dimmed = dimmed,
        )
        return Result.success(Unit)
    }

    override suspend fun setScreenOn(on: Boolean): Result<Unit> {
        val cur = _state.value ?: return Result.failure(IllegalStateException("No simulated backlight"))
        if (!_canControl) return Result.failure(IllegalStateException("Backlight control disabled"))
        val raw = if (on) BacklightMath.percentToRaw(cur.percent, cur.maxBrightness) else 0
        logger.d(TAG, "Simulated screenOn -> $on")
        _state.value = cur.copy(
            rawBrightness = raw,
            screenOn = on,
            dimmed = false,
        )
        return Result.success(Unit)
    }

    override fun setTimeoutSeconds(seconds: Int) {
        val clamped = seconds.coerceAtLeast(0)
        _state.value = _state.value?.copy(timeoutSeconds = clamped)
    }
}
