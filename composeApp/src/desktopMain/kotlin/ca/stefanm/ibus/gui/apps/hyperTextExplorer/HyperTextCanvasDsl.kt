package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import kotlin.math.roundToInt

/** How an overlay's `(x, y)` coordinate aligns with its rendered bounds. */
enum class OverlayAnchor {
    TOP_LEFT,
    CENTER,
}

/** How an overlay's rendered size responds when the canvas is zoomed. */
enum class OverlayScalePolicy {
    /** Position AND dimensions scale with `zoomScale` (flowchart / diagram boxes). */
    SCALE_WITH_CANVAS,

    /** Position scales with `zoomScale`, while the composable stays at its natural screen size (map-style pins / markers). */
    FIXED_SIZE_AT_POINT,
}

/** Non-interactive visual element placed at `(xDp, yDp)` on the canvas. */
@Immutable
data class PlacedDecoration(
    val id: String,
    val xDp: Dp,
    val yDp: Dp,
    val widthDp: Dp?,
    val heightDp: Dp?,
    val anchor: OverlayAnchor,
    val scalePolicy: OverlayScalePolicy,
    val content: @Composable (zoomScale: Float) -> Unit,
)

/** Interactive target descriptor paired with its lazily-composed overlay body. */
@Immutable
data class PlacedTarget<T>(
    val target: HyperTextTarget<T>,
    val autoClick: Boolean = true,
    val content: @Composable HyperTextTargetScope<T>.() -> Unit,
)

/**
 * Immutable spatial scene built by [HyperTextCanvasScope] and rendered by
 * [HyperTextExplorerBaseScreen].
 *
 * All target metadata ([targets]) is collected up front so the base explorer knows the
 * total target count (`of N`), supports off-screen `panToTarget(id)`, and performs viewport
 * culling before composing any visible target overlays.
 */
@Immutable
data class HyperTextCanvas<T>(
    val sizeDp: DpSize,
    val backdrops: List<@Composable BoxScope.(zoomScale: Float, focusedTargetId: String?) -> Unit>,
    val decorations: List<PlacedDecoration>,
    val targets: List<PlacedTarget<T>>,
) {
    val targetDescriptors: List<HyperTextTarget<T>>
        get() = targets.map { it.target }
}

/**
 * Receiver scope available inside every [boxTarget] / [pointTarget] composable overlay.
 */
interface HyperTextTargetScope<T> {
    val target: HyperTextTarget<T>
    val id: String get() = target.id
    val label: String get() = target.label
    val payload: T get() = target.payload
    val zoomScale: Float

    /** 1-based position among currently visible targets in the viewport. */
    val visibleIndex: Int
    val isTargetsModeActive: Boolean

    /** True when the BMW knob is focused on this target while in `TARGETS` mode. */
    val isFocused: Boolean
    val actions: HyperTextExplorerActions<T>

    // Escape hatch for SelectablePoi-style direct KnobObserverBuilderScope access if needed.
    val knobScope: KnobObserverBuilderScope
    val allocatedIndex: Int
    val currentIndex: Int

    /** Opens the snap-in's `TargetSidePane` for this target. */
    fun activate()
}

@DslMarker
annotation class HyperTextCanvasDsl

/**
 * LazyColumn-style builder DSL for constructing a [HyperTextCanvas] (#104).
 *
 * Runs synchronously (non-`@Composable`) to register canvas dimensions, backdrop layers,
 * non-interactive decorations, and `boxTarget` / `pointTarget` hot targets. Target
 * composables are only composed when intersecting the visible viewport.
 */
@HyperTextCanvasDsl
class HyperTextCanvasScope<T> {
    private var explicitSizeDp: DpSize? = null
    private val backdrops = mutableListOf<@Composable BoxScope.(zoomScale: Float, focusedTargetId: String?) -> Unit>()
    private val decorations = mutableListOf<PlacedDecoration>()
    private val targets = mutableListOf<PlacedTarget<T>>()

    fun size(width: Dp, height: Dp) {
        explicitSizeDp = DpSize(width, height)
    }

    fun size(size: DpSize) {
        explicitSizeDp = size
    }

    /** Adds a background composable layer spanning the full scaled canvas. */
    fun backdrop(content: @Composable BoxScope.(zoomScale: Float) -> Unit) {
        backdrops.add { zoomScale, _ -> content(zoomScale) }
    }

    /** Adds a background composable layer that also observes the currently focused target ID (if any). */
    fun backdropWithFocus(content: @Composable BoxScope.(zoomScale: Float, focusedTargetId: String?) -> Unit) {
        backdrops.add(content)
    }

    /** Places a non-interactive decoration overlay on the canvas (excluded from `TARGETS` knob cycling). */
    fun decoration(
        id: String,
        x: Dp,
        y: Dp,
        width: Dp? = null,
        height: Dp? = null,
        anchor: OverlayAnchor = OverlayAnchor.TOP_LEFT,
        scalePolicy: OverlayScalePolicy = OverlayScalePolicy.FIXED_SIZE_AT_POINT,
        content: @Composable (zoomScale: Float) -> Unit,
    ) {
        decorations.add(
            PlacedDecoration(
                id = id,
                xDp = x,
                yDp = y,
                widthDp = width,
                heightDp = height,
                anchor = anchor,
                scalePolicy = scalePolicy,
                content = content,
            )
        )
    }

