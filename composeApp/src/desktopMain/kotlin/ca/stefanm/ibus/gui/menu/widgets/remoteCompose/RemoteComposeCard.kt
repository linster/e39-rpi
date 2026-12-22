package ca.stefanm.ibus.gui.menu.widgets.remoteCompose

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.Theme
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import org.jetbrains.skia.Image as SkiaImage

/**
 * Remaps the canonical BMW Blue card colors emitted by `nix-dripfeed` (`NewsCardRemoteBuilder`)
 * onto the active `e39-rpi` [Theme] so RemoteCompose cards match BMW Blue, Revolution Orange,
 * Goose Green, Jess Purple, and custom themes natively (#203).
 *
 * Unrecognized custom colors from other bots pass through untouched.
 */
object RemoteComposeThemeMapper {

    private const val RC_BG_OUTER = 0xFF30486B.toInt()
    private const val RC_CARD_SURFACE = 0xFF273C5B.toInt()
    private const val RC_CARD_BORDER = 0xFF3D70B0.toInt()
    private const val RC_HEADER_STRIP = 0xFF4480C0.toInt()
    private const val RC_EDGE_HIGHLIGHT = 0xFF568BBF.toInt()
    private const val RC_TEXT_PRIMARY = 0xFFFFFFFF.toInt()
    private const val RC_TEXT_SECONDARY = 0xFFBCD6EC.toInt()
    private const val RC_TEXT_ACCENT = 0xFFE5FFFF.toInt()
    private const val RC_CHIP_BG = 0xFF79B5DC.toInt()
    private const val RC_CHIP_FG = 0xFF1C2D46.toInt()
    private const val RC_BTN_SELECTED = 0xFFF0BDB0.toInt()

    fun resolveColor(argb: Int, theme: Theme, applyHmiTheme: Boolean): Color {
        if (!applyHmiTheme) return Color(argb)
        val c = theme.colors
        return when (argb) {
            RC_BG_OUTER -> c.menuBackground
            RC_CARD_SURFACE -> darken(c.menuBackground, 0.82f)
            RC_CARD_BORDER -> c.sideMenuBorder
            RC_HEADER_STRIP -> theme.centerGradientWithEdgeHighlight.backgroundGradientColorList.firstOrNull() ?: c.sideMenuBorder
            RC_EDGE_HIGHLIGHT -> theme.centerGradientWithEdgeHighlight.edgeHighlightColor
            RC_TEXT_PRIMARY -> c.TEXT_WHITE
            RC_TEXT_SECONDARY -> c.TEXT_WHITE.copy(alpha = 0.84f)
            RC_TEXT_ACCENT -> c.textMenuColorAccent
            RC_CHIP_BG -> c.chipColor
            RC_CHIP_FG -> Themes.bestAccentForeground(c.chipColor, c.menuBackground, c.TEXT_WHITE)
            RC_BTN_SELECTED -> c.selectedColor
            else -> Color(argb)
        }
    }

    private fun darken(color: Color, factor: Float): Color = Color(
        red = (color.red * factor).coerceIn(0f, 1f),
        green = (color.green * factor).coerceIn(0f, 1f),
        blue = (color.blue * factor).coerceIn(0f, 1f),
        alpha = color.alpha,
    )
}

/**
 * Convenience overload that opens a stateful [RemoteComposeCardSession] from raw binary `.rc`
 * bytes, supporting both generic HostActions and in-document interactive state mutations
 * (such as `StateLayout` Prev/Next photo carousels, #229).
 */
@Composable
fun RemoteComposeBinaryCard(
    rcBytes: ByteArray,
    knobState: KnobObserverBuilderState?,
    onHostAction: (actionName: String, payload: String?) -> Unit,
    modifier: Modifier = Modifier,
    applyHmiTheme: Boolean = true,
    useIntrinsicCardSize: Boolean = false,
    registerContainerClicksWithClickableChildren: Boolean = false,
) {
    val session = remember(rcBytes) {
        runCatching { RemoteComposeCardDecoder.open(rcBytes) }.getOrNull()
    }
    var scene by remember(session) {
        mutableStateOf(session?.let { runCatching { it.extractScene() }.getOrNull() })
    }
    val currentScene = scene
    if (session != null && currentScene != null) {
        RemoteComposeCard(
            scene = currentScene,
            knobState = knobState,
            onHostAction = onHostAction,
            onLocalAction = { actionIndex ->
                runCatching { session.invokeLocalAction(actionIndex) }.getOrNull()?.let { updated ->
                    scene = updated
                }
            },
            modifier = modifier,
            applyHmiTheme = applyHmiTheme,
            useIntrinsicCardSize = useIntrinsicCardSize,
            registerContainerClicksWithClickableChildren = registerContainerClicksWithClickableChildren,
        )
    }
}

