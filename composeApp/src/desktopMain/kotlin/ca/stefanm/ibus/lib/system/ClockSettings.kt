package ca.stefanm.ibus.lib.system

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.math.abs

/** What `timedatectl show` and `/sys/class/rtc/rtc0` say about internet time and hardware RTC (#152). */
data class ClockStatus(
    /** Internet time (systemd-timesyncd) is on. */
    val internetTime: Boolean,
    /** The clock has been synchronized with a time server. */
    val synchronized: Boolean,
    /** Whether a battery-backed hardware RTC (`/dev/rtc0` / `/sys/class/rtc/rtc0`) is present. */
    val rtcPresent: Boolean = false,
    /** Kernel driver/device name from `/sys/class/rtc/rtc0/name` (e.g. `"rtc-rx8130"`, `"rtc-pl031"`). */
    val rtcName: String? = null,
    /** UTC timestamp read from the hardware RTC, or `null` if unavailable/unreadable. */
    val rtcTimeUtc: Instant? = null,
) {
    /** True when the RTC is present, past 2024-01-01 (not a dead cell), and within [maxDriftSeconds] of [nowUtc]. */
    fun isRtcSynced(
        nowUtc: Instant = Instant.now(),
        maxDriftSeconds: Long = 60L,
    ): Boolean {
        val rtc = rtcTimeUtc ?: return false
        if (!rtcPresent || rtc.epochSecond < MIN_VALID_RTC_EPOCH) return false
        return abs(rtc.epochSecond - nowUtc.epochSecond) <= maxDriftSeconds
    }

    companion object {
        /** 2024-01-01T00:00:00Z — anything earlier indicates a dead or uninitialized RTC battery. */
        const val MIN_VALID_RTC_EPOCH = 1_704_067_200L

        private val SYSTEMD_RTC_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ENGLISH)

        /** Parse `timedatectl show -p NTP -p NTPSynchronized [-p RTCTimeUSec]` (key=value lines). */
        fun parse(text: String): ClockStatus? {
            val values = text.lineSequence()
                .mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 } }
                .associate { (key, value) -> key.trim() to value.trim() }
            val ntp = values["NTP"] ?: return null
            val rtcRaw = values["RTCTimeUSec"]
            val rtcInstant = parseRtcTimeUSec(rtcRaw)
            return ClockStatus(
                internetTime = ntp == "yes",
                synchronized = values["NTPSynchronized"] == "yes",
                rtcPresent = rtcInstant != null,
                rtcTimeUtc = rtcInstant,
            )
        }

        internal fun parseRtcTimeUSec(raw: String?): Instant? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("n/a", ignoreCase = true) } ?: return null
            trimmed.toLongOrNull()?.let { microseconds ->
                return if (microseconds > 0L) Instant.ofEpochSecond(microseconds / 1_000_000L) else null
            }
            return runCatching {
                LocalDateTime.parse(trimmed, SYSTEMD_RTC_FORMAT).toInstant(ZoneOffset.UTC)
            }.getOrNull()
        }
    }
}

/** Pure reader for `/sys/class/rtc/rtc0` (injectable root for unit tests; #152). */
class RtcSysfsReader(
    private val rtcSysfsRoot: File = defaultRoot(),
) {
    data class RtcInfo(
        val name: String?,
        val timeUtc: Instant?,
    )

    companion object {
        const val ROOT_ENV = "E39_RTC_SYSFS_ROOT"

        fun defaultRoot(): File {
            val fromEnv = System.getenv(ROOT_ENV)?.trim()?.takeIf { it.isNotEmpty() }
            return File(fromEnv ?: "/sys/class/rtc")
        }
    }

    fun read(): RtcInfo? {
        val rtcDir = File(rtcSysfsRoot, "rtc0").takeIf { it.isDirectory }
            ?: rtcSysfsRoot.listFiles()
                ?.filter { it.isDirectory && it.name.startsWith("rtc") }
                ?.sortedBy { it.name }
                ?.firstOrNull()
            ?: return null

        val name = readText(rtcDir, "name")?.takeIf { it.isNotBlank() } ?: rtcDir.name
        val epoch = readText(rtcDir, "since_epoch")?.toLongOrNull()
        val instant = epoch?.let { Instant.ofEpochSecond(it) }
        return RtcInfo(name = name, timeUtc = instant)
    }

    private fun readText(directory: File, attribute: String): String? = runCatching {
        val file = File(directory, attribute)
        if (file.isFile && file.canRead()) file.readText().trim() else null
    }.getOrNull()
}

/**
 * Testable repository interface for system clock, NTP, and hardware RTC status (#152).
 */
interface ClockSettingsRepository {
    val isFake: Boolean
    val status: StateFlow<ClockStatus?>

    fun canChange(): Boolean
    suspend fun refresh(): ClockStatus?
    suspend fun setInternetTime(on: Boolean): Result<Unit>
    suspend fun setTime(time: LocalDateTime): Result<Unit>
}

/**
 * The system clock for Settings -> Date & Time: internet time (NTP) on or
 * off, hardware RTC status (`/sys/class/rtc/rtc0` + `timedatectl show`), and
 * the date and time set by hand. Changes go through the image's root helper
 * (`e39rpi-timezone`: `"ntp on|off"`, `"set-time YYYY-MM-DD HH:MM"`), which also
 * syncs `/dev/rtc0` via `e39rpi-clock save` (`hwclock --systohc`).
 */
