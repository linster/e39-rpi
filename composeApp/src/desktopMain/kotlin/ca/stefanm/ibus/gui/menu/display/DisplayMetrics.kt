package ca.stefanm.ibus.gui.menu.display

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Target physical displays the HMI runs on (#88).
 *
 * [widthPx] × [heightPx] is the real device's screen size (null for [CUSTOM],
 * which uses `E39Config.WindowManagerConfig.hmiWindowSize`).
 */
enum class DisplayProfile(
    val label: String,
    val widthPx: Int?,
    val heightPx: Int?,
    /** Recommended UI scale on the real hardware relative to the 400×234 1× baseline. */
    val defaultUiScale: Float,
    /** Comfortable default zoom on a 1× DPI laptop when previewing this device. */
    val defaultDevZoom: Float,
) {
    E39("E39 BMBT (400×234)", 400, 234, defaultUiScale = 1.0f, defaultDevZoom = 2.0f),
    VOLVO_P2("Volvo P2 4\" LCD (800×480)", 800, 480, defaultUiScale = 2.0f, defaultDevZoom = 1.0f),
    CARDPUTER_ZERO("Cardputer Zero 1.9\" (320×170)", 320, 170, defaultUiScale = 0.75f, defaultDevZoom = 2.0f),
    HDMI_720P("HDMI 720p (1280×720)", 1280, 720, defaultUiScale = 2.5f, defaultDevZoom = 1.0f),
    HDMI_1080P("HDMI 1080p (1920×1080)", 1920, 1080, defaultUiScale = 3.0f, defaultDevZoom = 0.75f),
    SURFACE_RT("Surface RT (1366×768)", 1366, 768, defaultUiScale = 2.5f, defaultDevZoom = 0.75f),
    CUSTOM("Custom (HmiWindowSize)", null, null, defaultUiScale = 1.0f, defaultDevZoom = 1.0f);

    companion object {
        fun fromConfig(name: String?): DisplayProfile =
            entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) } ?: CUSTOM
    }
}

/** Broad layout bucket for responsive tweaks (e.g. side-pane width on tiny screens). */
enum class DisplayLayoutClass {
    /** Very small screens such as Cardputer Zero 320×170. */
    COMPACT,
    /** Standard car screens (E39 400×234, Volvo P2 800×480). */
    STANDARD,
    /** Large external displays (HDMI 720p/1080p). */
    WIDE,
}

/**
 * Resolved display geometry and scaling for the HMI window (#88).
 *
 * Separating [profile], target physical pixels, [uiScale], and [devZoom] lets
 * the same canonical 1× UI (`400 × 234 dp` baseline) scale cleanly across E39,
 * Volvo P2, Cardputer Zero LCD, HDMI monitors, QEMU, and 1× DPI laptop dev.
 */
data class DisplayMetrics(
    val profile: DisplayProfile,
    /** Physical pixels of the target device screen (or custom window before [devZoom]). */
    val targetWidthPx: Int,
    val targetHeightPx: Int,
    /** Scale factor from canonical 1× HMI dp to target device pixels (e.g. 0.75, 1.0, 2.0, 3.0). */
    val uiScale: Float,
    /** Extra desktop-only magnification so small targets (400×234, 320×170) are readable on a laptop. */
    val devZoom: Float,
    /** Window size to open on desktop (`target * devZoom`), in dp. */
    val windowSize: DpSize,
    /** Canonical logical viewport size inside the HMI (`target / uiScale`). */
    val logicalSize: DpSize,
    /** Effective Compose density multiplier relative to OS density (`uiScale * devZoom`, for #133). */
    val effectiveDensityScale: Float,
    /** Shared map tile size in logical dp (consumed by #134). */
    val mapTileSizeDp: Dp,
    val layoutClass: DisplayLayoutClass,
    val isKiosk: Boolean,
) {
    companion object {
        const val BASELINE_WIDTH = 400f
        const val BASELINE_HEIGHT = 234f
        const val DEFAULT_TILE_SIZE_DP = 256f
        val DEV_ZOOM_PRESETS = listOf(1.0f, 1.5f, 2.0f, 3.0f)

        /**
         * Auto-compute a clean UI scale from actual screen pixels (used in kiosk mode,
         * e.g. when Cardputer Zero restarts X on HDMI hotplug, or for [DisplayProfile.CUSTOM]).
         */
        fun autoUiScale(widthPx: Int, heightPx: Int): Float {
            if (widthPx <= 0 || heightPx <= 0) return 1.0f
            val raw = min(widthPx / BASELINE_WIDTH, heightPx / BASELINE_HEIGHT)
            return when {
                raw < 0.85f -> 0.75f
                raw < 1.35f -> 1.0f
                raw < 1.85f -> 1.5f
                raw < 2.35f -> 2.0f
                raw < 2.85f -> 2.5f
                raw < 3.5f -> 3.0f
                else -> 4.0f
            }
        }

        fun layoutClassFor(widthPx: Int, heightPx: Int): DisplayLayoutClass = when {
            widthPx < 380 || heightPx < 200 -> DisplayLayoutClass.COMPACT
            widthPx >= 1000 && heightPx >= 600 -> DisplayLayoutClass.WIDE
            else -> DisplayLayoutClass.STANDARD
        }

        /**
         * Resolve [DisplayMetrics] for either kiosk mode (actual screen pixels, no dev zoom)
         * or desktop developer mode (chosen [profile] + [customSize] + [devZoom]).
         */
        fun resolve(
            profile: DisplayProfile,
            customSize: Pair<Int, Int>,
            devZoom: Float = 1.0f,
            isKiosk: Boolean = false,
            actualScreenPx: Pair<Int, Int>? = null,
            uiScaleOverride: Float? = null,
        ): DisplayMetrics {
            val (targetW, targetH) = when {
                isKiosk && actualScreenPx != null && actualScreenPx.first > 0 && actualScreenPx.second > 0 ->
                    actualScreenPx
                profile.widthPx != null && profile.heightPx != null ->
                    profile.widthPx to profile.heightPx
                else ->
                    customSize.first.coerceAtLeast(160) to customSize.second.coerceAtLeast(120)
            }

            val uiScale = (uiScaleOverride?.takeIf { it > 0f } ?: when {
                isKiosk && actualScreenPx != null -> autoUiScale(targetW, targetH)
                profile != DisplayProfile.CUSTOM -> profile.defaultUiScale
                else -> autoUiScale(targetW, targetH)
            }).coerceIn(0.5f, 4.0f)

            val zoom = if (isKiosk) 1.0f else devZoom.coerceIn(0.5f, 4.0f)
            val winW = (targetW * zoom).roundToInt().coerceAtLeast(160)
            val winH = (targetH * zoom).roundToInt().coerceAtLeast(120)

            return DisplayMetrics(
                profile = profile,
                targetWidthPx = targetW,
                targetHeightPx = targetH,
                uiScale = uiScale,
                devZoom = zoom,
                windowSize = DpSize(winW.dp, winH.dp),
                logicalSize = DpSize((targetW / uiScale).dp, (targetH / uiScale).dp),
                effectiveDensityScale = uiScale * zoom,
                mapTileSizeDp = DEFAULT_TILE_SIZE_DP.dp,
                layoutClass = layoutClassFor(targetW, targetH),
                isKiosk = isKiosk,
            )
        }

        val DEFAULT = resolve(DisplayProfile.CUSTOM, 800 to 468, devZoom = 1.0f, isKiosk = false)
    }
}

val LocalDisplayMetrics = compositionLocalOf { DisplayMetrics.DEFAULT }