/**
 * Native Compose Desktop renderer for a decoded RemoteCompose [RcSceneDocument] (#203, #229).
 *
 * - Renders `Box` / `Column` / `Row` / `Text` / `Image` / `Spacer` and modifiers natively.
 * - Optionally maps Dripfeed card chrome onto [ThemeWrapper.ThemeHandle.current].
 * - Wires every clickable `ClickHostAction` / `ClickLocalAction` element through
 *   [KnobObserverBuilder] when [knobState] is provided so the BMW I-Bus rotary knob /
 *   Griffin PowerMate can focus and click card buttons (including in-document Prev/Next
 *   carousel controls) with crisp `selectedColor` highlights.
 */
@Composable
fun RemoteComposeCard(
    scene: RcSceneDocument,
    knobState: KnobObserverBuilderState?,
    onHostAction: (actionName: String, payload: String?) -> Unit,
    onLocalAction: (actionIndex: Int) -> Unit = {},
    modifier: Modifier = Modifier,
    applyHmiTheme: Boolean = true,
    useIntrinsicCardSize: Boolean = false,
    registerContainerClicksWithClickableChildren: Boolean = false,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val containerModifier = if (useIntrinsicCardSize) {
        modifier
            .size(width = scene.widthPx.dp, height = scene.heightPx.dp)
            .clipToBounds()
    } else {
        modifier.clipToBounds()
    }

    Box(modifier = containerModifier) {
        RenderRcNode(
            node = scene.root,
            baseModifier = Modifier,
            knobState = knobState,
            theme = theme,
            applyHmiTheme = applyHmiTheme,
            registerContainerClicksWithClickableChildren = registerContainerClicksWithClickableChildren,
            onHostAction = onHostAction,
            onLocalAction = onLocalAction,
        )
    }
}

internal fun RcSceneNode.hasClickableDescendant(): Boolean = when (this) {
    is RcSceneNode.Box -> children.any { it.isClickableOrHasClickableDescendant() }
    is RcSceneNode.Column -> children.any { it.isClickableOrHasClickableDescendant() }
    is RcSceneNode.Row -> children.any { it.isClickableOrHasClickableDescendant() }
    is RcSceneNode.Text, is RcSceneNode.Image, is RcSceneNode.Spacer -> false
}

private fun RcSceneNode.isClickableOrHasClickableDescendant(): Boolean =
    modifiers.any { it is RcSceneModifier.ClickHostAction || it is RcSceneModifier.ClickLocalAction } ||
        hasClickableDescendant()

@Composable
private fun RenderRcNode(
    node: RcSceneNode,
    baseModifier: Modifier,
    knobState: KnobObserverBuilderState?,
    theme: Theme,
    applyHmiTheme: Boolean,
    registerContainerClicksWithClickableChildren: Boolean,
    onHostAction: (String, String?) -> Unit,
    onLocalAction: (Int) -> Unit,
) {
    val hostActions = node.modifiers.filterIsInstance<RcSceneModifier.ClickHostAction>()
    val localActions = node.modifiers.filterIsInstance<RcSceneModifier.ClickLocalAction>()
    val hasClick = hostActions.isNotEmpty() || localActions.isNotEmpty()
    val dispatchClick: (() -> Unit)? = if (hasClick) {
        {
            localActions.forEach { onLocalAction(it.actionIndex) }
            hostActions.forEach { onHostAction(it.actionName, it.payload) }
        }
    } else null

    val shouldRegisterWithKnob = knobState != null &&
        dispatchClick != null &&
        (registerContainerClicksWithClickableChildren || !node.hasClickableDescendant())

    if (shouldRegisterWithKnob) {
        val activeKnobState = knobState!!
        val activeDispatch = dispatchClick!!
        KnobObserverBuilder(activeKnobState) { allocatedIndex, currentIndex ->
            val isSelected = allocatedIndex == currentIndex
            val invokeClick = CallWhen(currentIndexIs = allocatedIndex) {
                activeDispatch()
            }
            val resolvedModifier = applyRcModifiers(
                base = baseModifier,
                rcModifiers = node.modifiers,
                theme = theme,
                applyHmiTheme = applyHmiTheme,
                isKnobSelected = isSelected,
                onClickOverride = invokeClick,
            )
            RenderRcNodeBody(
                node = node,
                resolvedModifier = resolvedModifier,
                knobState = knobState,
                theme = theme,
                applyHmiTheme = applyHmiTheme,
                isKnobSelected = isSelected,
                registerContainerClicksWithClickableChildren = registerContainerClicksWithClickableChildren,
                onHostAction = onHostAction,
                onLocalAction = onLocalAction,
            )
        }
    } else {
        val resolvedModifier = applyRcModifiers(
            base = baseModifier,
            rcModifiers = node.modifiers,
            theme = theme,
            applyHmiTheme = applyHmiTheme,
            isKnobSelected = false,
            onClickOverride = dispatchClick,
        )
        RenderRcNodeBody(
            node = node,
            resolvedModifier = resolvedModifier,
            knobState = knobState,
            theme = theme,
            applyHmiTheme = applyHmiTheme,
            isKnobSelected = false,
            registerContainerClicksWithClickableChildren = registerContainerClicksWithClickableChildren,
            onHostAction = onHostAction,
            onLocalAction = onLocalAction,
        )
    }
}

