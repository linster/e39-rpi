package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * State holder for the 2D scrollable, pannable, and zoomable XY canvas in
 * [HyperTextExplorerScreen] (#104).
 */
@Stable
class HyperTextViewportState(
    private val scope: CoroutineScope,
    val horizontalScrollState: ScrollState,
    val verticalScrollState: ScrollState,
    initialContentSizeDp: DpSize = DEFAULT_CONTENT_SIZE_DP,
    initialZoom: Float = 1f,
) {
    companion object {
        const val ZOOM_MIN = 0.25f
        const val ZOOM_MAX = 4.0f
        const val KNOB_PAN_STEP_PX = 24f
        const val WHEEL_ZOOM_STEP_FACTOR = 1.1f
        val DEFAULT_CONTENT_SIZE_DP = DpSize(1200.dp, 800.dp)

        internal fun clampZoom(scale: Float): Float = scale.coerceIn(ZOOM_MIN, ZOOM_MAX)

        internal fun computeFitWidthScale(viewportWidthPx: Int, contentWidthPx: Float): Float? {
            if (viewportWidthPx <= 0 || contentWidthPx <= 0f) return null
            return clampZoom(viewportWidthPx.toFloat() / contentWidthPx)
        }

        internal fun computeFitHeightScale(viewportHeightPx: Int, contentHeightPx: Float): Float? {
            if (viewportHeightPx <= 0 || contentHeightPx <= 0f) return null
            return clampZoom(viewportHeightPx.toFloat() / contentHeightPx)
        }

        internal fun computeFitAllScale(
            viewportWidthPx: Int,
            viewportHeightPx: Int,
            contentWidthPx: Float,
            contentHeightPx: Float,
        ): Float? {
            val w = computeFitWidthScale(viewportWidthPx, contentWidthPx) ?: return null
            val h = computeFitHeightScale(viewportHeightPx, contentHeightPx) ?: return null
            return minOf(w, h)
        }

        internal fun computeCenterPreservingScroll(
            currentScrollX: Int,
            currentScrollY: Int,
            viewportWidthPx: Int,
            viewportHeightPx: Int,
            oldScale: Float,
            newScale: Float,
        ): IntOffset {
            if (viewportWidthPx <= 0 || viewportHeightPx <= 0 || oldScale <= 0f) {
                return IntOffset(currentScrollX.coerceAtLeast(0), currentScrollY.coerceAtLeast(0))
            }
            val ratio = newScale / oldScale
            val centerX = currentScrollX + viewportWidthPx / 2f
            val centerY = currentScrollY + viewportHeightPx / 2f
            val targetX = (centerX * ratio - viewportWidthPx / 2f).roundToInt().coerceAtLeast(0)
            val targetY = (centerY * ratio - viewportHeightPx / 2f).roundToInt().coerceAtLeast(0)
            return IntOffset(targetX, targetY)
        }

        internal fun rectsIntersect(
            aLeft: Float,
            aTop: Float,
            aRight: Float,
            aBottom: Float,
            bLeft: Float,
            bTop: Float,
            bRight: Float,
            bBottom: Float,
        ): Boolean = aRight > bLeft && aLeft < bRight && aBottom > bTop && aTop < bBottom
    }

    var contentSizeDp: DpSize by mutableStateOf(initialContentSizeDp)

    var zoomScale: Float by mutableFloatStateOf(clampZoom(initialZoom))
        private set

    val zoomPercent: Int
        get() = (zoomScale * 100f).roundToInt()

    var viewportSizePx: IntSize by mutableStateOf(IntSize.Zero)
        private set

    /**
     * Scroll offset queued to be applied after a zoom change updates the scaled content bounds.
     */
    internal var pendingScrollTarget: IntOffset? by mutableStateOf(null)
        private set

    fun updateViewport(sizePx: IntSize) {
        if (sizePx != viewportSizePx) {
            viewportSizePx = sizePx
        }
    }

    fun setZoom(targetScale: Float, preserveCenter: Boolean = true) {
        val oldScale = zoomScale
        val newScale = clampZoom(targetScale)
        if (newScale == oldScale) return

        if (preserveCenter && viewportSizePx.width > 0 && viewportSizePx.height > 0) {
            pendingScrollTarget = computeCenterPreservingScroll(
                currentScrollX = horizontalScrollState.value,
                currentScrollY = verticalScrollState.value,
                viewportWidthPx = viewportSizePx.width,
                viewportHeightPx = viewportSizePx.height,
                oldScale = oldScale,
                newScale = newScale,
            )
        }
        zoomScale = newScale
    }

    fun zoomBy(factor: Float, preserveCenter: Boolean = true) {
        if (factor <= 0f) return
        setZoom(zoomScale * factor, preserveCenter = preserveCenter)
    }

    fun panBy(dxPx: Float, dyPx: Float) {
        scope.launch {
            panByImmediate(dxPx, dyPx)
        }
    }

    suspend fun panByImmediate(dxPx: Float, dyPx: Float) {
        pendingScrollTarget = null
        if (dxPx != 0f) horizontalScrollState.scrollBy(dxPx)
        if (dyPx != 0f) verticalScrollState.scrollBy(dyPx)
    }

    fun panToHorizontalStart() {
        pendingScrollTarget = null
        scope.launch { horizontalScrollState.scrollTo(0) }
    }

    fun panToHorizontalEnd() {
        pendingScrollTarget = null
        scope.launch { horizontalScrollState.scrollTo(horizontalScrollState.maxValue) }
    }

    fun panToVerticalStart() {
        pendingScrollTarget = null
        scope.launch { verticalScrollState.scrollTo(0) }
    }

    fun panToVerticalEnd() {
        pendingScrollTarget = null
        scope.launch { verticalScrollState.scrollTo(verticalScrollState.maxValue) }
    }

    /**
     * Centers the viewport on the unscaled canvas point ([xDp], [yDp]) at the current [zoomScale].
     */
    fun panToCanvasPoint(xDp: Dp, yDp: Dp, density: Density) {
        val scaledXPx = with(density) { (xDp * zoomScale).toPx() }
        val scaledYPx = with(density) { (yDp * zoomScale).toPx() }
        val targetX = (scaledXPx - viewportSizePx.width / 2f).roundToInt().coerceAtLeast(0)
        val targetY = (scaledYPx - viewportSizePx.height / 2f).roundToInt().coerceAtLeast(0)
        pendingScrollTarget = null
        scope.launch {
            horizontalScrollState.scrollTo(targetX.coerceIn(0, horizontalScrollState.maxValue))
            verticalScrollState.scrollTo(targetY.coerceIn(0, verticalScrollState.maxValue))
        }
    }

    /**
     * Returns true if the unscaled canvas rect ([xDp], [yDp], [widthDp], [heightDp])
     * intersects the currently visible scrolled viewport at [zoomScale], accounting for
     * [anchor] and [scalePolicy].
     */
    fun isRectVisible(
        xDp: Dp,
        yDp: Dp,
        widthDp: Dp,
        heightDp: Dp,
        density: Density,
        anchor: OverlayAnchor = OverlayAnchor.TOP_LEFT,
        scalePolicy: OverlayScalePolicy = OverlayScalePolicy.SCALE_WITH_CANVAS,
    ): Boolean {
        if (viewportSizePx.width <= 0 || viewportSizePx.height <= 0) return false
        val anchorXPx = with(density) { (xDp * zoomScale).toPx() }
        val anchorYPx = with(density) { (yDp * zoomScale).toPx() }
        val wPx = when (scalePolicy) {
            OverlayScalePolicy.SCALE_WITH_CANVAS -> with(density) { (widthDp * zoomScale).toPx() }
            OverlayScalePolicy.FIXED_SIZE_AT_POINT -> with(density) { widthDp.toPx() }
        }.coerceAtLeast(1f)
        val hPx = when (scalePolicy) {
            OverlayScalePolicy.SCALE_WITH_CANVAS -> with(density) { (heightDp * zoomScale).toPx() }
            OverlayScalePolicy.FIXED_SIZE_AT_POINT -> with(density) { heightDp.toPx() }
        }.coerceAtLeast(1f)

        val left = when (anchor) {
            OverlayAnchor.TOP_LEFT -> anchorXPx
            OverlayAnchor.CENTER -> anchorXPx - wPx / 2f
        }
        val top = when (anchor) {
            OverlayAnchor.TOP_LEFT -> anchorYPx
            OverlayAnchor.CENTER -> anchorYPx - hPx / 2f
        }
        val right = left + wPx
        val bottom = top + hPx

        val vpLeft = horizontalScrollState.value.toFloat()
        val vpTop = verticalScrollState.value.toFloat()
        val vpRight = vpLeft + viewportSizePx.width.toFloat()
        val vpBottom = vpTop + viewportSizePx.height.toFloat()

        return rectsIntersect(left, top, right, bottom, vpLeft, vpTop, vpRight, vpBottom)
    }

    fun isTargetVisible(target: HyperTextTarget<*>, density: Density): Boolean =
        isRectVisible(
            xDp = target.xDp,
            yDp = target.yDp,
            widthDp = target.widthDp,
            heightDp = target.heightDp,
            density = density,
            anchor = target.anchor,
            scalePolicy = target.scalePolicy,
        )

    fun fitWidth(density: Density) {
        val contentWidthPx = with(density) { contentSizeDp.width.toPx() }
        val scale = computeFitWidthScale(viewportSizePx.width, contentWidthPx) ?: return
        zoomScale = scale
        pendingScrollTarget = IntOffset(0, verticalScrollState.value)
    }

    fun fitHeight(density: Density) {
        val contentHeightPx = with(density) { contentSizeDp.height.toPx() }
        val scale = computeFitHeightScale(viewportSizePx.height, contentHeightPx) ?: return
        zoomScale = scale
        pendingScrollTarget = IntOffset(horizontalScrollState.value, 0)
    }

    fun fitAll(density: Density) {
        val contentWidthPx = with(density) { contentSizeDp.width.toPx() }
        val contentHeightPx = with(density) { contentSizeDp.height.toPx() }
        val scale = computeFitAllScale(
            viewportWidthPx = viewportSizePx.width,
            viewportHeightPx = viewportSizePx.height,
            contentWidthPx = contentWidthPx,
            contentHeightPx = contentHeightPx,
        ) ?: return
        zoomScale = scale
        pendingScrollTarget = IntOffset.Zero
    }

    internal suspend fun consumePendingScrollTarget() {
        val target = pendingScrollTarget ?: return
        horizontalScrollState.scrollTo(target.x.coerceIn(0, horizontalScrollState.maxValue))
        verticalScrollState.scrollTo(target.y.coerceIn(0, verticalScrollState.maxValue))
        pendingScrollTarget = null
    }
}

@Composable
fun rememberHyperTextViewportState(
    initialContentSizeDp: DpSize = HyperTextViewportState.DEFAULT_CONTENT_SIZE_DP,
    initialZoom: Float = 1f,
): HyperTextViewportState {
    val scope = rememberCoroutineScope()
    val horizontalScrollState = rememberScrollState()
    val verticalScrollState = rememberScrollState()
    return remember(scope, horizontalScrollState, verticalScrollState) {
        HyperTextViewportState(
            scope = scope,
            horizontalScrollState = horizontalScrollState,
            verticalScrollState = verticalScrollState,
            initialContentSizeDp = initialContentSizeDp,
            initialZoom = initialZoom,
        )
    }
}
