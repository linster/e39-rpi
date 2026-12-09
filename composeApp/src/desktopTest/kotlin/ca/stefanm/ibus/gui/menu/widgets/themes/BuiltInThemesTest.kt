package ca.stefanm.ibus.gui.menu.widgets.themes

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeColorMath
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeColorRole
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeColorRole.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The built-in themes' colours and canonical 1× measurements. */
class BuiltInThemesTest {

    private val shared = mapOf(
        SELECTED_COLOR to "#F0BDB0FF",
        CHIP_HIGHLIGHTS to "#FFFFFFFF",
        TEXT_WHITE to "#FFFFFFFF",
        TEXT_BLUE_LIGHT to "#0000FFFF",
        TEXT_BLUE_DARK to "#0000FFFF",
        TEXT_RED to "#FF0000FF",
        STATUS_CHIP_WARNING_BG to "#F0AD00FF",
        STATUS_CHIP_WARNING_FG to "#000000FF",
        STATUS_CHIP_CRITICAL_BG to "#C62828FF",
        STATUS_CHIP_CRITICAL_FG to "#FFFFFFFF",
    )

    private val bmwBlue = shared + mapOf(
        MENU_BACKGROUND to "#30486BFF",
        TEXT_MENU_COLOR_ACCENT to "#E5FFFFFF",
        CHIP_COLOR to "#79B5DCFF",
        SIDE_MENU_BORDER to "#3D70B0FF",
        HEADER_FONT to "#E5FFFFFF",
        GRADIENT_EDGE to "#4480C0FF",
        GRADIENT_CENTER to "#3D70B0FF",
        EDGE_HIGHLIGHT to "#568BBFFF",
        STATUS_CHIP_NORMAL_BG to "#30486BFF",
        STATUS_CHIP_NORMAL_FG to "#E5FFFFFF",
        STATUS_CHIP_ACCENT_BG to "#79B5DCFF",
        STATUS_CHIP_ACCENT_FG to "#000000FF",
    )

    private val revolutionOrange = shared + mapOf(
        MENU_BACKGROUND to "#AD6500FF",
        TEXT_MENU_COLOR_ACCENT to "#FFFFE5FF",
        CHIP_COLOR to "#DA9A51FF",
        SIDE_MENU_BORDER to "#E98906FF",
        HEADER_FONT to "#E5FFFFFF",
        GRADIENT_EDGE to "#F9940BFF",
        GRADIENT_CENTER to "#E98906FF",
        EDGE_HIGHLIGHT to "#B17E43FF",
        STATUS_CHIP_NORMAL_BG to "#AD6500FF",
        STATUS_CHIP_NORMAL_FG to "#E5FFFFFF",
        STATUS_CHIP_ACCENT_BG to "#DA9A51FF",
        STATUS_CHIP_ACCENT_FG to "#000000FF",
    )

    private val gooseGreen = shared + mapOf(
        MENU_BACKGROUND to "#005229FF",
        TEXT_MENU_COLOR_ACCENT to "#E5FFE5FF",
        CHIP_COLOR to "#009A51FF",
        SIDE_MENU_BORDER to "#006635FF",
        HEADER_FONT to "#E5FFE5FF",
        GRADIENT_EDGE to "#007B41FF",
        GRADIENT_CENTER to "#00703BFF",
        EDGE_HIGHLIGHT to "#00542CFF",
        STATUS_CHIP_NORMAL_BG to "#005229FF",
        STATUS_CHIP_NORMAL_FG to "#E5FFE5FF",
        STATUS_CHIP_ACCENT_BG to "#009A51FF",
        STATUS_CHIP_ACCENT_FG to "#000000FF",
    )

    private fun assertColours(expected: Map<ThemeColorRole, String>, theme: Theme) {
        assertEquals(theme.configFileName, expected, ThemeColorRole.colorsOf(theme).mapValues { ThemeColorMath.toHex(it.value) })
        // The gradient is edge, center, edge.
        val gradient = theme.centerGradientWithEdgeHighlight.backgroundGradientColorList
        assertEquals(3, gradient.size)
        assertEquals(gradient[0], gradient[2])
    }

    private fun assertCanonicalMeasurements(theme: Theme) {
        assertEquals(Theme.MenuItemMeasurements(8F, 4F, 15.sp), theme.bigItem)
        assertEquals(Theme.MenuItemMeasurements(6F, 3F, 12.sp), theme.smallItem)
        assertEquals(9.sp, theme.hmiHeaderFooter.fontSize)
        assertEquals(Theme.HmiHeaderFooter.HeaderPadding(6.dp, 6.dp, 4.dp, 4.dp), theme.hmiHeaderFooter.headerPadding)
        assertEquals(2.dp, theme.centerGradientWithEdgeHighlight.edgeHighlightHeight)
    }

    @Test
    fun bmwBlue() {
        val theme = Themes.BmwBlue.theme
        assertColours(bmwBlue, theme)
        assertCanonicalMeasurements(theme)
        assertEquals("BmwBlue" to "BMW Blue", theme.configFileName to theme.friendlyName)
    }

    @Test
    fun revolutionOrange() {
        val theme = Themes.RevolutionOrange.theme
        assertColours(revolutionOrange, theme)
        assertCanonicalMeasurements(theme)
        assertEquals("RevolutionOrange" to "Revolution Orange", theme.configFileName to theme.friendlyName)
    }

    /** The themes made in the Theme Designer and shipped in the jar (resources/themes/). */
    @Test
    fun bundledThemes() {
        assertEquals(
            listOf("BmwBlue", "RevolutionOrange", "GooseGreen", "JessPurple", "FormulaBrown", "CheyenneTeal"),
            Themes.builtInSchemes.map { it.name }
        )
        val expected = mapOf(
            "JessPurple" to ("Jess Purple" to "#3A015CFF"),
            "FormulaBrown" to ("Formula Brown" to "#4D2A1CFF"),
            "CheyenneTeal" to ("Cheyenne Teal" to "#225550FF"),
        )
        Themes.bundledSchemes.forEach { scheme ->
            val (friendly, background) = expected.getValue(scheme.name)
            assertEquals(friendly, scheme.friendlyName)
            assertEquals(background, ThemeColorMath.toHex(scheme.colors.getValue(MENU_BACKGROUND)))
            assertCanonicalMeasurements(scheme.theme)
            assertEquals(scheme.name to friendly, scheme.theme.configFileName to scheme.theme.friendlyName)
        }
        // One theme per scheme.
        assertEquals(Themes.builtInSchemes.size, Themes.builtInThemes.size)
        Themes.builtInSchemes.forEach { scheme ->
            assertTrue(scheme.name, Themes.builtInThemes.contains(scheme.theme))
        }
    }

    @Test
    fun gooseGreen() {
        val theme = Themes.GooseGreen.theme
        assertColours(gooseGreen, theme)
        assertCanonicalMeasurements(theme)
        assertEquals("GooseGreen" to "Goose Green", theme.configFileName to theme.friendlyName)
    }
}
