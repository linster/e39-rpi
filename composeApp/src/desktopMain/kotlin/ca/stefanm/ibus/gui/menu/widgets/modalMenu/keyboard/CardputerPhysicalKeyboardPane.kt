package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Dedicated physical-keyboard text input pane for `MachineType.CARDPUTER_ZERO` (#156).
 *
 * Tailored to the 46-key TCA8418 physical keyboard on `320×170` (`COMPACT`) and
 * `1920×1080` (`WIDE`) displays:
 * - Prompt header + live modifier pills (`SHIFT`, `FN`, `SYM`, `CAPS`) and mode badge.
 * - Single-line horizontal scrolling or multi-line wrapped vertical scrolling input box
 *   with a live pixel-accurate caret drawn via `TextLayoutResult.getCursorRect`.
 * - Smart `TIME_PICKER` mode with tolerant 12h/24h live parsed preview and keyboard-navigable
 *   quarter-hour / AM / PM / Clear quick-insert presets.
 * - Direct routing from [HardwareKeyboardRepository] (handling real AWT/evdev keys,
 *   `HardwareKeyboardDebugWindow`, and `TestProbe.SendHardwareKey` through one path).
 */
@Composable
internal fun CardputerPhysicalKeyboardPane(
    type: Keyboard.KeyboardType,
    prefilled: String,
    prompt: String?,
    multiline: Boolean,
    hardwareKeyboardRepository: HardwareKeyboardRepository,
    onTextEntered: (String) -> Unit,
    closeWithoutEntry: () -> Unit,
    horizontalScrollState: ScrollState = rememberScrollState(),
    verticalScrollState: ScrollState = rememberScrollState(),
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val layoutClass = LocalDisplayMetrics.current.layoutClass
    val isCompact = layoutClass == DisplayLayoutClass.COMPACT
    val isWide = layoutClass == DisplayLayoutClass.WIDE

    val coroutineScope = rememberCoroutineScope()
    val editorStateFlow = remember(type, prefilled) {
        MutableStateFlow(PhysicalKeyboardEditorState(text = prefilled, cursorPosition = prefilled.length))
    }
    val editorState by editorStateFlow.collectAsState()
    val modifierState by hardwareKeyboardRepository.modifierState.collectAsState()

    val effectiveMultiline = multiline && type == Keyboard.KeyboardType.FULL

    DisposableEffect(hardwareKeyboardRepository, type, effectiveMultiline) {
        val unregister = hardwareKeyboardRepository.registerTextInputHandler { keyEvent ->
            val currentModifiers = hardwareKeyboardRepository.modifierState.value
            val action = reducePhysicalKeyEvent(
                currentState = editorStateFlow.value,
                event = keyEvent,
                modifiers = currentModifiers,
                keyboardType = type,
                multiline = effectiveMultiline,
            )
            when (action) {
                is PhysicalKeyAction.Updated -> {
                    editorStateFlow.value = action.state
                    true
                }
                is PhysicalKeyAction.Submit -> {
                    coroutineScope.launch { onTextEntered(action.text) }
                    true
                }
                PhysicalKeyAction.Cancel -> {
                    coroutineScope.launch { closeWithoutEntry() }
                    true
                }
                PhysicalKeyAction.Ignored -> false
            }
        }
        onDispose { unregister() }
    }

    val headerTitle = prompt?.takeIf { it.isNotBlank() } ?: defaultPromptFor(type, effectiveMultiline)
    val modeBadge = modeBadgeFor(type, effectiveMultiline)

    val outerPadding = when (layoutClass) {
        DisplayLayoutClass.COMPACT -> 4.dp
        DisplayLayoutClass.STANDARD -> 6.dp
        DisplayLayoutClass.WIDE -> 12.dp
    }
    val innerSpacing = if (isCompact) 3.dp else if (isWide) 8.dp else 5.dp
    val headerFontSize = if (isCompact) 10.sp else if (isWide) 15.sp else 11.sp
    val inputFontSize = if (isCompact) 12.sp else if (isWide) 18.sp else 13.sp
    val hintFontSize = if (isCompact) 8.sp else if (isWide) 12.sp else 9.sp
    val chipFontSize = if (isCompact) 9.sp else if (isWide) 13.sp else 10.sp

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = if (isWide) Alignment.Center else Alignment.BottomCenter,
    ) {
        val paneMaxHeight = maxHeight * 0.90f
        val paneModifier = Modifier
            .then(
                if (isWide) {
                    Modifier.widthIn(min = 420.dp, max = 560.dp)
                } else {
                    Modifier.fillMaxWidth()
                }
            )
            .wrapContentHeight()
            .heightIn(max = paneMaxHeight)
            .border(width = 1.dp, color = theme.colors.selectedColor)
            .background(
                Brush.horizontalGradient(
                    theme.centerGradientWithEdgeHighlight.backgroundGradientColorList
                )
            )
            .padding(horizontal = outerPadding + 2.dp, vertical = outerPadding)

        Column(
            modifier = paneModifier,
            verticalArrangement = Arrangement.spacedBy(innerSpacing),
        ) {
            // 1. Header row: prompt label + active modifier badges + mode pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = headerTitle,
                    color = theme.colors.TEXT_WHITE,
                    fontSize = headerFontSize,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val activeModifiers = buildList {
                        if (modifierState.shiftActive) add("SHIFT")
                        if (modifierState.fnActive) add("FN")
                        if (modifierState.symActive) add("SYM")
                        if (modifierState.capsLock) add("CAPS")
                    }
                    activeModifiers.forEach { badge ->
                        CompactBadge(
                            label = badge,
                            background = theme.statusChipColors.accentBg,
                            foreground = theme.statusChipColors.accentFg,
                            fontSize = hintFontSize,
                        )
                    }
                    modeBadge?.let { badge ->
                        CompactBadge(
                            label = badge,
                            background = theme.colors.menuBackground,
                            foreground = theme.colors.selectedColor,
                            fontSize = hintFontSize,
                        )
                    }
                }
            }

            // 2. Text input box with caret
            val textBoxFocused = editorState.focus == PhysicalInputFocus.TEXT_BOX
            val boxBorderColor = if (textBoxFocused) theme.colors.selectedColor else theme.colors.chipColor
            val edgeFadeColor = theme.colors.selectedColor.copy(alpha = 0.45f)
            val edgeBarColor = theme.colors.TEXT_WHITE.copy(alpha = 0.80f)
            val density = LocalDensity.current
            val caretWidthPx = with(density) { 2.dp.toPx() }
            val horizontalMarginPx = with(density) { 16.dp.toPx() }
            val verticalMarginPx = with(density) { 8.dp.toPx() }
            var textViewportWidthPx by remember { mutableStateOf(0) }
            var textViewportHeightPx by remember { mutableStateOf(0) }
            var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

            LaunchedEffect(
                editorState.text,
                editorState.cursorPosition,
                textLayoutResult,
                textViewportWidthPx,
                textViewportHeightPx,
                horizontalScrollState.maxValue,
                verticalScrollState.maxValue,
            ) {
                val layout = textLayoutResult ?: return@LaunchedEffect
                val safeCursor = editorState.cursorPosition.coerceIn(0, layout.layoutInput.text.length)
                val cursorRect = layout.getCursorRect(safeCursor)
                if (effectiveMultiline) {
                    if (textViewportHeightPx <= 0) return@LaunchedEffect
                    val targetY = computeScrollOffsetToKeepVisible(
                        targetStart = cursorRect.top,
                        targetEnd = cursorRect.bottom,
                        currentScroll = verticalScrollState.value,
                        viewportSize = textViewportHeightPx,
                        maxScroll = verticalScrollState.maxValue,
                        margin = verticalMarginPx,
                    )
                    if (targetY != verticalScrollState.value) {
                        verticalScrollState.scrollTo(targetY)
                    }
                } else {
                    if (textViewportWidthPx <= 0) return@LaunchedEffect
                    val targetX = computeScrollOffsetToKeepVisible(
                        targetStart = cursorRect.left,
                        targetEnd = cursorRect.left + caretWidthPx,
                        currentScroll = horizontalScrollState.value,
                        viewportSize = textViewportWidthPx,
                        maxScroll = horizontalScrollState.maxValue,
                        margin = horizontalMarginPx,
                    )
                    if (targetX != horizontalScrollState.value) {
                        horizontalScrollState.scrollTo(targetX)
                    }
                }
            }

            val inputBoxMinHeight = when {
                effectiveMultiline && isCompact -> 46.dp
                effectiveMultiline && isWide -> 110.dp
                effectiveMultiline -> 64.dp
                isCompact -> 24.dp
                isWide -> 38.dp
                else -> 28.dp
            }
            val inputBoxMaxHeight = when {
                effectiveMultiline && isCompact -> 62.dp
                effectiveMultiline && isWide -> 180.dp
                effectiveMultiline -> 90.dp
                else -> inputBoxMinHeight + 8.dp
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = inputBoxMinHeight, max = inputBoxMaxHeight)
                    .background(theme.colors.menuBackground, RoundedCornerShape(2.dp))
                    .border(width = 1.dp, color = boxBorderColor, shape = RoundedCornerShape(2.dp))
                    .drawWithContent {
                        drawContent()
                        val borderInset = 1.dp.toPx()
                        val barThickness = 1.5.dp.toPx()
                        val fadeSpan = 6.dp.toPx()
                        val innerWidth = (size.width - borderInset * 2f).coerceAtLeast(0f)
                        val innerHeight = (size.height - borderInset * 2f).coerceAtLeast(0f)
                        if (effectiveMultiline) {
                            if (verticalScrollState.value > 0) {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(edgeFadeColor, Color.Transparent),
                                        startY = borderInset,
                                        endY = borderInset + fadeSpan,
                                    ),
                                    topLeft = Offset(borderInset, borderInset),
                                    size = Size(innerWidth, fadeSpan.coerceAtMost(innerHeight)),
                                )
                                drawRect(
                                    color = edgeBarColor,
                                    topLeft = Offset(borderInset, borderInset),
                                    size = Size(innerWidth, barThickness),
                                )
                            }
                            if (verticalScrollState.value < verticalScrollState.maxValue) {
                                val fadeStartY = (size.height - borderInset - fadeSpan).coerceAtLeast(borderInset)
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, edgeFadeColor),
                                        startY = fadeStartY,
                                        endY = size.height - borderInset,
                                    ),
                                    topLeft = Offset(borderInset, fadeStartY),
                                    size = Size(innerWidth, (size.height - borderInset - fadeStartY).coerceAtLeast(0f)),
                                )
                                drawRect(
                                    color = edgeBarColor,
                                    topLeft = Offset(borderInset, (size.height - borderInset - barThickness).coerceAtLeast(borderInset)),
                                    size = Size(innerWidth, barThickness),
                                )
                            }
                        } else {
                            if (horizontalScrollState.value > 0) {
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(edgeFadeColor, Color.Transparent),
                                        startX = borderInset,
                                        endX = borderInset + fadeSpan,
                                    ),
                                    topLeft = Offset(borderInset, borderInset),
                                    size = Size(fadeSpan.coerceAtMost(innerWidth), innerHeight),
                                )
                                drawRect(
                                    color = edgeBarColor,
                                    topLeft = Offset(borderInset, borderInset),
                                    size = Size(barThickness, innerHeight),
                                )
                            }
                            if (horizontalScrollState.value < horizontalScrollState.maxValue) {
                                val fadeStartX = (size.width - borderInset - fadeSpan).coerceAtLeast(borderInset)
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(Color.Transparent, edgeFadeColor),
                                        startX = fadeStartX,
                                        endX = size.width - borderInset,
                                    ),
                                    topLeft = Offset(fadeStartX, borderInset),
                                    size = Size((size.width - borderInset - fadeStartX).coerceAtLeast(0f), innerHeight),
                                )
                                drawRect(
                                    color = edgeBarColor,
                                    topLeft = Offset((size.width - borderInset - barThickness).coerceAtLeast(borderInset), borderInset),
                                    size = Size(barThickness, innerHeight),
                                )
                            }
                        }
                    }
                    .clickable {
                        editorStateFlow.value = editorState.copy(focus = PhysicalInputFocus.TEXT_BOX)
                    }
                    .padding(horizontal = if (isCompact) 4.dp else 6.dp, vertical = if (isCompact) 3.dp else 5.dp)
                    .onSizeChanged {
                        textViewportWidthPx = it.width
                        textViewportHeightPx = it.height
                    },
                contentAlignment = if (effectiveMultiline) Alignment.TopStart else Alignment.CenterStart,
            ) {
                val textModifier = Modifier
                    .then(
                        if (effectiveMultiline) {
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(verticalScrollState)
                        } else {
                            Modifier.horizontalScroll(horizontalScrollState)
                        }
                    )
                    .drawWithContent {
                        drawContent()
                        if (textBoxFocused) {
                            val layout = textLayoutResult
                            val caretRect = layout?.let { layoutResult ->
                                val safeCursor = editorState.cursorPosition.coerceIn(0, layoutResult.layoutInput.text.length)
                                layoutResult.getCursorRect(safeCursor)
                            }
                            val caretTop = caretRect?.top ?: 0f
                            val caretHeight = (caretRect?.height?.takeIf { it > 0f } ?: size.height)
                            val caretLeft = (caretRect?.left ?: 0f).coerceIn(0f, (size.width - caretWidthPx).coerceAtLeast(0f))
                            drawRect(
                                color = theme.colors.selectedColor,
                                topLeft = Offset(caretLeft, caretTop),
                                size = Size(caretWidthPx, caretHeight),
                            )
                        }
                    }
                    .padding(end = 3.dp, bottom = if (effectiveMultiline) 2.dp else 0.dp)

                if (editorState.text.isEmpty()) {
                    val placeholder = placeholderFor(type)
                    if (placeholder != null) {
                        Text(
                            text = placeholder,
                            color = theme.colors.TEXT_WHITE.copy(alpha = 0.42f),
                            fontSize = inputFontSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }

                Text(
                    text = editorState.text,
                    color = theme.colors.TEXT_WHITE,
                    fontSize = inputFontSize,
                    fontWeight = FontWeight.Medium,
                    maxLines = if (effectiveMultiline) Int.MAX_VALUE else 1,
                    softWrap = effectiveMultiline,
                    onTextLayout = { result -> textLayoutResult = result },
                    modifier = textModifier,
                )
            }

            // 3. Smart TIME_PICKER preview & quarter-hour / AM / PM / Clear quick-insert presets
            if (type == Keyboard.KeyboardType.TIME_PICKER) {
                val parsedTime = parseFlexibleTime(editorState.text)
                when {
                    editorState.text.isBlank() -> {
                        Text(
                            text = "Type 12h or 24h time (e.g. 9:30 PM or 14:30)",
                            color = theme.colors.TEXT_WHITE.copy(alpha = 0.72f),
                            fontSize = hintFontSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    parsedTime != null -> {
                        Text(
                            text = "→ ${formatTimePreview(parsedTime)}",
                            color = theme.colors.selectedColor,
                            fontSize = hintFontSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    else -> {
                        CompactBadge(
                            label = "Invalid time — try 9:30 PM or 14:30",
                            background = theme.statusChipColors.warningBg,
                            foreground = theme.statusChipColors.warningFg,
                            fontSize = hintFontSize,
                        )
                    }
                }

                val presetsFocused = editorState.focus == PhysicalInputFocus.TIME_PRESETS
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompact) 2.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TimePickerPreset.entries.forEachIndexed { index, preset ->
                        val isHighlighted = presetsFocused && editorState.selectedPresetIndex == index
                        val chipBg = if (isHighlighted) theme.statusChipColors.accentBg else theme.colors.menuBackground
                        val chipFg = if (isHighlighted) theme.statusChipColors.accentFg else theme.colors.TEXT_WHITE
                        val chipBorder = if (isHighlighted) theme.colors.selectedColor else theme.colors.chipColor

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(chipBg, RoundedCornerShape(2.dp))
                                .border(width = 1.dp, color = chipBorder, shape = RoundedCornerShape(2.dp))
                                .clickable {
                                    val updatedText = applyTimePreset(editorState.text, preset)
                                    editorStateFlow.value = editorState.copy(
                                        text = updatedText,
                                        cursorPosition = updatedText.length,
                                        focus = PhysicalInputFocus.TEXT_BOX,
                                        selectedPresetIndex = index,
                                    )
                                }
                                .padding(vertical = if (isCompact) 2.dp else 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = preset.label,
                                color = chipFg,
                                fontSize = chipFontSize,
                                fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // 4. Compact action hint bar
            val hintText = when {
                type == Keyboard.KeyboardType.TIME_PICKER && editorState.focus == PhysicalInputFocus.TIME_PRESETS ->
                    "←/→: Pick preset · Enter: Insert · ↑/Tab: Edit · Esc: Cancel"
                type == Keyboard.KeyboardType.TIME_PICKER ->
                    "Enter: OK · ↓/Tab: Presets · Esc: Cancel · Bksp: Del"
                effectiveMultiline ->
                    "Enter: OK · Shift+Enter: Newline · Esc: Cancel · Bksp: Del"
                else ->
                    "Enter: OK · Esc: Cancel · ←/→: Move · Bksp: Del"
            }

            Text(
                text = hintText,
                color = theme.colors.TEXT_WHITE.copy(alpha = 0.72f),
                fontSize = hintFontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompactBadge(
    label: String,
    background: androidx.compose.ui.graphics.Color,
    foreground: androidx.compose.ui.graphics.Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
) {
    Box(
        modifier = Modifier
            .background(background, RoundedCornerShape(2.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            color = foreground,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

private fun defaultPromptFor(type: Keyboard.KeyboardType, multiline: Boolean): String = when (type) {
    Keyboard.KeyboardType.FULL -> if (multiline) "Multi-line Text" else "Text Input"
    Keyboard.KeyboardType.NUMERIC -> "Numeric Input"
    Keyboard.KeyboardType.TELEPHONE -> "Phone Number"
    Keyboard.KeyboardType.TIME_PICKER -> "Time (12h / 24h)"
}

private fun modeBadgeFor(type: Keyboard.KeyboardType, multiline: Boolean): String? = when (type) {
    Keyboard.KeyboardType.FULL -> if (multiline) "MULTI" else null
    Keyboard.KeyboardType.NUMERIC -> "123"
    Keyboard.KeyboardType.TELEPHONE -> "TEL"
    Keyboard.KeyboardType.TIME_PICKER -> "TIME"
}

private fun placeholderFor(type: Keyboard.KeyboardType): String? = when (type) {
    Keyboard.KeyboardType.FULL -> null
    Keyboard.KeyboardType.NUMERIC -> "0-9"
    Keyboard.KeyboardType.TELEPHONE -> "+1 555-0100"
    Keyboard.KeyboardType.TIME_PICKER -> "9:30 PM or 14:30"
}