    /**
     * Registers a rectangular hot target whose position AND size scale with `zoomScale`
     * (ideal for flowcharts, screen cards, and schematic zones).
     */
    fun boxTarget(
        id: String,
        label: String,
        x: Dp,
        y: Dp,
        width: Dp,
        height: Dp,
        payload: T,
        anchor: OverlayAnchor = OverlayAnchor.TOP_LEFT,
        autoClick: Boolean = true,
        content: @Composable HyperTextTargetScope<T>.() -> Unit = { DefaultTargetBox() },
    ) {
        targets.add(
            PlacedTarget(
                target = HyperTextTarget(
                    id = id,
                    label = label,
                    xDp = x,
                    yDp = y,
                    widthDp = width,
                    heightDp = height,
                    anchor = anchor,
                    scalePolicy = OverlayScalePolicy.SCALE_WITH_CANVAS,
                    payload = payload,
                ),
                autoClick = autoClick,
                content = content,
            )
        )
    }

    /** Batch-registers rectangular [boxTarget] entries from [items]. */
    fun <Item> boxTargets(
        items: List<Item>,
        id: (Item) -> String,
        label: (Item) -> String,
        x: (Item) -> Dp,
        y: (Item) -> Dp,
        width: (Item) -> Dp,
        height: (Item) -> Dp,
        payload: (Item) -> T,
        anchor: OverlayAnchor = OverlayAnchor.TOP_LEFT,
        autoClick: Boolean = true,
        content: @Composable HyperTextTargetScope<T>.(Item) -> Unit = { DefaultTargetBox() },
    ) {
        items.forEach { item ->
            boxTarget(
                id = id(item),
                label = label(item),
                x = x(item),
                y = y(item),
                width = width(item),
                height = height(item),
                payload = payload(item),
                anchor = anchor,
                autoClick = autoClick,
            ) {
                content(item)
            }
        }
    }

    /**
     * Registers a fixed-screen-size point target anchored at `(x * zoomScale, y * zoomScale)`
     * (like `MapWidget.SelectablePoi` pins, mind-map markers, or info callouts).
     */
    fun pointTarget(
        id: String,
        label: String,
        x: Dp,
        y: Dp,
        payload: T,
        anchor: OverlayAnchor = OverlayAnchor.CENTER,
        hitDiameter: Dp = 24.dp,
        autoClick: Boolean = true,
        content: @Composable HyperTextTargetScope<T>.() -> Unit = { DefaultPointPin() },
    ) {
        targets.add(
            PlacedTarget(
                target = HyperTextTarget(
                    id = id,
                    label = label,
                    xDp = x,
                    yDp = y,
                    widthDp = hitDiameter,
                    heightDp = hitDiameter,
                    anchor = anchor,
                    scalePolicy = OverlayScalePolicy.FIXED_SIZE_AT_POINT,
                    payload = payload,
                ),
                autoClick = autoClick,
                content = content,
            )
        )
    }

    /** Batch-registers fixed-size [pointTarget] entries from [items]. */
    fun <Item> pointTargets(
        items: List<Item>,
        id: (Item) -> String,
        label: (Item) -> String,
        x: (Item) -> Dp,
        y: (Item) -> Dp,
        payload: (Item) -> T,
        anchor: OverlayAnchor = OverlayAnchor.CENTER,
        hitDiameter: Dp = 24.dp,
        autoClick: Boolean = true,
        content: @Composable HyperTextTargetScope<T>.(Item) -> Unit = { DefaultPointPin() },
    ) {
        items.forEach { item ->
            pointTarget(
                id = id(item),
                label = label(item),
                x = x(item),
                y = y(item),
                payload = payload(item),
                anchor = anchor,
                hitDiameter = hitDiameter,
                autoClick = autoClick,
            ) {
                content(item)
            }
        }
    }

    internal fun build(): HyperTextCanvas<T> {
        val computedSize = explicitSizeDp ?: computeAutoBounds()
        return HyperTextCanvas(
            sizeDp = computedSize,
            backdrops = backdrops.toList(),
            decorations = decorations.toList(),
            targets = targets.toList(),
        )
    }

    private fun computeAutoBounds(padding: Dp = 40.dp): DpSize {
        var maxX = 0f
        var maxY = 0f
        targets.forEach { placed ->
            val t = placed.target
            val right = when (t.anchor) {
                OverlayAnchor.TOP_LEFT -> t.xDp.value + t.widthDp.value
                OverlayAnchor.CENTER -> t.xDp.value + t.widthDp.value / 2f
            }
            val bottom = when (t.anchor) {
                OverlayAnchor.TOP_LEFT -> t.yDp.value + t.heightDp.value
                OverlayAnchor.CENTER -> t.yDp.value + t.heightDp.value / 2f
            }
            if (right > maxX) maxX = right
            if (bottom > maxY) maxY = bottom
        }
        decorations.forEach { d ->
            val right = d.xDp.value + (d.widthDp?.value ?: 0f)
            val bottom = d.yDp.value + (d.heightDp?.value ?: 0f)
            if (right > maxX) maxX = right
            if (bottom > maxY) maxY = bottom
        }
        if (maxX <= 0f || maxY <= 0f) return HyperTextViewportState.DEFAULT_CONTENT_SIZE_DP
        return DpSize((maxX + padding.value).dp, (maxY + padding.value).dp)
    }
}

