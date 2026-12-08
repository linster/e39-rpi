package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

object KeyboardViews {
    /**
     * Bottom-anchored keyboard container sized to its content height (bounded by the
     * viewport height with vertical scroll fallback if ever needed), rather than
     * hardcoded `maxHeight` or `.aspectRatio(...)` fractions (#133).
     */
    @Composable
    internal fun KeyboardPane(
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
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    contents()
                }
            }
        }
    }

    /**
     * Lays out a keyboard's cursor box and key rows at canonical 1× key height ([KEY_HEIGHT]),
     * shrinking proportionally only if the available width is narrower than the widest row.
     */
    @Composable
    internal fun KeyboardLayout(
        enteredText: String,
        cursorPosition: Int,
        rows: List<List<QwertyKeyDefinition>>,
        isUpperCase: Boolean,
        centerShortRows: Boolean = false,
        onKeyClick: (QwertyKeyDefinition) -> Unit,
    ) {
        val maxRowUnits = rows.maxOfOrNull { row ->
            row.sumOf { key ->
                val scale = key.keySize.scale
                if (scale > 0.0) scale else 2.0
            }.toFloat()
        }?.coerceAtLeast(1f) ?: 1f

        BoxWithConstraints(
            Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val keyHeight: Dp = KEY_HEIGHT
            val unitWidth: Dp = (maxWidth / maxRowUnits).coerceAtMost(keyHeight)
            val gridWidth: Dp = unitWidth * maxRowUnits

            Column(
                modifier = Modifier.width(gridWidth),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CursorTextBoxViewer(enteredText, cursorPosition)

                Column(
                    modifier = Modifier.fillMaxWidth(),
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

    @Composable
    internal fun CursorTextBoxViewer(
        pendingText: String,
        cursorAfterIndex: Int //After which character 0-indexed is the cursor located
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                .padding(2.dp)
        ) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {

                @Composable
                fun displayChar(char: Char) {
                    Text(
                        text = " $char ",
                        color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }

                @Composable
                fun displayCursor() {
                    Text(
                        text = " ",
                        color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.background(ThemeWrapper.ThemeHandle.current.colors.selectedColor)
                    )
                }

                if (pendingText.isEmpty() || cursorAfterIndex == 0) {
                    displayCursor()
                }

                pendingText.forEachIndexed { index, c ->
                    displayChar(c)
                    if (index + 1 == cursorAfterIndex) {
                        displayCursor()
                    }
                }
            }
        }
    }

    internal val KEY_HEIGHT: Dp = 19.dp
}
