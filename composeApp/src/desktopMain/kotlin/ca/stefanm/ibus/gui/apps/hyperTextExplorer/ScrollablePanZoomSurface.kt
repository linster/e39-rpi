package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

/**
 * 2D scrollable body content area with horizontal & vertical scrollbars,
 * pointer drag-to-pan, Ctrl+wheel zoom, and scaled XY plane layout.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ScrollablePanZoomSurface(
    state: HyperTextViewportState,
    modifier: Modifier = Modifier,
    scrollbarThickness: Dp = 16.dp,
    content: @Composable BoxScope.(zoomScale: Float) -> Unit,
) {
    val colors = ThemeWrapper.ThemeHandle.current.colors

    LaunchedEffect(
        state.pendingScrollTarget,
        state.zoomScale,
        state.horizontalScrollState.maxValue,
        state.verticalScrollState.maxValue,
    ) {
        state.consumePendingScrollTarget()
    }

    Box(
        modifier = modifier
            .background(colors.menuBackground)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(end = scrollbarThickness, bottom = scrollbarThickness)
                .onSizeChanged { state.updateViewport(it) }
                .pointerInput(state) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        state.panBy(-dragAmount.x, -dragAmount.y)
                    }
                }
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    if (event.keyboardModifiers.isCtrlPressed) {
                        val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                        if (deltaY != 0f) {
                            event.changes.forEach { it.consume() }
                            val factor = if (deltaY < 0f) {
                                HyperTextViewportState.WHEEL_ZOOM_STEP_FACTOR
                            } else {
                                1f / HyperTextViewportState.WHEEL_ZOOM_STEP_FACTOR
                            }
                            state.zoomBy(factor)
                        }
                    }
                }
                .horizontalScroll(state.horizontalScrollState)
                .verticalScroll(state.verticalScrollState)
        ) {
            val scaledWidth = state.contentSizeDp.width * state.zoomScale
            val scaledHeight = state.contentSizeDp.height * state.zoomScale

            Box(
                modifier = Modifier.size(width = scaledWidth, height = scaledHeight)
            ) {
                content(state.zoomScale)
            }
        }

        val scrollbarStyle = ScrollbarStyle(
            minimalHeight = scrollbarThickness,
            thickness = scrollbarThickness,
            shape = RoundedCornerShape(scrollbarThickness / 2),
            hoverDurationMillis = 300,
            unhoverColor = colors.textMenuColorAccent,
            hoverColor = colors.textMenuColorAccent,
        )

        VerticalScrollbar(
            modifier = Modifier
                .fillMaxHeight()
                .padding(bottom = scrollbarThickness)
                .background(colors.menuBackground)
                .align(Alignment.TopEnd),
            adapter = rememberScrollbarAdapter(state.verticalScrollState),
            style = scrollbarStyle,
        )

        HorizontalScrollbar(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = scrollbarThickness)
                .background(colors.menuBackground)
                .align(Alignment.BottomStart),
            adapter = rememberScrollbarAdapter(state.horizontalScrollState),
            style = scrollbarStyle,
        )
    }
}

/**
 * Framed-out XY coordinate grid backdrop so panning and zooming are immediately
 * visible before spatial nodes and hot targets are populated.
 */
@Composable
fun FramedXYGridBackdrop(
    zoomScale: Float,
    modifier: Modifier = Modifier,
    majorStepDp: Dp = 100.dp,
    minorStepDp: Dp = 50.dp,
    showLabels: Boolean = true,
) {
    val colors = ThemeWrapper.ThemeHandle.current.colors
    val smallItem = ThemeWrapper.ThemeHandle.current.smallItem

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minorStepPx = (minorStepDp * zoomScale).toPx().coerceAtLeast(8f)
            val majorStepPx = (majorStepDp * zoomScale).toPx().coerceAtLeast(16f)

            val minorColor = colors.textMenuColorAccent.copy(alpha = 0.25f)
            val majorColor = colors.textMenuColorAccent.copy(alpha = 0.55f)
            val borderColor = colors.selectedColor.copy(alpha = 0.75f)

            var x = minorStepPx
            while (x < size.width) {
                drawLine(
                    color = minorColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1f,
                )
                x += minorStepPx
            }

            var y = minorStepPx
            while (y < size.height) {
                drawLine(
                    color = minorColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                )
                y += minorStepPx
            }

            x = majorStepPx
            while (x < size.width) {
                drawLine(
                    color = majorColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1.5f,
                )
                x += majorStepPx
            }

            y = majorStepPx
            while (y < size.height) {
                drawLine(
                    color = majorColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.5f,
                )
                y += majorStepPx
            }

            // Canvas bounds frame
            drawRect(
                color = borderColor,
                style = Stroke(width = 2f),
            )
        }

        if (showLabels) {
            Text(
                text = "(0, 0)",
                color = colors.TEXT_WHITE.copy(alpha = 0.8f),
                fontSize = smallItem.fontSize,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            )

            Text(
                text = "XY Canvas",
                color = colors.TEXT_WHITE.copy(alpha = 0.8f),
                fontSize = smallItem.fontSize,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}