fun <T> buildHyperTextCanvas(
    block: HyperTextCanvasScope<T>.() -> Unit,
): HyperTextCanvas<T> = HyperTextCanvasScope<T>().apply(block).build()

@Composable
fun <T> rememberHyperTextCanvas(
    vararg keys: Any?,
    block: HyperTextCanvasScope<T>.() -> Unit,
): HyperTextCanvas<T> = remember(*keys) { buildHyperTextCanvas(block) }

/**
 * Default rectangular target card rendered inside [boxTarget].
 */
@Composable
fun HyperTextTargetScope<*>.DefaultTargetBox(
    modifier: Modifier = Modifier,
) {
    val colors = ThemeWrapper.ThemeHandle.current.colors
    val smallItem = ThemeWrapper.ThemeHandle.current.smallItem
    val borderColor = if (isFocused) {
        colors.selectedColor
    } else {
        colors.textMenuColorAccent.copy(alpha = 0.7f)
    }
    val fillColor = if (isFocused) {
        colors.selectedColor.copy(alpha = 0.22f)
    } else {
        colors.menuBackground.copy(alpha = 0.65f)
    }
    val borderWidth = if (isFocused) 2.5.dp else 1.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(fillColor, RoundedCornerShape(4.dp))
            .border(borderWidth, borderColor, RoundedCornerShape(4.dp))
            .semantics { selected = isFocused }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = colors.TEXT_WHITE,
            fontSize = smallItem.fontSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Default fixed-size pin + label marker rendered inside [pointTarget] (inspired by `MapWidget.SelectablePoi`).
 */
@Composable
fun HyperTextTargetScope<*>.DefaultPointPin(
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val colors = ThemeWrapper.ThemeHandle.current.colors
    val smallItem = ThemeWrapper.ThemeHandle.current.smallItem
    val ringColor = if (isFocused) colors.selectedColor else colors.textMenuColorAccent
    val borderWidth = if (isFocused) 2.dp else 1.dp

    Row(
        modifier = modifier
            .background(colors.menuBackground.copy(alpha = 0.85f), RoundedCornerShape(50))
            .border(borderWidth, ringColor, RoundedCornerShape(50))
            .semantics { selected = isFocused }
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(modifier = Modifier.size(10.dp)) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = ringColor, radius = r, center = c)
            drawCircle(color = Color.White, radius = r * 0.35f, center = c)
        }
        if (showLabel) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                color = colors.TEXT_WHITE,
                fontSize = smallItem.fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Places [content] at `(xDp * zoomScale, yDp * zoomScale)` inside the parent scaled canvas
 * using [anchor] (`TOP_LEFT` or `CENTER`) and [scalePolicy] (`SCALE_WITH_CANVAS` or
 * `FIXED_SIZE_AT_POINT`, measuring at intrinsic size like `MapWidget.PoiOverlayLayer`).
 */
@Composable
internal fun BoxScope.CanvasPlacedOverlay(
    xDp: Dp,
    yDp: Dp,
    widthDp: Dp?,
    heightDp: Dp?,
    zoomScale: Float,
    anchor: OverlayAnchor,
    scalePolicy: OverlayScalePolicy,
    autoClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val childModifier = Modifier
        .let { base ->
            when (scalePolicy) {
                OverlayScalePolicy.SCALE_WITH_CANVAS -> {
                    if (widthDp != null && heightDp != null) {
                        base.size(
                            width = (widthDp * zoomScale).coerceAtLeast(20.dp),
                            height = (heightDp * zoomScale).coerceAtLeast(16.dp),
                        )
                    } else {
                        base
                    }
                }
                OverlayScalePolicy.FIXED_SIZE_AT_POINT -> base
            }
        }
        .let { sized ->
            if (autoClick != null) sized.clickable { autoClick() } else sized
        }

    Layout(
        modifier = Modifier.matchParentSize(),
        content = {
            Box(modifier = childModifier) {
                content()
            }
        },
    ) { measurables, constraints ->
        val xPx = (xDp * zoomScale).toPx()
        val yPx = (yDp * zoomScale).toPx()
        val placeable = measurables.firstOrNull()?.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (placeable != null) {
                val placeX = when (anchor) {
                    OverlayAnchor.TOP_LEFT -> xPx.roundToInt()
                    OverlayAnchor.CENTER -> (xPx - placeable.width / 2f).roundToInt()
                }
                val placeY = when (anchor) {
                    OverlayAnchor.TOP_LEFT -> yPx.roundToInt()
                    OverlayAnchor.CENTER -> (yPx - placeable.height / 2f).roundToInt()
                }
                placeable.place(placeX, placeY)
            }
        }
    }
}
