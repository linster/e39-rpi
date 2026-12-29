package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize

/**
 * A selectable spatial region ("hot target") placed on the unscaled XY plane of a
 * [HyperTextExplorerBaseScreen] (#104).
 */
@Immutable
data class HyperTextTarget<T>(
    val id: String,
    val label: String,
    val xDp: Dp,
    val yDp: Dp,
    val widthDp: Dp,
    val heightDp: Dp,
    val payload: T,
) {
    val centerXDp: Dp get() = xDp + widthDp / 2f
    val centerYDp: Dp get() = yDp + heightDp / 2f
}

/**
 * Host actions exposed by [HyperTextExplorerBaseScreen] to snap-in canvas surfaces,
 * target side panes, and filter side panes.
 */
interface HyperTextExplorerActions<T> {
    val viewportState: HyperTextViewportState

    /** Opens the snap-in's custom target detail side pane for [target]. */
    fun openTargetSidePane(target: HyperTextTarget<T>)

    /** Opens the snap-in's custom filter side pane. */
    fun openFilterSidePane()

    /** Dismisses whichever side pane overlay is currently open. */
    fun closeSidePane()

    /** Centers the viewport on the target with [targetId] if present in the active target list. */
    fun panToTarget(targetId: String)

    /** Centers the viewport on the unscaled canvas point ([xDp], [yDp]). */
    fun panToCanvasPoint(xDp: Dp, yDp: Dp)

    fun goBack()
    fun navigateToRoot()
}

/**
 * Content & UI snap-in contract for [HyperTextExplorerBaseScreen].
 *
 * Concrete explorer apps (e.g., `ScreenDocPartitionExplorerScreen`, future mind-map
 * explorers, etc.) provide an implementation supplying:
 * - an arbitrary [CanvasSurface] composable and its spatial [HyperTextTarget] list,
 * - a custom [TargetSidePane] opened when a canvas item is selected,
 * - an optional custom [FilterSidePane] opened from the north row Filter button, and
 * - a customizable [formatTargetFooter] label for `TARGETS` mode.
 */
interface HyperTextExplorerSnapIn<T> {
    /** Title shown in the top BMW header bar. */
    val title: String

    /** Whether the north button row should include the Filter button. */
    val supportsFiltering: Boolean get() = true

    /**
     * Optional short summary of the active filter criteria (e.g. `"Apps"` or `"All Partitions"`)
     * shown in the header bar alongside the zoom percentage.
     */
    @Composable
    fun activeFilterSummary(): String? = null

    /** Unscaled logical XY canvas bounds (in dp) for the currently filtered view. */
    @Composable
    fun canvasSizeDp(): DpSize = HyperTextViewportState.DEFAULT_CONTENT_SIZE_DP

    /** Active spatial hot targets on the canvas (after applying any filter criteria). */
    @Composable
    fun rememberTargets(): List<HyperTextTarget<T>> = emptyList()

    /**
     * Arbitrary composable rendered inside [ScrollablePanZoomSurface] at [zoomScale].
     *
     * The receiver [BoxScope] spans `(canvasSizeDp.width * zoomScale) x (canvasSizeDp.height * zoomScale)`.
     */
    @Composable
    fun BoxScope.CanvasSurface(
        zoomScale: Float,
        focusedTargetId: String?,
        actions: HyperTextExplorerActions<T>,
    )

    /** Custom side pane rendered via `ModalMenuService.showSidePaneOverlay` when [target] is activated. */
    @Composable
    fun TargetSidePane(
        target: HyperTextTarget<T>,
        actions: HyperTextExplorerActions<T>,
    )

    /** Custom side pane rendered via `ModalMenuService.showSidePaneOverlay` when the north row Filter button is pressed. */
    @Composable
    fun FilterSidePane(
        actions: HyperTextExplorerActions<T>,
    ) {}

    /**
     * Formats the bottom-bar status text when cycling visible targets (e.g.
     * `"Screen Nodes (2/10 of 50)"` or `"Concept (3/5 of 10)"`).
     */
    fun formatTargetFooter(
        currentVisibleIndex1Based: Int,
        visibleCount: Int,
        totalCount: Int,
        focusedTarget: HyperTextTarget<T>?,
    ): String {
        val base = "Targets ($currentVisibleIndex1Based/$visibleCount of $totalCount)"
        return if (focusedTarget != null) "$base — ${focusedTarget.label}" else base
    }
}
