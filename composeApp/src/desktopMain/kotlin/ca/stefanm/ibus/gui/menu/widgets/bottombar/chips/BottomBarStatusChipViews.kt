package ca.stefanm.ibus.gui.menu.widgets.bottombar.chips

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.widgets.themes.Theme
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

data class ResolvedChipColors(
    val background: Color,
    val foreground: Color,
    val border: Color,
)

/** Resolve a [StatusChipTone] against [theme]'s overridable `statusChipColors` and border roles. */
fun resolveStatusChipColors(tone: StatusChipTone, theme: Theme): ResolvedChipColors {
    val sc = theme.statusChipColors
    val edge = theme.centerGradientWithEdgeHighlight.edgeHighlightColor
    val highlight = theme.colors.chipHighlights
    return when (tone) {
        StatusChipTone.NORMAL -> ResolvedChipColors(sc.normalBg, sc.normalFg, edge)
        StatusChipTone.ACCENT -> ResolvedChipColors(sc.accentBg, sc.accentFg, highlight)
        StatusChipTone.WARNING -> ResolvedChipColors(sc.warningBg, sc.warningFg, highlight)
        StatusChipTone.CRITICAL -> ResolvedChipColors(sc.criticalBg, sc.criticalFg, highlight)
    }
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
    val hPad = if (compact) 3.dp else 4.dp
    val vPad = if (compact) 0.5.dp else 1.dp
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
            .padding(horizontal = hPad, vertical = vPad),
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
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = (w * 0.14f).coerceAtLeast(1f)
        when (icon) {
            StatusChipIcon.BATTERY -> {
                // Horizontal battery outline + terminal nub + inner charge block.
                val bodyW = w * 0.82f
                val bodyH = h * 0.62f
                val top = (h - bodyH) / 2f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(0f, top),
                    size = Size(bodyW, bodyH),
                    cornerRadius = CornerRadius(stroke, stroke),
                    style = Stroke(width = stroke),
                )
                drawRect(
                    color = tint,
                    topLeft = Offset(bodyW + stroke * 0.4f, h * 0.34f),
                    size = Size(w * 0.14f, h * 0.32f),
                )
                drawRect(
                    color = tint,
                    topLeft = Offset(stroke * 1.3f, top + stroke * 1.3f),
                    size = Size((bodyW - stroke * 2.6f).coerceAtLeast(1f), (bodyH - stroke * 2.6f).coerceAtLeast(1f)),
                )
            }
            StatusChipIcon.BATTERY_CHARGING -> {
                // Lightning bolt.
                val bolt = Path().apply {
                    moveTo(w * 0.58f, h * 0.05f)
                    lineTo(w * 0.18f, h * 0.55f)
                    lineTo(w * 0.48f, h * 0.55f)
                    lineTo(w * 0.38f, h * 0.95f)
                    lineTo(w * 0.84f, h * 0.42f)
                    lineTo(w * 0.54f, h * 0.42f)
                    close()
                }
                drawPath(bolt, color = tint)
            }
            StatusChipIcon.KEYBOARD -> {
                // Compact keycap grid.
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(0f, h * 0.16f),
                    size = Size(w, h * 0.68f),
                    cornerRadius = CornerRadius(stroke, stroke),
                    style = Stroke(width = stroke),
                )
                val dot = (w * 0.13f).coerceAtLeast(1f)
                for (row in 0..1) {
                    for (col in 0..2) {
                        drawRect(
                            color = tint,
                            topLeft = Offset(w * (0.20f + col * 0.24f), h * (0.32f + row * 0.24f)),
                            size = Size(dot, dot),
                        )
                    }
                }
            }
            StatusChipIcon.HDMI -> {
                // Trapezoid TV / monitor silhouette.
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(0f, h * 0.10f),
                    size = Size(w, h * 0.64f),
                    cornerRadius = CornerRadius(stroke, stroke),
                    style = Stroke(width = stroke),
                )
                drawLine(tint, Offset(w * 0.30f, h * 0.90f), Offset(w * 0.70f, h * 0.90f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.74f), Offset(w * 0.50f, h * 0.90f), strokeWidth = stroke)
            }
            StatusChipIcon.USB -> {
                // Simple USB trident stem + center arrow.
                drawLine(tint, Offset(w * 0.5f, h * 0.12f), Offset(w * 0.5f, h * 0.88f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.5f, h * 0.62f), Offset(w * 0.2f, h * 0.38f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.5f, h * 0.62f), Offset(w * 0.8f, h * 0.38f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawCircle(tint, radius = stroke * 1.1f, center = Offset(w * 0.5f, h * 0.14f))
            }
            StatusChipIcon.AIRPLANE -> {
                // Crisp silhouette airplane pointing up-right.
                drawLine(tint, Offset(w * 0.12f, h * 0.88f), Offset(w * 0.88f, h * 0.12f), strokeWidth = stroke * 1.2f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.25f, h * 0.30f), Offset(w * 0.70f, h * 0.75f), strokeWidth = stroke * 1.1f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.12f, h * 0.68f), Offset(w * 0.32f, h * 0.88f), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            StatusChipIcon.MUTE -> {
                // Speaker cone + diagonal slash.
                val cone = Path().apply {
                    moveTo(w * 0.08f, h * 0.36f)
                    lineTo(w * 0.30f, h * 0.36f)
                    lineTo(w * 0.56f, h * 0.14f)
                    lineTo(w * 0.56f, h * 0.86f)
                    lineTo(w * 0.30f, h * 0.64f)
                    lineTo(w * 0.08f, h * 0.64f)
                    close()
                }
                drawPath(cone, color = tint)
                drawLine(tint, Offset(w * 0.66f, h * 0.26f), Offset(w * 0.94f, h * 0.74f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.94f, h * 0.26f), Offset(w * 0.66f, h * 0.74f), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            StatusChipIcon.INFO -> {
                drawCircle(tint, radius = w * 0.44f, style = Stroke(width = stroke))
                drawCircle(tint, radius = stroke * 0.7f, center = Offset(w * 0.5f, h * 0.28f))
                drawLine(tint, Offset(w * 0.5f, h * 0.46f), Offset(w * 0.5f, h * 0.74f), strokeWidth = stroke, cap = StrokeCap.Round)
            }
        }
    }
}