@Composable
private fun RenderRcNodeBody(
    node: RcSceneNode,
    resolvedModifier: Modifier,
    knobState: KnobObserverBuilderState?,
    theme: Theme,
    applyHmiTheme: Boolean,
    isKnobSelected: Boolean,
    registerContainerClicksWithClickableChildren: Boolean,
    onHostAction: (String, String?) -> Unit,
    onLocalAction: (Int) -> Unit,
) {
    when (node) {
        is RcSceneNode.Box -> {
            Box(
                modifier = resolvedModifier,
                contentAlignment = toBoxAlignment(node.horizontalAlign, node.verticalAlign),
            ) {
                for (child in node.children) {
                    RenderRcNode(
                        node = child,
                        baseModifier = Modifier,
                        knobState = knobState,
                        theme = theme,
                        applyHmiTheme = applyHmiTheme,
                        registerContainerClicksWithClickableChildren = registerContainerClicksWithClickableChildren,
                        onHostAction = onHostAction,
                        onLocalAction = onLocalAction,
                    )
                }
            }
        }

        is RcSceneNode.Column -> {
            Column(
                modifier = resolvedModifier,
                horizontalAlignment = toHorizontalAlignment(node.horizontalAlign),
                verticalArrangement = toVerticalArrangement(node.verticalArrangement, node.spacedByDp),
            ) {
                for (child in node.children) {
                    val childBase = columnChildWeightModifier(child.modifiers)
                    RenderRcNode(
                        node = child,
                        baseModifier = childBase,
                        knobState = knobState,
                        theme = theme,
                        applyHmiTheme = applyHmiTheme,
                        registerContainerClicksWithClickableChildren = registerContainerClicksWithClickableChildren,
                        onHostAction = onHostAction,
                        onLocalAction = onLocalAction,
                    )
                }
            }
        }

        is RcSceneNode.Row -> {
            Row(
                modifier = resolvedModifier,
                horizontalArrangement = toHorizontalArrangement(node.horizontalArrangement, node.spacedByDp),
                verticalAlignment = toVerticalAlignment(node.verticalAlign),
            ) {
                for (child in node.children) {
                    val childBase = rowChildWeightModifier(child.modifiers)
                    RenderRcNode(
                        node = child,
                        baseModifier = childBase,
                        knobState = knobState,
                        theme = theme,
                        applyHmiTheme = applyHmiTheme,
                        registerContainerClicksWithClickableChildren = registerContainerClicksWithClickableChildren,
                        onHostAction = onHostAction,
                        onLocalAction = onLocalAction,
                    )
                }
            }
        }

        is RcSceneNode.Text -> {
            val textColor = if (isKnobSelected) {
                theme.colors.selectedColor
            } else {
                RemoteComposeThemeMapper.resolveColor(node.colorArgb, theme, applyHmiTheme)
            }
            Text(
                text = node.text,
                modifier = resolvedModifier,
                color = textColor,
                fontSize = node.fontSizeSp.sp,
                lineHeight = (node.fontSizeSp * 1.2f).sp,
                fontWeight = FontWeight(node.fontWeight.coerceIn(100, 900)),
                fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                textAlign = when (node.textAlign) {
                    RcTextAlignKind.CENTER -> TextAlign.Center
                    RcTextAlignKind.END -> TextAlign.End
                    RcTextAlignKind.JUSTIFY -> TextAlign.Justify
                    RcTextAlignKind.START -> TextAlign.Start
                },
                overflow = when (node.overflow) {
                    RcTextOverflowKind.VISIBLE -> TextOverflow.Visible
                    RcTextOverflowKind.ELLIPSIS -> TextOverflow.Ellipsis
                    RcTextOverflowKind.CLIP -> TextOverflow.Clip
                },
                maxLines = node.maxLines,
            )
        }

        is RcSceneNode.Image -> {
            val imageBitmap = remember(node.bitmapId, node.imageBytes) {
                runCatching { SkiaImage.makeFromEncoded(node.imageBytes).toComposeImageBitmap() }.getOrNull()
            }
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = node.contentDescription,
                    modifier = resolvedModifier,
                    contentScale = when (node.contentScale) {
                        RcContentScaleKind.CROP -> ContentScale.Crop
                        RcContentScaleKind.FIT -> ContentScale.Fit
                        RcContentScaleKind.FILL_BOUNDS -> ContentScale.FillBounds
                        RcContentScaleKind.INSIDE -> ContentScale.Inside
                        RcContentScaleKind.NONE -> ContentScale.None
                        RcContentScaleKind.FILL_WIDTH -> ContentScale.FillWidth
                        RcContentScaleKind.FILL_HEIGHT -> ContentScale.FillHeight
                    },
                    alpha = node.alpha,
                )
            } else {
                Spacer(modifier = resolvedModifier)
            }
        }

        is RcSceneNode.Spacer -> {
            Spacer(modifier = resolvedModifier)
        }
    }
}

