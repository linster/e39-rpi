package ca.stefanm.ibus.gui.menu.widgets.themes.designer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.widgets.ArbitraryContentsMenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.CheckBoxMenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import java.util.Locale
import kotlin.math.roundToInt

private val HUE_RAINBOW_STOPS = listOf(
    Color.hsv(0F, 1F, 1F),
    Color.hsv(60F, 1F, 1F),
    Color.hsv(120F, 1F, 1F),
    Color.hsv(180F, 1F, 1F),
    Color.hsv(240F, 1F, 1F),
    Color.hsv(300F, 1F, 1F),
    Color.hsv(360F, 1F, 1F),
)

private enum class ActiveSliderChannel(val label: String) {
    HUE("Hue"),
    SATURATION("Saturation"),
    VALUE("Value"),
    ALPHA("Alpha"),
}

/**
 * Inkscape-style HSV (+ Alpha) color picker rendered inside a [SidePanelMenu] using [SmoothScroll].
 *
 * Non-selectable gradient strips sit directly above selectable slider rows (`Hue`, `Saturation`,
 * `Value`, `Alpha`). Pressing any channel enters direct knob-scrubbing mode right inside the side
 * pane (turn knob to adjust live, press to finish) so the entire real HMI screen behind stays
 * visible and unclipped on 400x234 and 320x170 displays.
 */
