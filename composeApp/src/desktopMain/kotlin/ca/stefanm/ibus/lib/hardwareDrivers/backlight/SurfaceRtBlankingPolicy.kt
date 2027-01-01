package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * A daily local-time window during which the Surface RT panel stays awake while on AC power
 * (for example, Breakfast / Lunch / Dinner on a kitchen or fridge-mounted tablet).
 *
 * Supports both same-day windows (`startMinutes < endMinutes`, e.g., `07:00–09:00`) and
 * overnight windows that wrap past midnight (`startMinutes > endMinutes`, e.g., `22:00–02:00`).
 */
data class KeepAwakeWindow(
    val id: String,
    val label: String,
    /** Minutes since midnight (`0..1439`), inclusive. */
    val startMinutes: Int,
    /** Minutes since midnight (`0..1439`), exclusive. */
    val endMinutes: Int,
    val enabled: Boolean = true,
) {
    val startLocalTime: LocalTime
        get() = minutesToLocalTime(startMinutes)

    val endLocalTime: LocalTime
        get() = minutesToLocalTime(endMinutes)

    /** Returns true when this window is enabled and covers [minuteOfDay] (`0..1439`). */
    fun contains(minuteOfDay: Int): Boolean {
        if (!enabled) return false
        val start = startMinutes.coerceIn(0, MINUTES_PER_DAY - 1)
        val end = endMinutes.coerceIn(0, MINUTES_PER_DAY - 1)
        val minute = minuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1)
        return when {
            start == end -> false
            start < end -> minute in start until end
            else -> minute >= start || minute < end
        }
    }

    fun contains(time: LocalTime): Boolean = contains(time.hour * 60 + time.minute)

    fun formatRange(): String = "${formatMinutes(startMinutes)}–${formatMinutes(endMinutes)}"

    fun formatSummary(): String {
        val state = if (enabled) "On" else "Off"
        return "$label: ${formatRange()} [$state]"
    }

    fun normalized(): KeepAwakeWindow = copy(
        id = id.trim().ifEmpty { "window" },
        label = label.trim().ifEmpty { "Keep Awake" },
        startMinutes = startMinutes.coerceIn(0, MINUTES_PER_DAY - 1),
        endMinutes = endMinutes.coerceIn(0, MINUTES_PER_DAY - 1),
    )

    companion object {
        const val MINUTES_PER_DAY = 24 * 60

        fun minutesFromLocalTime(time: LocalTime): Int =
            (time.hour * 60 + time.minute).coerceIn(0, MINUTES_PER_DAY - 1)

        fun minutesToLocalTime(minutes: Int): LocalTime {
            val clamped = minutes.coerceIn(0, MINUTES_PER_DAY - 1)
            return LocalTime(hour = clamped / 60, minute = clamped % 60)
        }

        fun formatMinutes(minutes: Int): String {
            val clamped = minutes.coerceIn(0, MINUTES_PER_DAY - 1)
            return "%02d:%02d".format(clamped / 60, clamped % 60)
        }
    }
}

/** Standard idle dim/blank timeout presets for Surface RT blanking policies. */
enum class BlankingTimeoutPreset(
    val seconds: Int,
    val label: String,
) {
    NEVER(0, "Never"),
    SEC_30(30, "30 sec"),
    MIN_1(60, "1 min"),
    MIN_2(120, "2 min"),
    MIN_5(300, "5 min"),
    MIN_10(600, "10 min"),
    MIN_15(900, "15 min"),
    MIN_30(1800, "30 min"),
    HR_1(3600, "1 hr");

    companion object {
        fun formatSeconds(seconds: Int): String {
            if (seconds <= 0) return NEVER.label
            entries.firstOrNull { it.seconds == seconds }?.let { return it.label }
            return when {
                seconds % 3600 == 0 -> "${seconds / 3600} hr"
                seconds % 60 == 0 -> "${seconds / 60} min"
                else -> "${seconds}s"
            }
        }
    }
}

enum class BlankingAction {
    ACTIVE,
    DIM,
    BLANK,
}

data class BlankingEvaluation(
    val action: BlankingAction,
    val targetBrightnessPct: Int,
    val reason: String,
    val activeKeepAwakeWindow: KeepAwakeWindow? = null,
)

/**
 * Screen blanking policy for `MachineType.SURFACE_RT` thin clients.
 *
 * Keeps Battery and AC timeouts separate so the panel can stay responsive on AC without
 * remaining lit all night (preventing LCD burn-in), while allowing scheduled AC-only
 * keep-awake windows (e.g. Breakfast, Lunch, Dinner).
 */
