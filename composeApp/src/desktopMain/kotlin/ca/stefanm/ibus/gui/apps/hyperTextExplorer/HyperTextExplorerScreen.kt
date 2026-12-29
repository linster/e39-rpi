package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import javax.inject.Named

/**
 * Default / sandbox concrete [HyperTextExplorerBaseScreen] app (#104).
 *
 * Exercises the base explorer's snap-in hooks (arbitrary XY canvas surface, visible-only
 * XY target overlays, custom filter side pane, and custom target detail side pane) with a
 * configurable XY coordinate grid.
 */
@ScreenDoc(
    screenName = "HyperTextExplorerScreen",
    description = "Interactive 2D pan-and-zoom HyperText explorer screen for navigating spatial node layouts (#104)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@AppsScreenDocPartition
@AutoDiscover
class HyperTextExplorerScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    knobListenerServiceMain: KnobListenerService,

    @Named(ApplicationModule.KNOB_LISTENER_MAIN_AUX)
    knobListenerServiceMainAux: KnobListenerService,

    modalMenuService: ModalMenuService,
    logger: Logger,
    navigationNodeTraverser: NavigationNodeTraverser,
    trackButtonArbiter: TrackButtonArbiter,
    bottomBarController: BottomBarController,
) : HyperTextExplorerBaseScreen<String>(
    knobListenerServiceMain = knobListenerServiceMain,
    knobListenerServiceMainAux = knobListenerServiceMainAux,
    modalMenuService = modalMenuService,
    logger = logger,
    navigationNodeTraverser = navigationNodeTraverser,
    trackButtonArbiter = trackButtonArbiter,
    bottomBarController = bottomBarController,
) {

    companion object {
        const val TAG = "HyperTextExplorerScreen"
    }

    enum class GridDensityFilter(
        val label: String,
        val summary: String?,
        val majorStepDp: Dp,
        val minorStepDp: Dp,
    ) {
        NORMAL("Normal (100 dp)", null, 100.dp, 50.dp),
        FINE("Fine (50 dp)", "Fine", 50.dp, 25.dp),
        COARSE("Coarse (200 dp)", "Coarse", 200.dp, 100.dp),
    }

    override val logTag: String = TAG

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = HyperTextExplorerScreen::class.java

    @Composable
    override fun rememberSnapIn(
        incomingResult: Navigator.IncomingResult?,
    ): HyperTextExplorerSnapIn<String> {
        var gridFilter by remember { mutableStateOf(GridDensityFilter.NORMAL) }
        return remember(gridFilter) {
            object : HyperTextExplorerSnapIn<String> {
                override val title: String = "HyperText Explorer"

                @Composable
                override fun activeFilterSummary(): String? = gridFilter.summary

                @Composable
                override fun rememberTargets(): List<HyperTextTarget<String>> = remember {
                    listOf(
                        HyperTextTarget(
                            id = "origin",
                            label = "Origin",
                            xDp = 16.dp,
                            yDp = 32.dp,
                            widthDp = 84.dp,
                            heightDp = 32.dp,
                            payload = "Logical origin of the XY plane",
                        ),
                        HyperTextTarget(
                            id = "node-a",
                            label = "Node A",
                            xDp = 130.dp,
                            yDp = 50.dp,
                            widthDp = 88.dp,
                            heightDp = 32.dp,
                            payload = "Sample spatial node A",
                        ),
                        HyperTextTarget(
                            id = "node-b",
                            label = "Node B",
                            xDp = 240.dp,
                            yDp = 92.dp,
                            widthDp = 88.dp,
                            heightDp = 32.dp,
                            payload = "Sample spatial node B",
                        ),
                        HyperTextTarget(
                            id = "center",
                            label = "Canvas Center",
                            xDp = 540.dp,
                            yDp = 370.dp,
                            widthDp = 120.dp,
                            heightDp = 40.dp,
                            payload = "Center point of the 1200×800 dp canvas",
                        ),
                    )
                }

                @Composable
                override fun BoxScope.CanvasSurface(
                    zoomScale: Float,
                    focusedTargetId: String?,
                    actions: HyperTextExplorerActions<String>,
                ) {
                    FramedXYGridBackdrop(
                        zoomScale = zoomScale,
                        majorStepDp = gridFilter.majorStepDp,
                        minorStepDp = gridFilter.minorStepDp,
                    )
                }

                @Composable
                override fun TargetSidePane(
                    target: HyperTextTarget<String>,
                    actions: HyperTextExplorerActions<String>,
                ) {
                    SidePanelMenu.SmoothScrollSidePanelMenu(
                        title = target.label,
                        tag = "$TAG:target",
                        onGoBack = { actions.closeSidePane() },
                        text = {
                            SidePanelMenu.InfoLabel(target.payload, FontWeight.Normal)
                            SidePanelMenu.InfoLabel(
                                "Bounds: (${target.xDp.value.toInt()}, ${target.yDp.value.toInt()}) " +
                                    "${target.widthDp.value.toInt()}×${target.heightDp.value.toInt()} dp",
                                FontWeight.Light,
                            )
                        },
                        buttons = listOf(
                            TextMenuItem(
                                title = "Center on Target",
                                onClicked = {
                                    actions.panToTarget(target.id)
                                    actions.closeSidePane()
                                },
                            ),
                            TextMenuItem(
                                title = "Return to Toolbar",
                                onClicked = { actions.returnToToolbar() },
                            ),
                        ),
                    )
                }

                @Composable
                override fun FilterSidePane(
                    actions: HyperTextExplorerActions<String>,
                ) {
                    SidePanelMenu.SmoothScrollSidePanelMenu(
                        title = "Filter Canvas",
                        tag = "$TAG:filter",
                        onGoBack = { actions.closeSidePane() },
                        text = {
                            SidePanelMenu.InfoLabel("Grid density:", FontWeight.Bold)
                            SidePanelMenu.InfoLabel("Current: ${gridFilter.label}", FontWeight.Light)
                        },
                        buttons = GridDensityFilter.entries.map { option ->
                            TextMenuItem(
                                title = if (option == gridFilter) "✓ ${option.label}" else option.label,
                                onClicked = {
                                    gridFilter = option
                                    actions.closeSidePane()
                                },
                            )
                        },
                    )
                }

                override fun formatTargetFooter(
                    currentVisibleIndex1Based: Int,
                    visibleCount: Int,
                    totalCount: Int,
                    focusedTarget: HyperTextTarget<String>?,
                ): String {
                    val base = "Markers ($currentVisibleIndex1Based/$visibleCount of $totalCount)"
                    return if (focusedTarget != null) "$base — ${focusedTarget.label}" else base
                }
            }
        }
    }
}