private fun ColumnScope.columnChildWeightModifier(mods: List<RcSceneModifier>): Modifier {
    val weightMod = mods.filterIsInstance<RcSceneModifier.Height>()
        .firstOrNull { it.kind == RcDimensionKind.WEIGHT && it.value > 0f }
    return if (weightMod != null) Modifier.weight(weightMod.value) else Modifier
}

private fun RowScope.rowChildWeightModifier(mods: List<RcSceneModifier>): Modifier {
    val weightMod = mods.filterIsInstance<RcSceneModifier.Width>()
        .firstOrNull { it.kind == RcDimensionKind.WEIGHT && it.value > 0f }
    return if (weightMod != null) Modifier.weight(weightMod.value) else Modifier
}

private fun applyRcModifiers(
    base: Modifier,
    rcModifiers: List<RcSceneModifier>,
    theme: Theme,
    applyHmiTheme: Boolean,
    isKnobSelected: Boolean,
    onClickOverride: (() -> Unit)?,
): Modifier {
    var m = base
    var clickAttached = false
    var hadBorder = false

    for (op in rcModifiers) {
        m = when (op) {
            is RcSceneModifier.Width -> when (op.kind) {
                RcDimensionKind.FILL -> m.fillMaxWidth()
                RcDimensionKind.EXACT -> m.width(op.value.dp)
                RcDimensionKind.WRAP -> m.wrapContentWidth()
                RcDimensionKind.WEIGHT -> m
            }

            is RcSceneModifier.Height -> when (op.kind) {
                RcDimensionKind.FILL -> m.fillMaxHeight()
                RcDimensionKind.EXACT -> m.height(op.value.dp)
                RcDimensionKind.WRAP -> m.wrapContentHeight()
                RcDimensionKind.WEIGHT -> m
            }

            is RcSceneModifier.ClipRounded -> {
                val shape = RoundedCornerShape(
                    topStart = op.topStart.dp,
                    topEnd = op.topEnd.dp,
                    bottomEnd = op.bottomEnd.dp,
                    bottomStart = op.bottomStart.dp,
                )
                m.clip(shape)
            }

            RcSceneModifier.ClipRect -> m.clipToBounds()

            is RcSceneModifier.Background -> {
                val baseBg = RemoteComposeThemeMapper.resolveColor(op.argb, theme, applyHmiTheme)
                val bg = if (isKnobSelected) {
                    theme.colors.selectedColor.copy(alpha = 0.25f)
                } else {
                    baseBg
                }
                m.background(bg)
            }

            is RcSceneModifier.Border -> {
                hadBorder = true
                val shape = if (op.cornerRadiusDp > 0f) RoundedCornerShape(op.cornerRadiusDp.dp) else RectangleShape
                val borderWidth = if (isKnobSelected) maxOf(op.widthDp, 2f) else op.widthDp.coerceAtLeast(0.5f)
                val borderColor = if (isKnobSelected) {
                    theme.colors.selectedColor
                } else {
                    RemoteComposeThemeMapper.resolveColor(op.argb, theme, applyHmiTheme)
                }
                m.border(width = borderWidth.dp, color = borderColor, shape = shape)
            }

            is RcSceneModifier.Padding -> {
                m.padding(
                    start = op.left.coerceAtLeast(0f).dp,
                    top = op.top.coerceAtLeast(0f).dp,
                    end = op.right.coerceAtLeast(0f).dp,
                    bottom = op.bottom.coerceAtLeast(0f).dp,
                )
            }

            is RcSceneModifier.ClickHostAction,
            is RcSceneModifier.ClickLocalAction,
            -> {
                if (!clickAttached && onClickOverride != null) {
                    clickAttached = true
                    m
                        .clickable { onClickOverride() }
                        .semantics { selected = isKnobSelected }
                } else {
                    m
                }
            }
        }
    }

    if (isKnobSelected && !hadBorder) {
        m = m.border(width = 2.dp, color = theme.colors.selectedColor, shape = RectangleShape)
    }

    return m
}