@Composable
fun HsvColorPickerPane(
    title: String,
    initialColor: Color,
    currentColor: Color,
    onColorChanged: (Color) -> Unit,
    onRequestHexKeyboard: (currentHex: String, onParsed: (Color) -> Unit) -> Unit,
    onDone: () -> Unit,
    contrastBackground: Color? = null,
    isLocked: Boolean? = null,
    onLockChanged: ((Boolean) -> Unit)? = null,
) {
    // Keep explicit H/S/V state so dragging S or V to 0 does not snap Hue back to 0°.
    var hsv by remember(title, initialColor) { mutableStateOf(Hsv.of(currentColor)) }
    var activeChannel by remember(title, initialColor) { mutableStateOf<ActiveSliderChannel?>(null) }

    fun applyHsv(next: Hsv) {
        hsv = next
        onColorChanged(next.toColor())
    }

    val hDeg = hsv.h.roundToInt().coerceIn(0, 360)
    val sPct = (hsv.s * 100F).roundToInt().coerceIn(0, 100)
    val vPct = (hsv.v * 100F).roundToInt().coerceIn(0, 100)
    val aPct = (hsv.alpha * 100F).roundToInt().coerceIn(0, 100)

    val satColors = listOf(
        Hsv(hsv.h, 0F, hsv.v.coerceAtLeast(0.05F)).toColor(),
        Hsv(hsv.h, 1F, hsv.v.coerceAtLeast(0.05F)).toColor(),
    )
    val valColors = listOf(
        Color.Black,
        Hsv(hsv.h, hsv.s, 1F).toColor(),
    )
    val alphaColors = listOf(
        hsv.copy(alpha = 0F).toColor(),
        hsv.copy(alpha = 1F).toColor(),
    )

    val knob = MenuWindow.MenuWindowKnobListener.current
    val editing = activeChannel
    LaunchedEffect(editing) {
        if (editing == null) return@LaunchedEffect
        knob.knobTurnEvents().collect { event ->
            when (event) {
                is InputEvent.NavKnobTurned -> {
                    val dir = if (event.direction == InputEvent.NavKnobTurned.Direction.RIGHT) 1 else -1
                    when (editing) {
                        ActiveSliderChannel.HUE -> {
                            val nextH = ((hsv.h + dir * 3F) % 360F + 360F) % 360F
                            applyHsv(hsv.copy(h = nextH))
                        }
                        ActiveSliderChannel.SATURATION -> {
                            applyHsv(hsv.copy(s = (hsv.s + dir * 0.02F).coerceIn(0F, 1F)))
                        }
                        ActiveSliderChannel.VALUE -> {
                            applyHsv(hsv.copy(v = (hsv.v + dir * 0.02F).coerceIn(0F, 1F)))
                        }
                        ActiveSliderChannel.ALPHA -> {
                            applyHsv(hsv.copy(alpha = (hsv.alpha + dir * 0.05F).coerceIn(0F, 1F)))
                        }
                    }
                }
                is InputEvent.NavKnobPressed,
                is InputEvent.BMBTMenuPressed -> {
                    activeChannel = null
                }
                else -> Unit
            }
        }
    }

    SidePanelMenu.SidePanelMenu(title = title) {
        if (editing != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                ColorSwatchSummaryRow(
                    original = initialColor,
                    current = currentColor,
                    contrastBackground = contrastBackground,
                )
                Text(
                    text = "Adjusting ${editing.label} · Turn knob, press Done",
                    color = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                )
                LabeledGradientPreview(
                    label = "Hue: ${hDeg}°",
                    colors = HUE_RAINBOW_STOPS,
                    fraction = hsv.h / 360F,
                    highlighted = editing == ActiveSliderChannel.HUE,
                )
                LabeledGradientPreview(
                    label = "Saturation: ${sPct}%",
                    colors = satColors,
                    fraction = hsv.s,
                    highlighted = editing == ActiveSliderChannel.SATURATION,
                )
                LabeledGradientPreview(
                    label = "Value: ${vPct}%",
                    colors = valColors,
                    fraction = hsv.v,
                    highlighted = editing == ActiveSliderChannel.VALUE,
                )
                LabeledGradientPreview(
                    label = "Alpha: ${aPct}%",
                    colors = alphaColors,
                    fraction = hsv.alpha,
                    checkerboard = true,
                    highlighted = editing == ActiveSliderChannel.ALPHA,
                )
            }
        } else {
            val items: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = buildList {
                add(
                    TextMenuItem(
                        title = "Done",
                        onClicked = onDone,
                    ).toDynamicLambda()
                )
                // Swatch + hex + contrast preview
                add { _, _ ->
                    ArbitraryContentsMenuItem(onClicked = {}) {
                        ColorSwatchSummaryRow(
                            original = initialColor,
                            current = currentColor,
                            contrastBackground = contrastBackground,
                        )
                    }
                }
                // Hue gradient strip + slider row
                add { _, _ ->
                    ArbitraryContentsMenuItem(onClicked = {}) {
                        GradientStrip(colors = HUE_RAINBOW_STOPS, fraction = hsv.h / 360F)
                    }
                }
                add(
                    TextMenuItem(
                        title = "Hue: ${hDeg}°",
                        onClicked = { activeChannel = ActiveSliderChannel.HUE },
                    ).toDynamicLambda()
                )
                // Saturation gradient strip + slider row
                add { _, _ ->
                    ArbitraryContentsMenuItem(onClicked = {}) {
                        GradientStrip(colors = satColors, fraction = hsv.s)
                    }
                }
                add(
                    TextMenuItem(
                        title = "Saturation: ${sPct}%",
                        onClicked = { activeChannel = ActiveSliderChannel.SATURATION },
                    ).toDynamicLambda()
                )
                // Value (Brightness) gradient strip + slider row
                add { _, _ ->
                    ArbitraryContentsMenuItem(onClicked = {}) {
                        GradientStrip(colors = valColors, fraction = hsv.v)
                    }
                }
                add(
                    TextMenuItem(
                        title = "Value: ${vPct}%",
                        onClicked = { activeChannel = ActiveSliderChannel.VALUE },
                    ).toDynamicLambda()
                )
                // Alpha gradient strip + slider row
                add { _, _ ->
                    ArbitraryContentsMenuItem(onClicked = {}) {
                        GradientStrip(colors = alphaColors, fraction = hsv.alpha, checkerboard = true)
                    }
                }
                add(
                    TextMenuItem(
                        title = "Alpha: ${aPct}%",
                        onClicked = { activeChannel = ActiveSliderChannel.ALPHA },
                    ).toDynamicLambda()
                )
                add(
                    TextMenuItem(
                        title = "Enter Hex (${ThemeColorMath.toHex(currentColor)})...",
                        onClicked = {
                            onRequestHexKeyboard(ThemeColorMath.toHex(currentColor)) { parsed ->
                                hsv = Hsv.of(parsed)
                                onColorChanged(parsed)
                            }
                        },
                    ).toDynamicLambda()
                )
                if (isLocked != null && onLockChanged != null) {
                    add(
                        CheckBoxMenuItem(
                            title = "Lock Role",
                            isChecked = isLocked,
                            onCheckChanged = onLockChanged,
                        ).toDynamicLambda()
                    )
                }
                add(
                    TextMenuItem(
                        title = "Revert Color",
                        onClicked = {
                            hsv = Hsv.of(initialColor)
                            onColorChanged(initialColor)
                        },
                    ).toDynamicLambda()
                )
            }

            SmoothScroll.SmoothScroll(
                modifier = Modifier.fillMaxWidth(),
                knobListenerService = knob,
                tag = "HsvColorPickerPane:$title",
                logger = MenuWindow.MenuWindowLogger.current,
                prependGoBackEntry = false,
                items = items,
            )
        }
    }
}