data class SurfaceRtBlankingPolicy(
    val activeBrightnessPct: Int = DEFAULT_ACTIVE_BRIGHTNESS_PCT,
    val dimBrightnessPct: Int = DEFAULT_DIM_BRIGHTNESS_PCT,
    val batteryDimAfterSec: Int = DEFAULT_BATTERY_DIM_AFTER_SEC,
    val batteryBlankAfterSec: Int = DEFAULT_BATTERY_BLANK_AFTER_SEC,
    val acDimAfterSec: Int = DEFAULT_AC_DIM_AFTER_SEC,
    val acBlankAfterSec: Int = DEFAULT_AC_BLANK_AFTER_SEC,
    val acAlwaysOn: Boolean = false,
    val acKeepAwakeWindows: List<KeepAwakeWindow> = DEFAULT_AC_KEEP_AWAKE_WINDOWS,
) {
    /** First enabled AC keep-awake window matching [time], or `null` if none match. */
    fun matchingAcKeepAwakeWindow(time: LocalTime): KeepAwakeWindow? =
        acKeepAwakeWindows.firstOrNull { it.contains(time) }

    /**
     * Evaluates what backlight state should apply for the given power source, local clock time,
     * and idle duration.
     *
     * Note: [acKeepAwakeWindows] and [acAlwaysOn] apply **only** when [onAcPower] is `true`, so
     * unplugging the tablet immediately falls back to the battery policy.
     */
    fun evaluate(
        onAcPower: Boolean,
        localTime: LocalTime,
        idleSeconds: Int,
    ): BlankingEvaluation {
        val safeIdle = idleSeconds.coerceAtLeast(0)
        if (onAcPower) {
            if (acAlwaysOn) {
                return BlankingEvaluation(
                    action = BlankingAction.ACTIVE,
                    targetBrightnessPct = activeBrightnessPct,
                    reason = "AC always keep awake",
                )
            }
            val activeWindow = matchingAcKeepAwakeWindow(localTime)
            if (activeWindow != null) {
                return BlankingEvaluation(
                    action = BlankingAction.ACTIVE,
                    targetBrightnessPct = activeBrightnessPct,
                    reason = "Keep awake (${activeWindow.label} ${activeWindow.formatRange()})",
                    activeKeepAwakeWindow = activeWindow,
                )
            }
            return evaluateTimeouts(
                sourceLabel = "AC",
                dimAfterSec = acDimAfterSec,
                blankAfterSec = acBlankAfterSec,
                idleSeconds = safeIdle,
            )
        }
        return evaluateTimeouts(
            sourceLabel = "Battery",
            dimAfterSec = batteryDimAfterSec,
            blankAfterSec = batteryBlankAfterSec,
            idleSeconds = safeIdle,
        )
    }

    private fun evaluateTimeouts(
        sourceLabel: String,
        dimAfterSec: Int,
        blankAfterSec: Int,
        idleSeconds: Int,
    ): BlankingEvaluation = when {
        blankAfterSec > 0 && idleSeconds >= blankAfterSec -> BlankingEvaluation(
            action = BlankingAction.BLANK,
            targetBrightnessPct = 0,
            reason = "$sourceLabel idle ≥ ${BlankingTimeoutPreset.formatSeconds(blankAfterSec)}",
        )
        dimAfterSec > 0 && idleSeconds >= dimAfterSec -> BlankingEvaluation(
            action = BlankingAction.DIM,
            targetBrightnessPct = dimBrightnessPct,
            reason = "$sourceLabel idle ≥ ${BlankingTimeoutPreset.formatSeconds(dimAfterSec)}",
        )
        else -> BlankingEvaluation(
            action = BlankingAction.ACTIVE,
            targetBrightnessPct = activeBrightnessPct,
            reason = "$sourceLabel · Dim ${BlankingTimeoutPreset.formatSeconds(dimAfterSec)} / Blank ${BlankingTimeoutPreset.formatSeconds(blankAfterSec)}",
        )
    }

    fun normalized(): SurfaceRtBlankingPolicy {
        val activePct = activeBrightnessPct.coerceIn(MIN_ACTIVE_BRIGHTNESS_PCT, MAX_ACTIVE_BRIGHTNESS_PCT)
        val dimPct = dimBrightnessPct.coerceIn(MIN_DIM_BRIGHTNESS_PCT, MAX_DIM_BRIGHTNESS_PCT).coerceAtMost(activePct)
        val safeBatteryBlank = batteryBlankAfterSec.coerceAtLeast(0)
        val safeBatteryDim = normalizeDimForBlank(batteryDimAfterSec.coerceAtLeast(0), safeBatteryBlank)
        val safeAcBlank = acBlankAfterSec.coerceAtLeast(0)
        val safeAcDim = normalizeDimForBlank(acDimAfterSec.coerceAtLeast(0), safeAcBlank)
        return copy(
            activeBrightnessPct = activePct,
            dimBrightnessPct = dimPct,
            batteryDimAfterSec = safeBatteryDim,
            batteryBlankAfterSec = safeBatteryBlank,
            acDimAfterSec = safeAcDim,
            acBlankAfterSec = safeAcBlank,
            acKeepAwakeWindows = acKeepAwakeWindows.map { it.normalized() },
        )
    }

    /**
     * Serializes this policy into the snake_case JSON payload watched by `surface-bridge-server`
     * (`/run/e39rpi-power/blanking-policy.json`) and synced to the Surface RT thin client.
     */
    fun toBridgeJson(): String {
        val norm = normalized()
        val payload = buildJsonObject {
            put("version", BRIDGE_SCHEMA_VERSION)
            put("active_brightness_pct", norm.activeBrightnessPct)
            put("dim_brightness_pct", norm.dimBrightnessPct)
            put("battery_dim_after_sec", norm.batteryDimAfterSec)
            put("battery_blank_after_sec", norm.batteryBlankAfterSec)
            put("ac_dim_after_sec", norm.acDimAfterSec)
            put("ac_blank_after_sec", norm.acBlankAfterSec)
            put("ac_always_on", norm.acAlwaysOn)
            put(
                "ac_keep_awake_windows",
                buildJsonArray {
                    for (w in norm.acKeepAwakeWindows) {
                        add(
                            buildJsonObject {
                                put("id", w.id)
                                put("label", w.label)
                                put("start_minutes", w.startMinutes)
                                put("end_minutes", w.endMinutes)
                                put("start_hhmm", KeepAwakeWindow.formatMinutes(w.startMinutes))
                                put("end_hhmm", KeepAwakeWindow.formatMinutes(w.endMinutes))
                                put("enabled", w.enabled)
                            }
                        )
                    }
                }
            )
        }
        return bridgeJsonFormat.encodeToString(JsonObject.serializer(), payload) + "\n"
    }

    companion object {
        const val BRIDGE_SCHEMA_VERSION = 1

        const val DEFAULT_ACTIVE_BRIGHTNESS_PCT = 85
        const val DEFAULT_DIM_BRIGHTNESS_PCT = 18
        const val MIN_ACTIVE_BRIGHTNESS_PCT = 10
        const val MAX_ACTIVE_BRIGHTNESS_PCT = 100
        const val MIN_DIM_BRIGHTNESS_PCT = 5
        const val MAX_DIM_BRIGHTNESS_PCT = 50

        const val DEFAULT_BATTERY_DIM_AFTER_SEC = 120
        const val DEFAULT_BATTERY_BLANK_AFTER_SEC = 300
        const val DEFAULT_AC_DIM_AFTER_SEC = 300
        const val DEFAULT_AC_BLANK_AFTER_SEC = 600

        val DEFAULT_AC_KEEP_AWAKE_WINDOWS: List<KeepAwakeWindow> = listOf(
            KeepAwakeWindow(
                id = "breakfast",
                label = "Breakfast",
                startMinutes = 7 * 60,
                endMinutes = 9 * 60,
                enabled = true,
            ),
            KeepAwakeWindow(
                id = "lunch",
                label = "Lunch",
                startMinutes = 11 * 60 + 30,
                endMinutes = 13 * 60 + 30,
                enabled = true,
            ),
            KeepAwakeWindow(
                id = "dinner",
                label = "Dinner",
                startMinutes = 17 * 60 + 30,
                endMinutes = 20 * 60 + 30,
                enabled = true,
            ),
        )

        private val storageJsonFormat = Json {
            ignoreUnknownKeys = true
        }

        private val bridgeJsonFormat = Json {
            prettyPrint = true
        }

        internal fun normalizeDimForBlank(dimAfterSec: Int, blankAfterSec: Int): Int {
            if (dimAfterSec <= 0 || blankAfterSec <= 0) return dimAfterSec
            if (dimAfterSec < blankAfterSec) return dimAfterSec
            return BlankingTimeoutPreset.entries
                .map { it.seconds }
                .filter { it in 1 until blankAfterSec }
                .maxOrNull()
                ?: 0
        }

        fun encodeWindowsJson(windows: List<KeepAwakeWindow>): String {
            val array = buildJsonArray {
                for (raw in windows) {
                    val w = raw.normalized()
                    add(
                        buildJsonObject {
                            put("id", w.id)
                            put("label", w.label)
                            put("startMinutes", w.startMinutes)
                            put("endMinutes", w.endMinutes)
                            put("enabled", w.enabled)
                        }
                    )
                }
            }
            return storageJsonFormat.encodeToString(JsonArray.serializer(), array)
        }

        fun decodeWindowsJson(raw: String): List<KeepAwakeWindow> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return DEFAULT_AC_KEEP_AWAKE_WINDOWS
            return runCatching {
                storageJsonFormat.parseToJsonElement(trimmed).jsonArray.mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val label = obj["label"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val startMinutes = (obj["startMinutes"] ?: obj["start_minutes"])
                        ?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    val endMinutes = (obj["endMinutes"] ?: obj["end_minutes"])
                        ?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    val enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
                    KeepAwakeWindow(
                        id = id,
                        label = label,
                        startMinutes = startMinutes,
                        endMinutes = endMinutes,
                        enabled = enabled,
                    ).normalized()
                }
            }.getOrElse { DEFAULT_AC_KEEP_AWAKE_WINDOWS }
        }
    }
}