private fun toBoxAlignment(h: RcHorizontalAlign, v: RcVerticalAlign): Alignment = when (v) {
    RcVerticalAlign.TOP -> when (h) {
        RcHorizontalAlign.START -> Alignment.TopStart
        RcHorizontalAlign.CENTER -> Alignment.TopCenter
        RcHorizontalAlign.END -> Alignment.TopEnd
    }
    RcVerticalAlign.CENTER -> when (h) {
        RcHorizontalAlign.START -> Alignment.CenterStart
        RcHorizontalAlign.CENTER -> Alignment.Center
        RcHorizontalAlign.END -> Alignment.CenterEnd
    }
    RcVerticalAlign.BOTTOM -> when (h) {
        RcHorizontalAlign.START -> Alignment.BottomStart
        RcHorizontalAlign.CENTER -> Alignment.BottomCenter
        RcHorizontalAlign.END -> Alignment.BottomEnd
    }
}

private fun toHorizontalAlignment(h: RcHorizontalAlign): Alignment.Horizontal = when (h) {
    RcHorizontalAlign.START -> Alignment.Start
    RcHorizontalAlign.CENTER -> Alignment.CenterHorizontally
    RcHorizontalAlign.END -> Alignment.End
}

private fun toVerticalAlignment(v: RcVerticalAlign): Alignment.Vertical = when (v) {
    RcVerticalAlign.TOP -> Alignment.Top
    RcVerticalAlign.CENTER -> Alignment.CenterVertically
    RcVerticalAlign.BOTTOM -> Alignment.Bottom
}

private fun toHorizontalArrangement(a: RcArrangement, spacedByDp: Float): Arrangement.Horizontal =
    if (spacedByDp > 0f) {
        Arrangement.spacedBy(spacedByDp.dp, toHorizontalAlignment(RcHorizontalAlign.START))
    } else {
        when (a) {
            RcArrangement.START -> Arrangement.Start
            RcArrangement.CENTER -> Arrangement.Center
            RcArrangement.END -> Arrangement.End
            RcArrangement.SPACE_BETWEEN -> Arrangement.SpaceBetween
            RcArrangement.SPACE_EVENLY -> Arrangement.SpaceEvenly
            RcArrangement.SPACE_AROUND -> Arrangement.SpaceAround
        }
    }

private fun toVerticalArrangement(a: RcArrangement, spacedByDp: Float): Arrangement.Vertical =
    if (spacedByDp > 0f) {
        Arrangement.spacedBy(spacedByDp.dp, toVerticalAlignment(RcVerticalAlign.TOP))
    } else {
        when (a) {
            RcArrangement.START -> Arrangement.Top
            RcArrangement.CENTER -> Arrangement.Center
            RcArrangement.END -> Arrangement.Bottom
            RcArrangement.SPACE_BETWEEN -> Arrangement.SpaceBetween
            RcArrangement.SPACE_EVENLY -> Arrangement.SpaceEvenly
            RcArrangement.SPACE_AROUND -> Arrangement.SpaceAround
        }
    }
