package ca.stefanm.ibus.gui.menu.widgets.bottombar.chips

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import kotlinx.coroutines.flow.StateFlow

/** Visual tone for a [StatusChip]; resolved to themeable colours via `Theme.statusChipColors`. */
enum class StatusChipTone(val severity: Int) {
    NORMAL(0),
    ACCENT(1),
    WARNING(2),
    CRITICAL(3),
}

/** Built-in vector icons drawn via Compose Canvas (no external font glyph dependencies). */
enum class StatusChipIcon {
    BATTERY,
    BATTERY_CHARGING,
    KEYBOARD,
    HDMI,
    USB,
    AIRPLANE,
    MUTE,
    INFO,
}

/**
 * One compact status chip rendered in the bottom bar's right-aligned chip strip
 * (outside `centerContent`, immediately to the left of the date).
 */
data class StatusChip(
    val id: String,
    /** Deterministic left-to-right order (lower first; e.g. 10=modifiers, 20=HDMI/USB, 30=radio/mute, 90=battery). */
    val priority: Int,
    val label: String,
    val icon: StatusChipIcon? = null,
    val tone: StatusChipTone = StatusChipTone.NORMAL,
    val contentDescription: String = label,
)

/**
 * Pluggable contributor to the bottom bar's status chip strip (#142).
 *
 * Feature modules bind implementations via Dagger `@IntoSet` without modifying
 * `BottomBarController` or `BottomBarview.kt`.
 */
interface BottomBarStatusChipProvider {
    val id: String
    val priority: Int
    fun supportedOn(machineType: MachineType): Boolean = true
    /** Current chip to display, or `null` when hidden/inactive. */
    val chip: StateFlow<StatusChip?>
}

/** Result of fitting active chips into the bottom bar for a given [DisplayLayoutClass]. */
data class StatusChipLayoutResult(
    val visibleChips: List<StatusChip>,
    val overflowCount: Int,
    val compactDateHidden: Boolean,
)

/** Pure layout & overflow selection rules for status chips across display sizes. */
object StatusChipLayoutPolicy {

    val DISPLAY_ORDER: Comparator<StatusChip> = compareBy<StatusChip> { it.priority }.thenBy { it.id }

    private val RETENTION_ORDER: Comparator<StatusChip> =
        compareByDescending<StatusChip> { it.tone.severity }
            .thenBy { it.priority }
            .thenBy { it.id }

    fun maxVisibleChips(layoutClass: DisplayLayoutClass, hasCenterContent: Boolean): Int = when (layoutClass) {
        DisplayLayoutClass.COMPACT -> if (hasCenterContent) 2 else 3
        DisplayLayoutClass.STANDARD -> if (hasCenterContent) 3 else 4
        DisplayLayoutClass.WIDE -> 6
    }

    /**
     * Select up to [maxVisibleChips] chips from [chips], preserving the highest-severity
     * tones (`CRITICAL` > `WARNING` > `ACCENT` > `NORMAL`) on overflow, then sorting the
     * surviving chips in deterministic `(priority, id)` display order.
     */
    fun selectVisibleChips(
        chips: List<StatusChip>,
        layoutClass: DisplayLayoutClass,
        hasCenterContent: Boolean,
    ): StatusChipLayoutResult {
        val sorted = chips.sortedWith(DISPLAY_ORDER)
        val limit = maxVisibleChips(layoutClass, hasCenterContent)
        val visible = if (sorted.size <= limit) {
            sorted
        } else {
            sorted.sortedWith(RETENTION_ORDER)
                .take(limit)
                .sortedWith(DISPLAY_ORDER)
        }
        val overflow = (sorted.size - visible.size).coerceAtLeast(0)
        // On 320x170 with active centerContent and a CRITICAL chip, hide the date so
        // time + centerContent + critical chip never collide or clip.
        val hideDate = layoutClass == DisplayLayoutClass.COMPACT &&
            hasCenterContent &&
            visible.any { it.tone == StatusChipTone.CRITICAL }
        return StatusChipLayoutResult(
            visibleChips = visible,
            overflowCount = overflow,
            compactDateHidden = hideDate,
        )
    }
}