class ClockSettings internal constructor(
    private val timeZoneSettings: TimeZoneSettings,
    private val logger: Logger,
    private val rtcSysfsReader: RtcSysfsReader,
) {
    @Inject
    constructor(
        timeZoneSettings: TimeZoneSettings,
        logger: Logger,
    ) : this(
        timeZoneSettings = timeZoneSettings,
        logger = logger,
        rtcSysfsReader = RtcSysfsReader(),
    )

    companion object {
        const val TAG = "ClockSettings"
        val SET_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

        fun setTimeRequest(time: LocalDateTime) = "set-time ${time.format(SET_TIME_FORMAT)}"
    }

    fun canChange(): Boolean = timeZoneSettings.canChange()

    suspend fun status(): ClockStatus? = withContext(Dispatchers.IO) {
        val timedate = runCatching {
            val process = ProcessBuilder(
                "timedatectl", "show", "-p", "NTP", "-p", "NTPSynchronized", "-p", "RTCTimeUSec"
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0) { output.trim().take(200) }
            ClockStatus.parse(output)
        }.onFailure { logger.w(TAG, "timedatectl show: ${it.message}") }.getOrNull()

        val sysfsRtc = runCatching { rtcSysfsReader.read() }.getOrNull()
        if (timedate == null && sysfsRtc == null) return@withContext null

        val base = timedate ?: ClockStatus(internetTime = false, synchronized = false)
        base.copy(
            rtcPresent = sysfsRtc != null || base.rtcPresent,
            rtcName = sysfsRtc?.name ?: base.rtcName,
            rtcTimeUtc = sysfsRtc?.timeUtc ?: base.rtcTimeUtc,
        )
    }

    suspend fun setInternetTime(on: Boolean): Result<Unit> =
        timeZoneSettings.helperRequest(if (on) "ntp on" else "ntp off").map { }

    /** Sets the clock (local time, to the minute); turns internet time off and syncs hardware RTC. */
    suspend fun setTime(time: LocalDateTime): Result<Unit> =
        timeZoneSettings.helperRequest(setTimeRequest(time)).map { }
}

/** Wraps [ClockSettings] with a reactive [status] flow (#152). */
@ApplicationScope
class SystemClockSettingsRepository @Inject constructor(
    private val clockSettings: ClockSettings,
) : ClockSettingsRepository {

    override val isFake: Boolean = false

    private val _status = MutableStateFlow<ClockStatus?>(null)
    override val status: StateFlow<ClockStatus?> = _status.asStateFlow()

    override fun canChange(): Boolean = clockSettings.canChange()

    override suspend fun refresh(): ClockStatus? {
        val next = clockSettings.status()
        _status.value = next
        return next
    }

    override suspend fun setInternetTime(on: Boolean): Result<Unit> =
        clockSettings.setInternetTime(on).also { refresh() }

    override suspend fun setTime(time: LocalDateTime): Result<Unit> =
        clockSettings.setTime(time).also { refresh() }
}

/**
 * Controllable in-memory clock & hardware RTC telemetry for desktop dev,
 * `ClockDebugWindow`, and `uitest` (#152).
 */
@ApplicationScope
class FakeClockSettingsRepository @Inject constructor(
    private val logger: Logger,
) : ClockSettingsRepository {

    companion object {
        const val TAG = "FakeClockSettingsRepo"

        fun defaultStatus(nowUtc: Instant = Instant.now()): ClockStatus = ClockStatus(
            internetTime = true,
            synchronized = true,
            rtcPresent = true,
            rtcName = "rtc-rx8130",
            rtcTimeUtc = nowUtc,
        )
    }

    override val isFake: Boolean = true

    private var _canChange = true
    private val _status = MutableStateFlow<ClockStatus?>(defaultStatus())
    override val status: StateFlow<ClockStatus?> = _status.asStateFlow()

    private val _lastManualTime = MutableStateFlow<LocalDateTime?>(null)
    val lastManualTime: StateFlow<LocalDateTime?> = _lastManualTime.asStateFlow()

    override fun canChange(): Boolean = _canChange

    fun setCanChange(enabled: Boolean) {
        _canChange = enabled
    }

    fun simulate(status: ClockStatus?) {
        _status.value = status
    }

    fun reset() {
        _canChange = true
        _lastManualTime.value = null
        _status.value = defaultStatus()
    }

    override suspend fun refresh(): ClockStatus? = _status.value

    override suspend fun setInternetTime(on: Boolean): Result<Unit> {
        if (!_canChange) return Result.failure(IllegalStateException("Clock can't be changed on this system"))
        val currentStatus = _status.value ?: defaultStatus()
        logger.d(TAG, "Simulated internetTime -> $on")
        _status.value = currentStatus.copy(
            internetTime = on,
            synchronized = on,
            rtcTimeUtc = if (currentStatus.rtcPresent && on) Instant.now() else currentStatus.rtcTimeUtc,
        )
        return Result.success(Unit)
    }

    override suspend fun setTime(time: LocalDateTime): Result<Unit> {
        if (!_canChange) return Result.failure(IllegalStateException("Clock can't be changed on this system"))
        val currentStatus = _status.value ?: defaultStatus()
        val instant = time.atZone(ZoneId.systemDefault()).toInstant()
        logger.d(TAG, "Simulated manual setTime -> ${ClockSettings.setTimeRequest(time)}")
        _lastManualTime.value = time
        _status.value = currentStatus.copy(
            internetTime = false,
            synchronized = false,
            rtcTimeUtc = if (currentStatus.rtcPresent) instant else null,
        )
        return Result.success(Unit)
    }
}
