package ca.stefanm.ibus.gui.menu.widgets.bottombar.chips

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.widgets.themes.Theme
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.resources.Res
import ca.stefanm.ibus.resources.status_chip_airplane
import ca.stefanm.ibus.resources.status_chip_battery
import ca.stefanm.ibus.resources.status_chip_battery_charging
import ca.stefanm.ibus.resources.status_chip_hdmi
import ca.stefanm.ibus.resources.status_chip_info
import ca.stefanm.ibus.resources.status_chip_keyboard
import ca.stefanm.ibus.resources.status_chip_mute
import ca.stefanm.ibus.resources.status_chip_usb
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

data class ResolvedChipColors(
    val background: Color,
    val foreground: Color,
    val border: Color,
)

/** Resolve a [StatusChipTone] against [theme]'s overridable `statusChipColors` and border roles. */
fun resolveStatusChipColors(tone: StatusChipTone, theme: Theme): ResolvedChipColors {
    val statusChipColors = theme.statusChipColors
    val edge = theme.centerGradientWithEdgeHighlight.edgeHighlightColor
    val highlight = theme.colors.chipHighlights
    return when (tone) {
        StatusChipTone.NORMAL -> ResolvedChipColors(statusChipColors.normalBg, statusChipColors.normalFg, edge)
        StatusChipTone.ACCENT -> ResolvedChipColors(statusChipColors.accentBg, statusChipColors.accentFg, highlight)
        StatusChipTone.WARNING -> ResolvedChipColors(statusChipColors.warningBg, statusChipColors.warningFg, highlight)
        StatusChipTone.CRITICAL -> ResolvedChipColors(statusChipColors.criticalBg, statusChipColors.criticalFg, highlight)
    }
}

/** Map a [StatusChipIcon] to its monochrome SVG drawable resource (`drawable/status-chip-*.svg`). */
fun statusChipIconDrawable(icon: StatusChipIcon): DrawableResource = when (icon) {
    StatusChipIcon.BATTERY -> Res.drawable.status_chip_battery
    StatusChipIcon.BATTERY_CHARGING -> Res.drawable.status_chip_battery_charging
    StatusChipIcon.KEYBOARD -> Res.drawable.status_chip_keyboard
    StatusChipIcon.HDMI -> Res.drawable.status_chip_hdmi
    StatusChipIcon.USB -> Res.drawable.status_chip_usb
    StatusChipIcon.AIRPLANE -> Res.drawable.status_chip_airplane
    StatusChipIcon.MUTE -> Res.drawable.status_chip_mute
    StatusChipIcon.INFO -> Res.drawable.status_chip_info
}

@Composable
fun BottomBarStatusChipStrip(
    chips: List<StatusChip>,
    layoutClass: DisplayLayoutClass,
    modifier: Modifier = Modifier,
) {
    if (chips.isEmpty()) return
    val spacing = if (layoutClass == DisplayLayoutClass.COMPACT) 3.dp else 4.dp
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        chips.forEach { chip ->
            BottomBarStatusChipPill(chip = chip, layoutClass = layoutClass)
        }
    }
}

@Composable
fun BottomBarStatusChipPill(
    chip: StatusChip,
    layoutClass: DisplayLayoutClass,
    modifier: Modifier = Modifier,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val resolved = resolveStatusChipColors(chip.tone, theme)
    val compact = layoutClass == DisplayLayoutClass.COMPACT
    val horizontalPadding = if (compact) 3.dp else 4.dp
    val verticalPadding = if (compact) 0.5.dp else 1.dp
    val fontSize = if (compact) 7.5.sp else 8.sp
    val iconSize = if (compact) 8.dp else 9.dp
    val shape = RoundedCornerShape(3.dp)

    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                contentDescription = chip.contentDescription
            }
            .background(resolved.background, shape)
            .border(1.dp, resolved.border, shape)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (chip.icon != null) {
            StatusChipGlyph(
                icon = chip.icon,
                tint = resolved.foreground,
                modifier = Modifier.size(iconSize),
            )
        }
        if (chip.label.isNotEmpty()) {
            Text(
                text = chip.label,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                color = resolved.foreground,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun StatusChipGlyph(
    icon: StatusChipIcon,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(statusChipIconDrawable(icon)),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        colorFilter = ColorFilter.tint(tint, BlendMode.SrcIn),
        modifier = modifier,
    )
}
