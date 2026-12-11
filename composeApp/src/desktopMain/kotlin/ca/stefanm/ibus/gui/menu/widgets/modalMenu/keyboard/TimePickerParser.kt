package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import kotlinx.datetime.LocalTime

/**
 * Quick-insert presets available in `TIME_PICKER` mode on CardputerZero (#156).
 */
internal enum class TimePickerPreset(val label: String) {
    MINUTE_00(":00"),
    MINUTE_15(":15"),
    MINUTE_30(":30"),
    MINUTE_45(":45"),
    MERIDIEM_AM("AM"),
    MERIDIEM_PM("PM"),
    CLEAR("Clear"),
}

private val COLON_TIME_REGEX = Regex("""^(\d{1,2})\s*:\s*(\d{2})(?:\s*([ap]m))?$""", RegexOption.IGNORE_CASE)
private val HOUR_MERIDIEM_REGEX = Regex("""^(\d{1,2})\s*([ap]m)$""", RegexOption.IGNORE_CASE)
private val COMPACT_DIGITS_TIME_REGEX = Regex("""^(\d{3,4})(?:\s*([ap]m))?$""", RegexOption.IGNORE_CASE)
private val TRAILING_MERIDIEM_REGEX = Regex("""\s*[ap]m\s*$""", RegexOption.IGNORE_CASE)
private val HOUR_AND_OPTIONAL_MINUTE_REGEX = Regex("""^(\d{1,2})(?::\d{0,2})?$""")

/**
 * Flexibly parses common 12-hour and 24-hour time strings into a [LocalTime],
 * returning `null` if the string is blank or out of range.
 *
 * Accepted examples:
 * - 24h: `"14:30"`, `"9:05"`, `"00:00"`, `"1430"`, `"930"`
 * - 12h: `"9:30 AM"`, `"9:30pm"`, `"9pm"`, `"12:00 am"`, `"12pm"`, `"930pm"`
 */
internal fun parseFlexibleTime(rawInput: String): LocalTime? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null

    COLON_TIME_REGEX.matchEntire(trimmed)?.let { match ->
        val rawHour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        val meridiem = match.groupValues[3].takeIf { it.isNotEmpty() }?.uppercase()
        return buildValidatedLocalTime(rawHour, minute, meridiem)
    }

    HOUR_MERIDIEM_REGEX.matchEntire(trimmed)?.let { match ->
        val rawHour = match.groupValues[1].toIntOrNull() ?: return null
        val meridiem = match.groupValues[2].uppercase()
        return buildValidatedLocalTime(rawHour, minute = 0, meridiem = meridiem)
    }

    COMPACT_DIGITS_TIME_REGEX.matchEntire(trimmed)?.let { match ->
        val digits = match.groupValues[1]
        val meridiem = match.groupValues[2].takeIf { it.isNotEmpty() }?.uppercase()
        val minutePart = digits.takeLast(2).toIntOrNull() ?: return null
        val hourPart = digits.dropLast(2).toIntOrNull() ?: return null
        return buildValidatedLocalTime(hourPart, minutePart, meridiem)
    }

    return null
}

private fun buildValidatedLocalTime(rawHour: Int, minute: Int, meridiem: String?): LocalTime? {
    if (minute !in 0..59) return null
    val hour24 = when (meridiem) {
        null -> if (rawHour in 0..23) rawHour else return null
        "AM" -> when (rawHour) {
            12 -> 0
            in 1..11 -> rawHour
            else -> return null
        }
        "PM" -> when (rawHour) {
            12 -> 12
            in 1..11 -> rawHour + 12
            else -> return null
        }
        else -> return null
    }
    return LocalTime(hour = hour24, minute = minute)
}

/**
 * Formats a parsed [LocalTime] showing both 24-hour and 12-hour forms,
 * e.g. `"14:30 (2:30 PM)"` or `"09:15 (9:15 AM)"`.
 */
internal fun formatTimePreview(time: LocalTime): String {
    val hour24Text = time.hour.toString().padStart(2, '0')
    val minuteText = time.minute.toString().padStart(2, '0')
    val meridiem = if (time.hour < 12) "AM" else "PM"
    val hour12 = when (val modulo = time.hour % 12) {
        0 -> 12
        else -> modulo
    }
    return "$hour24Text:$minuteText ($hour12:$minuteText $meridiem)"
}

/**
 * Applies a quarter-hour, meridiem, or clear [preset] smartly onto [currentText].
 *
 * - Quarter-hour presets (`:00`, `:15`, `:30`, `:45`) insert or replace the minute component
 *   while preserving any existing hour and `AM`/`PM` suffix (e.g. `"9:00 AM"` + `:30` -> `"9:30 AM"`).
 * - `AM`/`PM` sets or swaps the trailing meridiem (e.g. `"9:30 AM"` + `PM` -> `"9:30 PM"`).
 * - `CLEAR` empties the text field.
 */
internal fun applyTimePreset(currentText: String, preset: TimePickerPreset): String {
    if (preset == TimePickerPreset.CLEAR) return ""

    val trimmed = currentText.trim()
    val existingMeridiem = TRAILING_MERIDIEM_REGEX.find(trimmed)?.value?.trim()?.uppercase()
    val withoutMeridiem = TRAILING_MERIDIEM_REGEX.replace(trimmed, "").trim()

    return when (preset) {
        TimePickerPreset.MERIDIEM_AM, TimePickerPreset.MERIDIEM_PM -> {
            if (withoutMeridiem.isEmpty()) "" else "$withoutMeridiem ${preset.label}"
        }
        TimePickerPreset.MINUTE_00,
        TimePickerPreset.MINUTE_15,
        TimePickerPreset.MINUTE_30,
        TimePickerPreset.MINUTE_45 -> {
            val suffix = existingMeridiem?.let { " $it" } ?: ""
            val hourMatch = HOUR_AND_OPTIONAL_MINUTE_REGEX.matchEntire(withoutMeridiem)
            when {
                withoutMeridiem.isEmpty() -> preset.label
                hourMatch != null -> "${hourMatch.groupValues[1]}${preset.label}$suffix"
                else -> "$withoutMeridiem${preset.label}$suffix"
            }
        }
        TimePickerPreset.CLEAR -> ""
    }
}