@Composable
internal fun ColorSwatchSummaryRow(
    original: Color,
    current: Color,
    contrastBackground: Color?,
) {
    val textColor = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE
    val accentColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent
    val contrast = contrastBackground?.let { ThemeColorMath.contrast(current, it) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .border(1.dp, Color.White)
                .height(18.dp),
        ) {
            Box(Modifier.size(width = 16.dp, height = 18.dp).background(original))
            Box(Modifier.size(width = 24.dp, height = 18.dp).background(current))
        }
        Spacer(Modifier.width(6.dp))
        Column {
            Text(
                text = ThemeColorMath.toHex(current),
                color = textColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            )
            if (contrast != null) {
                val ok = contrast >= ThemeColorMath.MIN_CONTRAST
                val ratioText = String.format(Locale.US, "%.1f:1", contrast)
                Text(
                    text = if (ok) "Contrast $ratioText" else "Low contrast $ratioText",
                    color = if (ok) accentColor else ThemeWrapper.ThemeHandle.current.colors.TEXT_RED,
                    fontSize = 8.sp,
                )
            }
        }
    }
}

@Composable
private fun LabeledGradientPreview(
    label: String,
    colors: List<Color>,
    fraction: Float,
    checkerboard: Boolean = false,
    highlighted: Boolean = false,
) {
    val borderColor = if (highlighted) {
        ThemeWrapper.ThemeHandle.current.colors.selectedColor
    } else {
        Color.White.copy(alpha = 0.85F)
    }
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            color = if (highlighted) {
                ThemeWrapper.ThemeHandle.current.colors.selectedColor
            } else {
                ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE
            },
            fontSize = 8.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
        )
        GradientStrip(
            colors = colors,
            fraction = fraction,
            checkerboard = checkerboard,
            borderColor = borderColor,
            borderWidthDp = if (highlighted) 2F else 1F,
        )
    }
}

@Composable
internal fun GradientStrip(
    colors: List<Color>,
    fraction: Float,
    checkerboard: Boolean = false,
    borderColor: Color = Color.White.copy(alpha = 0.85F),
    borderWidthDp: Float = 1F,
) {
    val clamped = fraction.coerceIn(0F, 1F)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp)
            .border(borderWidthDp.dp, borderColor),
    ) {
        if (checkerboard) {
            val cell = 4.dp.toPx().coerceAtLeast(3F)
            var y = 0F
            var row = 0
            while (y < size.height) {
                var x = 0F
                var col = row % 2
                while (x < size.width) {
                    drawRect(
                        color = if (col % 2 == 0) Color(0xFFB0B0B0) else Color(0xFF606060),
                        topLeft = Offset(x, y),
                        size = Size(cell.coerceAtMost(size.width - x), cell.coerceAtMost(size.height - y)),
                    )
                    x += cell
                    col++
                }
                y += cell
                row++
            }
        }
        drawRect(brush = Brush.horizontalGradient(colors = colors))

        val x = (clamped * size.width).coerceIn(1F, (size.width - 1F).coerceAtLeast(1F))
        drawLine(
            color = Color.Black,
            start = Offset(x, 0F),
            end = Offset(x, size.height),
            strokeWidth = 3.dp.toPx(),
        )
        drawLine(
            color = Color.White,
            start = Offset(x, 0F),
            end = Offset(x, size.height),
            strokeWidth = 1.5.dp.toPx(),
        )
    }
}
