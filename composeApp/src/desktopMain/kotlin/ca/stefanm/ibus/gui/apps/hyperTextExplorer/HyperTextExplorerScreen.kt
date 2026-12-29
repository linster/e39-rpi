package ca.stefanm.ibus.gui.apps.hyperTextExplorer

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
import ca.stefanm.ibus.gui.docs.DebugScreenDocPartition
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
 * Exercises the [HyperTextCanvasScope] builder DSL (backdrop, `boxTarget`, `pointTarget`,
 * custom filter side pane, and custom target detail side pane) with a configurable XY grid.
 */
@ScreenDoc(
    screenName = "HyperTextExplorerScreen",
    description = "Interactive 2D pan-and-zoom HyperText explorer screen for navigating spatial node layouts (#104)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@DebugScreenDocPartition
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

    private data class DemoBoxNode(
        val id: String,
        val label: String,
        val xDp: Dp,
        val yDp: Dp,
        val widthDp: Dp,
        val heightDp: Dp,
        val description: String,
    )

    override val logTag: String = TAG

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = HyperTextExplorerScreen::class.java

    @Composable
    override fun rememberSnapIn(
        incomingResult: Navigator.IncomingResult?,
    ): HyperTextExplorerSnapIn<String> {
        var gridFilter by remember { mutableStateOf(GridDensityFilter.NORMAL) }
        val demoBoxes = remember {
            listOf(
                DemoBoxNode("origin", "Origin", 16.dp, 32.dp, 84.dp, 32.dp, "Logical origin of the XY plane"),
                DemoBoxNode("node-a", "Node A", 130.dp, 50.dp, 88.dp, 32.dp, "Sample spatial box node A"),
                DemoBoxNode("center", "Canvas Center", 540.dp, 370.dp, 120.dp, 40.dp, "Center point of the 1200×800 dp canvas"),
            )
        }

        return remember {
            object : HyperTextExplorerSnapIn<String> {
                override val title: String = "HyperText Explorer"

                @Composable
                override fun activeFilterSummary(): String? = gridFilter.summary

                @Composable
                override fun rememberCanvas(): HyperTextCanvas<String> =
                    rememberHyperTextCanvas(gridFilter) {
                        size(1200.dp, 800.dp)

                        backdrop { zoomScale ->
                            FramedXYGridBackdrop(
                                zoomScale = zoomScale,
                                majorStepDp = gridFilter.majorStepDp,
                                minorStepDp = gridFilter.minorStepDp,
                            )
                        }

                        boxTargets(
                            items = demoBoxes,
                            id = { it.id },
                            label = { it.label },
                            x = { it.xDp },
                            y = { it.yDp },
                            width = { it.widthDp },
                            height = { it.heightDp },
                            payload = { it.description },
                        ) {
                            DefaultTargetBox()
                        }

                        pointTarget(
                            id = "pin-info",
                            label = "Info Pin",
                            x = 275.dp,
                            y = 104.dp,
                            payload = "Fixed-size SelectablePoi-style point target anchored at (275, 104) dp",
                        ) {
                            DefaultPointPin()
                        }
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
                                "Anchor: (${target.xDp.value.toInt()}, ${target.yDp.value.toInt()}) dp · ${target.scalePolicy.name}",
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
