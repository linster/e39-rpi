package ca.stefanm.ibus.lib.hardwareDrivers.battery

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * TI BQ27220 fuel-gauge calibration subcommands mirrored from M5Stack's
 * `CardputerZero/launcher` (`cp0_lvgl_bq27220.cpp`, I2C bus 1 address `0x55`).
 */
enum class Bq27220CalibrationStep(
    val subcommand: Int,
    val label: String,
) {
    ENTER_CAL(0x0081, "Enter calibration mode (0x0081)"),
    CC_OFFSET(0x000A, "Calibrate coulomb counter offset (0x000A)"),
    BOARD_OFFSET(0x0009, "Calibrate board offset (0x0009)"),
    EXIT_CAL(0x0080, "Exit calibration mode (0x0080)"),
}

/**
 * Optional hardware calibration interface for TI BQ27220 fuel gauges (#151).
 * Reports unsupported on QEMU `test_power` and non-BQ27220 batteries.
 */
interface BatteryCalibrationDriver {
    fun isSupported(status: BatteryStatus?): Boolean
    suspend fun runCalibration(): Result<String>
}

/**
 * Production BQ27220 I2C calibration driver (`i2cset -y 1 0x55 0x00 <lo> <hi> i`).
 * Only enabled when the active power_supply device is a BQ27220 and `/dev/i2c-1` + `i2cset` exist.
 */
class I2cBq27220CalibrationDriver(
    private val logger: Logger,
    private val i2cDevice: File = File("/dev/i2c-1"),
    private val i2cSetBinary: File = File("/usr/sbin/i2cset"),
) : BatteryCalibrationDriver {

    companion object {
        const val TAG = "I2cBq27220Calibration"
        const val I2C_BUS = "1"
        const val I2C_ADDR = "0x55"
    }

    override fun isSupported(status: BatteryStatus?): Boolean {
        val dev = status?.deviceName ?: return false
        return dev.contains("bq27220", ignoreCase = true) &&
            i2cDevice.exists() &&
            i2cSetBinary.canExecute()
    }

    override suspend fun runCalibration(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            check(i2cDevice.exists()) { "I2C bus ${i2cDevice.path} not present" }
            check(i2cSetBinary.canExecute()) { "${i2cSetBinary.path} not installed" }
            for (step in Bq27220CalibrationStep.entries) {
                val lo = "0x%02x".format(step.subcommand and 0xFF)
                val hi = "0x%02x".format((step.subcommand shr 8) and 0xFF)
                logger.i(TAG, "BQ27220 step: ${step.label}")
                val proc = ProcessBuilder(
                    i2cSetBinary.path, "-y", I2C_BUS, I2C_ADDR, "0x00", lo, hi, "i"
                ).redirectErrorStream(true).start()
                check(proc.waitFor(5, TimeUnit.SECONDS)) { "Timed out during ${step.label}" }
                check(proc.exitValue() == 0) {
                    "${step.label} failed: ${proc.inputStream.bufferedReader().readText().trim()}"
                }
            }
            "BQ27220 calibration completed"
        }.onFailure { logger.e(TAG, "Calibration failed: ${it.message}", it) }
    }
}

/** Controllable dry-run calibration driver for desktop dev & tests (#151). */
@ApplicationScope
class FakeBatteryCalibrationDriver @Inject constructor(
    private val logger: Logger,
) : BatteryCalibrationDriver {

    private val _supported = MutableStateFlow(false)
    val supported: StateFlow<Boolean> = _supported.asStateFlow()

    private val _calibrationCount = MutableStateFlow(0)
    val calibrationCount: StateFlow<Int> = _calibrationCount.asStateFlow()

    fun setSupported(supported: Boolean) {
        _supported.value = supported
    }

    fun reset() {
        _supported.value = false
        _calibrationCount.value = 0
    }

    override fun isSupported(status: BatteryStatus?): Boolean = _supported.value && status != null

    override suspend fun runCalibration(): Result<String> {
        if (!_supported.value) {
            return Result.failure(IllegalStateException("Calibration not supported on this battery"))
        }
        _calibrationCount.value += 1
        logger.i("FakeBatteryCalibration", "Simulated BQ27220 calibration #${_calibrationCount.value}")
        return Result.success("Simulated BQ27220 calibration completed")
    }
}
