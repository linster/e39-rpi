package ca.stefanm.ibus.gui.menu.widgets.bottombar.chips

import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeColorRole
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BottomBarStatusChipTest {

    private class FakeProvider(
        override val id: String,
        override val priority: Int,
        private val supported: Set<MachineType> = MachineType.entries.toSet(),
        initial: StatusChip? = null,
    ) : BottomBarStatusChipProvider {
        val mutable = MutableStateFlow(initial)
        override val chip: StateFlow<StatusChip?> = mutable
        override fun supportedOn(machineType: MachineType): Boolean = machineType in supported
    }

    @Test
    fun ordersByPriorityThenIdAndOmitsNullChips() = runTest(UnconfinedTestDispatcher()) {
        val pBat = FakeProvider(
            "battery", 90,
            initial = StatusChip("battery", 90, "82%", StatusChipIcon.BATTERY, StatusChipTone.NORMAL),
        )
        val pModB = FakeProvider(
            "mod_b", 10,
            initial = StatusChip("mod_b", 10, "SYM", StatusChipIcon.KEYBOARD, StatusChipTone.ACCENT),
        )
        val pModA = FakeProvider(
            "mod_a", 10,
            initial = StatusChip("mod_a", 10, "FN", StatusChipIcon.KEYBOARD, StatusChipTone.ACCENT),
        )
        val pHidden = FakeProvider("mute", 35, initial = null)

        val reg = BottomBarStatusChipRegistry(
            providers = setOf(pBat, pModB, pModA, pHidden),
            machineTypeProvider = { MachineType.CARDPUTER_ZERO },
            scope = backgroundScope,
        )

        assertEquals(listOf("mod_a", "mod_b", "battery"), reg.activeChips.value.map { it.id })

        // Dynamic updates propagate immediately.
        pHidden.mutable.value = StatusChip("mute", 35, "MUTE", StatusChipIcon.MUTE, StatusChipTone.WARNING)
        assertEquals(listOf("mod_a", "mod_b", "mute", "battery"), reg.activeChips.value.map { it.id })

        pModA.mutable.value = null
        assertEquals(listOf("mod_b", "mute", "battery"), reg.activeChips.value.map { it.id })
    }

    @Test
    fun filtersProvidersByMachineType() = runTest(UnconfinedTestDispatcher()) {
        val cardputerOnly = FakeProvider(
            "battery", 90,
            supported = setOf(MachineType.CARDPUTER_ZERO),
            initial = StatusChip("battery", 90, "82%", StatusChipIcon.BATTERY, StatusChipTone.NORMAL),
        )
        val universal = FakeProvider(
            "info", 50,
            supported = MachineType.entries.toSet(),
            initial = StatusChip("info", 50, "OK", StatusChipIcon.INFO, StatusChipTone.NORMAL),
        )

        val regE39 = BottomBarStatusChipRegistry(
            providers = setOf(cardputerOnly, universal),
            machineTypeProvider = { MachineType.E39 },
            scope = backgroundScope,
        )
        assertEquals(listOf("info"), regE39.activeChips.value.map { it.id })
        assertFalse(regE39.providerSnapshots.value.single { it.id == "battery" }.supportedOnCurrentMachine)

        regE39.setMachineTypeOverride(MachineType.CARDPUTER_ZERO)
        assertEquals(listOf("info", "battery"), regE39.activeChips.value.map { it.id })
        assertTrue(regE39.providerSnapshots.value.single { it.id == "battery" }.supportedOnCurrentMachine)
    }

    @Test
    fun debugOverridesAddReplaceRemoveAndClear() = runTest(UnconfinedTestDispatcher()) {
        val provider = FakeProvider(
            "battery", 90,
            initial = StatusChip("battery", 90, "82%", StatusChipIcon.BATTERY, StatusChipTone.NORMAL),
        )
        val reg = BottomBarStatusChipRegistry(
            providers = setOf(provider),
            machineTypeProvider = { MachineType.CARDPUTER_ZERO },
            scope = backgroundScope,
        )

        // Override existing provider chip + inject new chip.
        reg.setDebugChip(StatusChip("battery", 90, "4%", StatusChipIcon.BATTERY, StatusChipTone.CRITICAL))
        reg.setDebugChip(StatusChip("fn", 10, "FN", StatusChipIcon.KEYBOARD, StatusChipTone.ACCENT))
        assertEquals(listOf("fn" to "FN", "battery" to "4%"), reg.activeChips.value.map { it.id to it.label })

        reg.removeDebugChip("fn")
        assertEquals(listOf("battery" to "4%"), reg.activeChips.value.map { it.id to it.label })

        reg.clearDebugChips()
        assertEquals(listOf("battery" to "82%"), reg.activeChips.value.map { it.id to it.label })
    }

    @Test
    fun compactOverflowPreservesCriticalChipsInDisplayOrder() {
        val fiveChips = listOf(
            StatusChip("fn", 10, "FN", StatusChipIcon.KEYBOARD, StatusChipTone.ACCENT),
            StatusChip("hdmi", 20, "HDMI", StatusChipIcon.HDMI, StatusChipTone.ACCENT),
            StatusChip("usb", 25, "USB", StatusChipIcon.USB, StatusChipTone.NORMAL),
            StatusChip("mute", 35, "MUTE", StatusChipIcon.MUTE, StatusChipTone.WARNING),
            StatusChip("battery", 90, "4%", StatusChipIcon.BATTERY, StatusChipTone.CRITICAL),
        )

        // COMPACT without centerContent: limit 3 -> keeps CRITICAL (battery), WARNING (mute), first ACCENT (fn),
        // then sorts survivors in (priority, id) order: fn, mute, battery!
        val compactNoCenter = StatusChipLayoutPolicy.selectVisibleChips(
            fiveChips, DisplayLayoutClass.COMPACT, hasCenterContent = false,
        )
        assertEquals(listOf("fn", "mute", "battery"), compactNoCenter.visibleChips.map { it.id })
        assertEquals(2, compactNoCenter.overflowCount)
        assertFalse(compactNoCenter.compactDateHidden)

        // COMPACT with centerContent: limit 2 -> keeps CRITICAL (battery) + WARNING (mute) and hides date.
        val compactWithCenter = StatusChipLayoutPolicy.selectVisibleChips(
            fiveChips, DisplayLayoutClass.COMPACT, hasCenterContent = true,
        )
        assertEquals(listOf("mute", "battery"), compactWithCenter.visibleChips.map { it.id })
        assertEquals(3, compactWithCenter.overflowCount)
        assertTrue(compactWithCenter.compactDateHidden)

        // STANDARD without centerContent: limit 4 -> drops only NORMAL (usb), keeps date.
        val standard = StatusChipLayoutPolicy.selectVisibleChips(
            fiveChips, DisplayLayoutClass.STANDARD, hasCenterContent = false,
        )
        assertEquals(listOf("fn", "hdmi", "mute", "battery"), standard.visibleChips.map { it.id })
        assertEquals(1, standard.overflowCount)
        assertFalse(standard.compactDateHidden)

        // WIDE: all 5 visible, zero overflow, date shown.
        val wide = StatusChipLayoutPolicy.selectVisibleChips(
            fiveChips, DisplayLayoutClass.WIDE, hasCenterContent = true,
        )
        assertEquals(5, wide.visibleChips.size)
        assertEquals(0, wide.overflowCount)
        assertFalse(wide.compactDateHidden)
    }

    @Test
    fun resolvesThemeableStatusChipColorsAndCustomOverrides() {
        val blue = Themes.BmwBlue.theme
        val normal = resolveStatusChipColors(StatusChipTone.NORMAL, blue)
        assertEquals(blue.colors.menuBackground, normal.background)
        assertEquals(blue.hmiHeaderFooter.fontColor, normal.foreground)

        val customWarningBg = Color(0xFF123456)
        val customWarningFg = Color(0xFFABCDEF)
        val customTheme = Themes.BmwBlue.copy(
            colors = Themes.BmwBlue.colors + mapOf(
                ThemeColorRole.STATUS_CHIP_WARNING_BG to customWarningBg,
                ThemeColorRole.STATUS_CHIP_WARNING_FG to customWarningFg,
            )
        ).theme
        val warning = resolveStatusChipColors(StatusChipTone.WARNING, customTheme)
        assertEquals(customWarningBg, warning.background)
        assertEquals(customWarningFg, warning.foreground)
    }

    @Test
    fun everyStatusChipIconMapsToDistinctSvgDrawable() {
        val drawables = StatusChipIcon.entries.map { statusChipIconDrawable(it) }
        assertEquals(StatusChipIcon.entries.size, drawables.toSet().size)
    }
}
