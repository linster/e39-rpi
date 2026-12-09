package ca.stefanm.ibus.gui.menu.widgets.themes


import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeColorMath
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeColorRole
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeColorRole.*


/**
 * A theme's colours, written once: its [theme] pairs those colours with the
 * canonical 1× measurements in [Themes.make] (display scaling is handled by
 * `LocalDensity` via `DisplayMetrics`, #88 / #133). Built in ([Themes]) or
 * from a theme file ([ThemeFiles]).
 *
 * [name] is the theme's configFileName (e.g. "BmwBlue"); a theme file with a
 * built-in scheme's name replaces it.
 */
data class ThemeScheme(
    val name: String,
    val friendlyName: String,
    val colors: Map<ThemeColorRole, Color>,
) {
    init {
        require(NAME.matches(name)) { "A theme's name is letters and digits, starting with a letter: \"$name\"" }
        require(friendlyName.isNotBlank()) { "A theme needs a friendly name" }
        val missing = ThemeColorRole.entries - colors.keys
        require(missing.isEmpty()) { "Theme $name has no colour for ${missing.joinToString { it.key }}" }
    }

    val theme: Theme get() = Themes.make(name, friendlyName, colors)

    companion object {
        val NAME = Regex("[A-Za-z][A-Za-z0-9]*")

        /**
         * A name from a friendly one: its letters and digits, each word
         * capitalised ("Jess Purple": "JessPurple"); null with none.
         */
        fun nameFor(friendlyName: String): String? =
            friendlyName.split(Regex("[^A-Za-z0-9]+"))
                .filter { it.isNotEmpty() }
                .joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
                .dropWhile { it.isDigit() }
                .takeIf { it.isNotEmpty() }
    }
}

object Themes {

    const val DEFAULT_THEME_NAME = "BmwBlue"

    /** Default semantic warning/critical chip colours (overridable per theme). */
    val DEFAULT_STATUS_CHIP_WARNING_BG = Color(0xFFF0AD00)
    val DEFAULT_STATUS_CHIP_WARNING_FG = Color.Black
    val DEFAULT_STATUS_CHIP_CRITICAL_BG = Color(0xFFC62828)
    val DEFAULT_STATUS_CHIP_CRITICAL_FG = Color.White

    /**
     * Pick a legible foreground for an accent status chip drawn on [accentBg]:
     * prefer the theme's own [menuBackground] or [textWhite] when WCAG AA
     * contrast (>= 4.5:1) holds; otherwise pick black or white by higher contrast.
     */
    fun bestAccentForeground(accentBg: Color, menuBackground: Color, textWhite: Color = Color.White): Color {
        if (ThemeColorMath.contrast(menuBackground, accentBg) >= ThemeColorMath.MIN_CONTRAST) {
            return menuBackground
        }
        if (ThemeColorMath.contrast(textWhite, accentBg) >= ThemeColorMath.MIN_CONTRAST) {
            return textWhite
        }
        return if (ThemeColorMath.contrast(Color.Black, accentBg) >= ThemeColorMath.contrast(textWhite, accentBg)) {
            Color.Black
        } else {
            textWhite
        }
    }

    /**
     * Derive default bottom-bar status chip colours from a theme's base roles.
     * Used for built-in schemes and for backwards compatibility when older
     * `.conf` theme files omit `statusChip*` keys.
     */
    fun defaultStatusChipColors(baseColors: Map<ThemeColorRole, Color>): Map<ThemeColorRole, Color> {
        val menuBg = baseColors.getValue(MENU_BACKGROUND)
        val headerFg = baseColors.getValue(HEADER_FONT)
        val chipBg = baseColors.getValue(CHIP_COLOR)
        val textWhite = baseColors[TEXT_WHITE] ?: Color.White
        return mapOf(
            STATUS_CHIP_NORMAL_BG to menuBg,
            STATUS_CHIP_NORMAL_FG to headerFg,
            STATUS_CHIP_ACCENT_BG to chipBg,
            STATUS_CHIP_ACCENT_FG to bestAccentForeground(chipBg, menuBg, textWhite),
            STATUS_CHIP_WARNING_BG to DEFAULT_STATUS_CHIP_WARNING_BG,
            STATUS_CHIP_WARNING_FG to DEFAULT_STATUS_CHIP_WARNING_FG,
            STATUS_CHIP_CRITICAL_BG to DEFAULT_STATUS_CHIP_CRITICAL_BG,
            STATUS_CHIP_CRITICAL_FG to DEFAULT_STATUS_CHIP_CRITICAL_FG,
        )
    }

    private fun withChipDefaults(colors: Map<ThemeColorRole, Color>): Map<ThemeColorRole, Color> =
        defaultStatusChipColors(colors) + colors

