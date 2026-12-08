package ca.stefanm.ibus.gui.apps.music.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.menu.widgets.halveIfNotPixelDoubled
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

internal enum class MediaPictogram {
    PREV,
    PLAY,
    PAUSE,
    STOP,
    NEXT,
}

internal fun formatMusicDuration(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val hours = total / 3600
    val mins = (total % 3600) / 60
    val secs = total % 60
    return if (hours > 0) {
        "$hours:${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
    } else {
        "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
    }
}

internal fun seekSliderProgression(durationSeconds: Double): IntProgression? {
    val total = durationSeconds.toInt()
    if (total <= 0) return null
    val step = when {
        total >= 600 -> 10
        total >= 60 -> 5
        else -> 1
    }
    val last = (total / step) * step
    return if (last >= step) 0..last step step else 0..total step 1
}

/**
 * Compact near-square media control button with a thick 4-sided theme border (`chipColor` idle,
 * `selectedColor` focused) and a centered crisp white vector pictogram (never emoji-rendered).
 */
@Composable
internal fun MediaControlButton(
    modifier: Modifier = Modifier,
    pictogram: MediaPictogram,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val borderWidth = theme.smallItem.highlightWidth
    val borderColor = if (isSelected) theme.colors.selectedColor else theme.colors.chipColor
    val iconColor = theme.colors.TEXT_WHITE

    Box(
        modifier = modifier
            .clickable { onClick() }
            .semantics {
                selected = isSelected
                contentDescription = label
            }
            .drawWithContent {
                drawContent()
                val half = borderWidth * 0.5f
                drawRect(
                    color = borderColor,
                    topLeft = Offset(half, half),
                    size = Size(size.width - borderWidth, size.height - borderWidth),
                    style = Stroke(width = borderWidth),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier.size(28.dp.halveIfNotPixelDoubled()),
        ) {
            drawMediaPictogram(pictogram, iconColor)
        }
    }
}

private fun DrawScope.drawMediaPictogram(pictogram: MediaPictogram, color: Color) {
    val w = size.width
    val h = size.height
    when (pictogram) {
        MediaPictogram.PLAY -> {
            val path = Path().apply {
                moveTo(w * 0.22f, h * 0.12f)
                lineTo(w * 0.86f, h * 0.50f)
                lineTo(w * 0.22f, h * 0.88f)
                close()
            }
            drawPath(path, color = color)
        }
        MediaPictogram.PAUSE -> {
            val barW = w * 0.22f
            val top = h * 0.14f
            val barH = h * 0.72f
            drawRect(color = color, topLeft = Offset(w * 0.20f, top), size = Size(barW, barH))
            drawRect(color = color, topLeft = Offset(w * 0.58f, top), size = Size(barW, barH))
        }
        MediaPictogram.STOP -> {
            val side = minOf(w, h) * 0.68f
            drawRect(
                color = color,
                topLeft = Offset((w - side) / 2f, (h - side) / 2f),
                size = Size(side, side),
            )
        }
        MediaPictogram.PREV -> {
            val barW = w * 0.14f
            val top = h * 0.16f
            val barH = h * 0.68f
            drawRect(color = color, topLeft = Offset(w * 0.14f, top), size = Size(barW, barH))
            val tri = Path().apply {
                moveTo(w * 0.84f, top)
                lineTo(w * 0.32f, h * 0.50f)
                lineTo(w * 0.84f, top + barH)
                close()
            }
            drawPath(tri, color = color)
        }
        MediaPictogram.NEXT -> {
            val barW = w * 0.14f
            val top = h * 0.16f
            val barH = h * 0.68f
            val tri = Path().apply {
                moveTo(w * 0.16f, top)
                lineTo(w * 0.68f, h * 0.50f)
                lineTo(w * 0.16f, top + barH)
                close()
            }
            drawPath(tri, color = color)
            drawRect(color = color, topLeft = Offset(w * 0.72f, top), size = Size(barW, barH))
        }
    }
}

/**
 * Selectable horizontal seek bar displaying elapsed time, themed track/thumb, and total duration.
 */
@Composable
internal fun MusicSeekBar(
    elapsedSeconds: Double,
    durationSeconds: Double,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val highlightWidth = theme.smallItem.highlightWidth
    val selectedColor = theme.colors.selectedColor
    val trackBg = theme.colors.sideMenuBorder
    val trackFill = theme.colors.chipColor
    val thumbRing = theme.colors.chipHighlights
    val fraction = if (durationSeconds > 0.0) {
        (elapsedSeconds / durationSeconds).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .semantics { selected = isSelected }
            .drawWithContent {
                drawContent()
                if (isSelected) {
                    val half = highlightWidth * 0.5f
                    drawRect(
                        color = selectedColor,
                        topLeft = Offset(half, half),
                        size = Size(size.width - highlightWidth, size.height - highlightWidth),
                        style = Stroke(width = highlightWidth),
                    )
                }
            }
            .padding(
                horizontal = 12.dp.halveIfNotPixelDoubled(),
                vertical = 6.dp.halveIfNotPixelDoubled(),
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp.halveIfNotPixelDoubled()),
    ) {
        Text(
            text = formatMusicDuration(elapsedSeconds),
            color = theme.colors.TEXT_WHITE,
            fontSize = theme.smallItem.fontSize,
        )

        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(20.dp.halveIfNotPixelDoubled()),
        ) {
            val cy = size.height / 2f
            val thumbRadius = (size.height * 0.42f).coerceAtLeast(3f)
            val startX = thumbRadius
            val endX = (size.width - thumbRadius).coerceAtLeast(startX)
            val thumbX = startX + (endX - startX) * fraction
            val trackStroke = (size.height * 0.22f).coerceAtLeast(2f)

            drawLine(
                color = trackBg,
                start = Offset(startX, cy),
                end = Offset(endX, cy),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round,
            )
            if (thumbX > startX) {
                drawLine(
                    color = trackFill,
                    start = Offset(startX, cy),
                    end = Offset(thumbX, cy),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round,
                )
            }
            drawCircle(
                color = trackFill,
                radius = thumbRadius,
                center = Offset(thumbX, cy),
            )
            drawCircle(
                color = thumbRing,
                radius = thumbRadius,
                center = Offset(thumbX, cy),
                style = Stroke(width = (trackStroke * 0.5f).coerceAtLeast(1.5f)),
            )
        }

        Text(
            text = formatMusicDuration(durationSeconds),
            color = theme.colors.TEXT_WHITE,
            fontSize = theme.smallItem.fontSize,
        )
    }
}
