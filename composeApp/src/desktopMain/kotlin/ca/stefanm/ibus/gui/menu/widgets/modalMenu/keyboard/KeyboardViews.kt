package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

object KeyboardViews {
    /**
     * Bottom-anchored keyboard container sized to its content height (bounded by the
     * viewport height), rather than hardcoded `maxHeight` or `.aspectRatio(...)` fractions (#133).
     *
     * Pass [scrollable] = `false` when the child manages its own scrolling (e.g. [KeyboardLayout],
     * which pins [CursorTextBoxViewer] above a knob-scrollable key grid for #81).
     */
    @Composable
    internal fun KeyboardPane(
        scrollable: Boolean = true,
        contents: @Composable () -> Unit
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            val paneMaxHeight = maxHeight * 0.85f
            Box(
                Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .heightIn(max = paneMaxHeight)
                    .border(
                        width = 1.dp,
                        color = ThemeWrapper.ThemeHandle.current.colors.menuBackground
                    )
                    .background(
                        Brush.horizontalGradient(
                            ThemeWrapper.ThemeHandle.current.centerGradientWithEdgeHighlight.backgroundGradientColorList
                        )
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    contents()
                }
            }
        }
    }

    /**
     * Lays out a keyboard's pinned [CursorTextBoxViewer] and key rows at canonical 1× key height
     * ([KEY_HEIGHT]), shrinking proportionally only if the available width is narrower than the
     * widest row. When height-constrained, the key rows scroll vertically to follow knob focus
     * while keeping the text box pinned at the top (#81).
     */
    @Composable
    internal fun KeyboardLayout(
        enteredText: String,
        cursorPosition: Int,
        rows: List<List<QwertyKeyDefinition>>,
        isUpperCase: Boolean,
        centerShortRows: Boolean = false,
        onKeyClick: (QwertyKeyDefinition) -> Unit,
        textScrollState: ScrollState = rememberScrollState(),
        rowsScrollState: ScrollState = rememberScrollState(),
    ) {
        val maxRowUnits = rows.maxOfOrNull { row ->
            row.sumOf { key ->
                val scale = key.keySize.scale
                if (scale > 0.0) scale else 2.0
            }.toFloat()
        }?.coerceAtLeast(1f) ?: 1f

        val theme = ThemeWrapper.ThemeHandle.current
        val density = LocalDensity.current
        val selectedRowIndex = rows.indexOfFirst { row -> row.any { it.isSelected } }

        BoxWithConstraints(
            Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val keyHeight: Dp = KEY_HEIGHT
            val unitWidth: Dp = (maxWidth / maxRowUnits).coerceAtMost(keyHeight)
            val gridWidth: Dp = unitWidth * maxRowUnits
            val textBoxWidth: Dp = maxOf(gridWidth, minOf(maxWidth, 220.dp))

            var rowsViewportHeightPx by remember { mutableStateOf(0) }
            val keyHeightPx = with(density) { keyHeight.toPx() }
            val verticalMarginPx = with(density) { 4.dp.toPx() }

            LaunchedEffect(selectedRowIndex, rowsViewportHeightPx, rowsScrollState.maxValue, keyHeightPx) {
                if (selectedRowIndex < 0 || rowsViewportHeightPx <= 0 || rowsScrollState.maxValue <= 0) {
                    return@LaunchedEffect
                }
                val rowTop = selectedRowIndex * keyHeightPx
                val rowBottom = (selectedRowIndex + 1) * keyHeightPx
                val targetY = computeScrollOffsetToKeepVisible(
                    targetStart = rowTop,
                    targetEnd = rowBottom,
                    currentScroll = rowsScrollState.value,
                    viewportSize = rowsViewportHeightPx,
                    maxScroll = rowsScrollState.maxValue,
                    margin = verticalMarginPx,
                )
                if (targetY != rowsScrollState.value) {
                    rowsScrollState.scrollTo(targetY)
                }
            }

            Column(
                modifier = Modifier.width(textBoxWidth),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CursorTextBoxViewer(
                    pendingText = enteredText,
                    cursorAfterIndex = cursorPosition,
                    scrollState = textScrollState,
                )

                val edgeColor = theme.colors.selectedColor.copy(alpha = 0.65f)
                Box(
                    modifier = Modifier
                        .width(gridWidth)
                        .weight(1f, fill = false)
                        .onSizeChanged { rowsViewportHeightPx = it.height }
                        .drawWithContent {
                            drawContent()
                            val barHeight = 2.dp.toPx()
                            if (rowsScrollState.value > 0) {
                                drawRect(
                                    color = edgeColor,
                                    topLeft = Offset.Zero,
                                    size = Size(size.width, barHeight),
                                )
                            }
                            if (rowsScrollState.value < rowsScrollState.maxValue) {
                                drawRect(
                                    color = edgeColor,
                                    topLeft = Offset(0f, (size.height - barHeight).coerceAtLeast(0f)),
                                    size = Size(size.width, barHeight),
                                )
                            }
                        },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rowsScrollState),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        rows.forEach { row ->
                            val flexCount = row.count { it.keySize == QwertyKeyDefinition.KeySize.FLEX }
                            val fixedUnits = row
                                .filter { it.keySize != QwertyKeyDefinition.KeySize.FLEX }
                                .sumOf { it.keySize.scale }
                                .toFloat()
                            val flexUnits = if (flexCount > 0) {
                                ((maxRowUnits - fixedUnits) / flexCount).coerceAtLeast(1.5f)
                            } else {
                                0f
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (centerShortRows && flexCount == 0 && fixedUnits < maxRowUnits) {
                                    Arrangement.Center
                                } else {
                                    Arrangement.Start
                                },
                            ) {
                                row.forEach { key ->
                                    val keyUnits = if (key.keySize == QwertyKeyDefinition.KeySize.FLEX) {
                                        flexUnits
                                    } else {
                                        key.keySize.scale.toFloat()
                                    }
                                    key.toView(
                                        keyWidth = unitWidth * keyUnits,
                                        keyHeight = keyHeight,
                                        isUpperCase = isUpperCase,
                                        onMouseClick = { onKeyClick(key) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    internal fun CursorTextBoxViewer(
        pendingText: String,
        cursorAfterIndex: Int, // After which character 0-indexed is the cursor located
        scrollState: ScrollState = rememberScrollState(),
    ) {
        val theme = ThemeWrapper.ThemeHandle.current
        val density = LocalDensity.current
        val safeCursor = cursorAfterIndex.coerceIn(0, pendingText.length)
        val caretColor = theme.colors.selectedColor
        val edgeColor = caretColor.copy(alpha = 0.65f)
        val caretWidthPx = with(density) { 2.dp.toPx() }
        val horizontalMarginPx = with(density) { 16.dp.toPx() }

        var viewportWidthPx by remember { mutableStateOf(0) }
        var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

        LaunchedEffect(pendingText, safeCursor, textLayoutResult, viewportWidthPx, scrollState.maxValue) {
            val layout = textLayoutResult ?: return@LaunchedEffect
            if (viewportWidthPx <= 0) return@LaunchedEffect
            val clampedCursor = safeCursor.coerceIn(0, layout.layoutInput.text.length)
            val caretRect = layout.getCursorRect(clampedCursor)
            val targetX = computeScrollOffsetToKeepVisible(
                targetStart = caretRect.left,
                targetEnd = caretRect.left + caretWidthPx,
                currentScroll = scrollState.value,
                viewportSize = viewportWidthPx,
                maxScroll = scrollState.maxValue,
                margin = horizontalMarginPx,
            )
            if (targetX != scrollState.value) {
                scrollState.scrollTo(targetX)
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .background(theme.colors.menuBackground)
                .drawWithContent {
                    drawContent()
                    val barWidth = 2.dp.toPx()
                    if (scrollState.value > 0) {
                        drawRect(
                            color = edgeColor,
                            topLeft = Offset.Zero,
                            size = Size(barWidth, size.height),
                        )
                    }
                    if (scrollState.value < scrollState.maxValue) {
                        drawRect(
                            color = edgeColor,
                            topLeft = Offset((size.width - barWidth).coerceAtLeast(0f), 0f),
                            size = Size(barWidth, size.height),
                        )
                    }
                }
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .onSizeChanged { viewportWidthPx = it.width }
        ) {
            Text(
                text = pendingText,
                color = theme.colors.TEXT_WHITE,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                onTextLayout = { textLayoutResult = it },
                modifier = Modifier
                    .horizontalScroll(scrollState)
                    .drawWithContent {
                        drawContent()
                        val layout = textLayoutResult
                        val caretRect = layout?.let { layoutResult ->
                            val clampedCursor = safeCursor.coerceIn(0, layoutResult.layoutInput.text.length)
                            layoutResult.getCursorRect(clampedCursor)
                        }
                        val caretTop = caretRect?.top ?: 0f
                        val caretHeight = caretRect?.height?.takeIf { it > 0f } ?: size.height
                        val caretLeft = (caretRect?.left ?: 0f)
                            .coerceIn(0f, (size.width - caretWidthPx).coerceAtLeast(0f))
                        drawRect(
                            color = caretColor,
                            topLeft = Offset(caretLeft, caretTop),
                            size = Size(caretWidthPx, caretHeight),
                        )
                    }
                    .padding(end = 3.dp),
            )
        }
    }

    internal val KEY_HEIGHT: Dp = 19.dp
}