    /** Every built-in theme shares these. */
    private val shared = mapOf(
        SELECTED_COLOR to Color(240, 189, 176, 255),
        CHIP_HIGHLIGHTS to Color.White,
        TEXT_WHITE to Color.White,
        TEXT_BLUE_LIGHT to Color.Blue,
        TEXT_BLUE_DARK to Color.Blue,
        TEXT_RED to Color.Red,
    )

    val BmwBlue = ThemeScheme("BmwBlue", "BMW Blue", withChipDefaults(shared + mapOf(
        MENU_BACKGROUND to Color(48, 72, 107, 255),
        TEXT_MENU_COLOR_ACCENT to Color(229, 255, 255, 255),
        CHIP_COLOR to Color(121, 181, 220, 255),
        SIDE_MENU_BORDER to Color(61, 112, 176, 255),
        HEADER_FONT to Color(229, 255, 255, 255),
        GRADIENT_EDGE to Color(68, 128, 192, 255),
        GRADIENT_CENTER to Color(61, 112, 176, 255),
        EDGE_HIGHLIGHT to Color(86, 139, 191, 255),
    )))

    val RevolutionOrange = ThemeScheme("RevolutionOrange", "Revolution Orange", withChipDefaults(shared + mapOf(
        MENU_BACKGROUND to Color(173, 101, 0, 255),
        TEXT_MENU_COLOR_ACCENT to Color(255, 255, 229, 255),
        CHIP_COLOR to Color(218, 154, 81, 255),
        SIDE_MENU_BORDER to Color(233, 137, 6, 255),
        HEADER_FONT to Color(229, 255, 255, 255),
        GRADIENT_EDGE to Color(249, 148, 11, 255),
        GRADIENT_CENTER to Color(233, 137, 6, 255),
        EDGE_HIGHLIGHT to Color(177, 126, 67, 255),
    )))

    val GooseGreen = ThemeScheme("GooseGreen", "Goose Green", withChipDefaults(shared + mapOf(
        MENU_BACKGROUND to Color(0, 82, 41, 255),
        TEXT_MENU_COLOR_ACCENT to Color(229, 255, 229, 255),
        CHIP_COLOR to Color(0, 154, 81, 255),
        SIDE_MENU_BORDER to Color(0, 102, 53, 255),
        HEADER_FONT to Color(229, 255, 229, 255),
        GRADIENT_EDGE to Color(0, 123, 65, 255),
        GRADIENT_CENTER to Color(0, 112, 59, 255),
        EDGE_HIGHLIGHT to Color(0, 84, 44, 255),
    )))

    /**
     * Themes made in the Theme Designer and shipped in the jar, as theme files
     * (resources/themes/), so a fresh install has them. Edit them in the
     * designer and save over the file here.
     */
    private val bundledFiles = listOf("JessPurple", "FormulaBrown", "CheyenneTeal")

    val bundledSchemes: List<ThemeScheme> = bundledFiles.map { name ->
        val path = "/themes/$name.${ThemeFiles.EXTENSION}"
        val text = Themes::class.java.getResource(path)?.readText() ?: error("No $path in the jar")
        ThemeFiles.parse(text).also { require(it.name == name) { "$path is the theme ${it.name}" } }
    }

    val builtInSchemes = listOf(BmwBlue, RevolutionOrange, GooseGreen) + bundledSchemes

    fun themesOf(schemes: List<ThemeScheme>): List<Theme> = schemes.map { it.theme }

    val builtInThemes: List<Theme> = themesOf(builtInSchemes)

    /** A theme from its colours (every [ThemeColorRole]) and canonical 1× measurements. */
    fun make(configFileName: String, friendlyName: String, colors: Map<ThemeColorRole, Color>): Theme {
        fun get(role: ThemeColorRole) = colors[role] ?: error("$configFileName has no ${role.key}")
        return Theme(
            configFileName = configFileName,
            friendlyName = friendlyName,
            colors = Theme.Colors(
                menuBackground = get(MENU_BACKGROUND),
                textMenuColorAccent = get(TEXT_MENU_COLOR_ACCENT),
                selectedColor = get(SELECTED_COLOR),
                TEXT_WHITE = get(TEXT_WHITE),
                TEXT_BLUE_LIGHT = get(TEXT_BLUE_LIGHT),
                TEXT_BLUE_DARK = get(TEXT_BLUE_DARK),
                TEXT_RED = get(TEXT_RED),
                chipColor = get(CHIP_COLOR),
                chipHighlights = get(CHIP_HIGHLIGHTS),
                sideMenuBorder = get(SIDE_MENU_BORDER),
            ),
            smallItem = Theme.MenuItemMeasurements.SMALL,
            bigItem = Theme.MenuItemMeasurements.BIG,
            hmiHeaderFooter = Theme.HmiHeaderFooter(
                fontSize = Theme.HmiHeaderFooter.DefaultFontSize,
                fontColor = get(HEADER_FONT),
                headerPadding = Theme.HmiHeaderFooter.DefaultHeaderPadding,
            ),
            centerGradientWithEdgeHighlight = Theme.CenterGradientWithEdgeHighlight(
                backgroundGradientColorList = listOf(get(GRADIENT_EDGE), get(GRADIENT_CENTER), get(GRADIENT_EDGE)),
                edgeHighlightColor = get(EDGE_HIGHLIGHT),
                edgeHighlightHeight = Theme.CenterGradientWithEdgeHighlight.DefaultEdgeHighlightHeight,
            ),
            statusChipColors = Theme.StatusChipColors(
                normalBg = get(STATUS_CHIP_NORMAL_BG),
                normalFg = get(STATUS_CHIP_NORMAL_FG),
                accentBg = get(STATUS_CHIP_ACCENT_BG),
                accentFg = get(STATUS_CHIP_ACCENT_FG),
                warningBg = get(STATUS_CHIP_WARNING_BG),
                warningFg = get(STATUS_CHIP_WARNING_FG),
                criticalBg = get(STATUS_CHIP_CRITICAL_BG),
                criticalFg = get(STATUS_CHIP_CRITICAL_FG),
            ),
        )
    }
}

data class Theme(
    val configFileName : String,
    val friendlyName : String,
    val colors: Colors,
    val smallItem: MenuItemMeasurements,
    val bigItem: MenuItemMeasurements,
    val hmiHeaderFooter: HmiHeaderFooter,
    val centerGradientWithEdgeHighlight: CenterGradientWithEdgeHighlight,
    val statusChipColors: StatusChipColors = StatusChipColors(
        normalBg = colors.menuBackground,
        normalFg = hmiHeaderFooter.fontColor,
        accentBg = colors.chipColor,
        accentFg = Themes.bestAccentForeground(colors.chipColor, colors.menuBackground, colors.TEXT_WHITE),
        warningBg = Themes.DEFAULT_STATUS_CHIP_WARNING_BG,
        warningFg = Themes.DEFAULT_STATUS_CHIP_WARNING_FG,
        criticalBg = Themes.DEFAULT_STATUS_CHIP_CRITICAL_BG,
        criticalFg = Themes.DEFAULT_STATUS_CHIP_CRITICAL_FG,
    ),
) {
    data class StatusChipColors(
        val normalBg: Color,
        val normalFg: Color,
        val accentBg: Color,
        val accentFg: Color,
        val warningBg: Color,
        val warningFg: Color,
        val criticalBg: Color,
        val criticalFg: Color,
    )
    data class Colors(
        val menuBackground: Color,

        val textMenuColorAccent: Color = Color(229, 255, 255, 255),

        /** The selection color of the highlighted item */
        val selectedColor: Color,

        val TEXT_WHITE: Color = Color.White,
        val TEXT_BLUE_LIGHT: Color = Color.Blue,
        val TEXT_BLUE_DARK: Color = Color.Blue,
        val TEXT_RED: Color = Color.Red,

        val chipColor : Color,
        val chipHighlights : Color,

        // Usually the center of the edge highlight
        val sideMenuBorder : Color

    )

    data class HmiHeaderFooter(
        val fontSize : TextUnit,
        val fontColor : Color,
        val headerPadding: HeaderPadding
    ) {

        data class HeaderPadding(
            val start : Dp,
            val end : Dp,
            val top : Dp,
            val bottom : Dp
        )

        companion object {
            val DefaultFontSize = 9.sp

            val DefaultHeaderPadding = HeaderPadding(
                start = 6.dp,
                end = 6.dp,
                top = 4.dp,
                bottom = 4.dp
            )
        }
    }

    data class MenuItemMeasurements(
        val chipWidth: Float,
        val highlightWidth: Float,
        val fontSize: TextUnit
    ) {
        companion object {
            // Canonical 1× (400×234 dp baseline); LocalDensity scales to the target display.
            val BIG = MenuItemMeasurements(
                chipWidth = 8.0F,
                highlightWidth = 4.0F,
                fontSize = 15.sp
            )
            val SMALL = MenuItemMeasurements(
                chipWidth = 6.0F,
                highlightWidth = 3.0F,
                fontSize = 12.sp
            )
        }
    }

    data class CenterGradientWithEdgeHighlight(
        val backgroundGradientColorList: List<Color>,
        val edgeHighlightColor: Color,
        val edgeHighlightHeight: Dp
    ) {
        companion object {
            val DefaultEdgeHighlightHeight = 2.dp
        }
    }
}
