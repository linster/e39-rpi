package ca.stefanm.ibus.gui.docs.explorer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screendoc.GraphSlice
import ca.stefanm.ibus.annotations.screendoc.ScreenNode
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.FramedXYGridBackdrop
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextCanvas
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerActions
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerBaseScreen
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerSnapIn
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextTarget
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.rememberHyperTextCanvas
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.docs.RuntimeScreenDocScanResult
import ca.stefanm.ibus.gui.docs.ScreenDocReflectionScanner
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import javax.inject.Named
import kotlin.math.hypot

/**
 * Interactive runtime `@ScreenDoc` partition explorer app (#104).
 *
 * Subclasses [HyperTextExplorerBaseScreen] to render live `@ScreenDoc` navigation graphs
 * scanned via [ScreenDocReflectionScanner] with:
 * - Default `Apps` partition slice and partition switcher in `FilterSidePane` (resetting to `fitAll` on switch),
 * - Smooth cubic Bezier edges with clearly visible filled arrowheads,
 * - External-partition target cards allowing one-click partition jumping, and
 * - Rich node detail side panes with parameter reasons, Navigator registration status,
 *   outgoing focus links, and direct **Jump to Screen** for parameterless screens.
 */
@ScreenDoc(
    screenName = "ScreenDocPartitionExplorerScreen",
    description = "Interactive pan-and-zoom map of live @ScreenDoc navigation partitions with screen inspection and direct parameterless screen jumping (#104)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@AppsScreenDocPartition
@AutoDiscover
class ScreenDocPartitionExplorerScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    knobListenerServiceMain: KnobListenerService,

    @Named(ApplicationModule.KNOB_LISTENER_MAIN_AUX)
    knobListenerServiceMainAux: KnobListenerService,

    modalMenuService: ModalMenuService,
    logger: Logger,
    navigationNodeTraverser: NavigationNodeTraverser,
    trackButtonArbiter: TrackButtonArbiter,
    bottomBarController: BottomBarController,
    private val reflectionScanner: ScreenDocReflectionScanner,
) : HyperTextExplorerBaseScreen<PlacedScreenDocNode>(
    knobListenerServiceMain = knobListenerServiceMain,
    knobListenerServiceMainAux = knobListenerServiceMainAux,
    modalMenuService = modalMenuService,
    logger = logger,
    navigationNodeTraverser = navigationNodeTraverser,
    trackButtonArbiter = trackButtonArbiter,
    bottomBarController = bottomBarController,
) {
    companion object {
        const val TAG = "ScreenDocPartitionExplorerScreen"
        const val DEFAULT_PARTITION_ID = "partition-apps"
    }

    override val logTag: String = TAG

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ScreenDocPartitionExplorerScreen::class.java

    @Composable
    override fun rememberSnapIn(
        incomingResult: Navigator.IncomingResult?,
    ): HyperTextExplorerSnapIn<PlacedScreenDocNode> {
        val scanResult = remember { reflectionScanner.scanLive() }
        return rememberScreenDocSnapIn(scanResult = scanResult)
    }

    /**
     * Builds the [HyperTextExplorerSnapIn] for [scanResult] using [layoutEngine].
     * Exposed as `internal` so Compose UI and render tests can inject deterministic fixtures
     * or custom [ScreenDocLayoutEngine] implementations.
     */
    @Composable
    internal fun rememberScreenDocSnapIn(
        scanResult: RuntimeScreenDocScanResult,
        layoutEngine: ScreenDocLayoutEngine = LayeredScreenDocLayoutEngine,
        initialPartitionId: String = DEFAULT_PARTITION_ID,
    ): HyperTextExplorerSnapIn<PlacedScreenDocNode> {
        val allSlices: List<GraphSlice> = remember(scanResult) {
            val partitions = scanResult.graph.partitionGraphs.sortedBy { it.title }
            partitions + listOf(scanResult.graph.fullGraph)
        }
        val slicesById = remember(allSlices) { allSlices.associateBy { it.id } }
        val allScreensByFqn = remember(scanResult) {
            scanResult.graph.fullGraph.screens.associateBy { it.fqn }
        }
        val registeredFqns = remember(scanResult) {
            scanResult.registrationDiff.registeredScreens.toSet()
        }

        // Map screen FQN -> most specific (smallest) partition slice containing it for external jumps
        val primarySliceByScreenFqn = remember(scanResult) {
            val specificPartitions = scanResult.graph.partitionGraphs
                .filter { it.id != "partition-allpartitions" }
                .sortedBy { it.screens.size }
            buildMap<String, GraphSlice> {
                for (slice in specificPartitions) {
                    for (screen in slice.screens) {
                        putIfAbsent(screen.fqn, slice)
                    }
                }
            }
        }

        val resolvedInitialId = remember(slicesById, initialPartitionId) {
            when {
                initialPartitionId in slicesById -> initialPartitionId
                DEFAULT_PARTITION_ID in slicesById -> DEFAULT_PARTITION_ID
                else -> allSlices.firstOrNull()?.id ?: scanResult.graph.fullGraph.id
            }
        }

        var selectedSliceId by remember { mutableStateOf(resolvedInitialId) }
        val density = LocalDensity.current

        fun switchPartitionAndFitAll(
            targetSlice: GraphSlice,
            actions: HyperTextExplorerActions<PlacedScreenDocNode>,
        ) {
            selectedSliceId = targetSlice.id
            val nextLayout = layoutEngine.layout(targetSlice, allScreensByFqn)
            actions.viewportState.contentSizeDp = DpSize(nextLayout.widthDp, nextLayout.heightDp)
            actions.viewportState.fitAll(density)
        }

        return remember(scanResult, layoutEngine, allSlices) {
            object : HyperTextExplorerSnapIn<PlacedScreenDocNode> {
                override val title: String = "ScreenDoc Explorer"

                @Composable
                override fun activeFilterSummary(): String {
                    val slice = slicesById[selectedSliceId] ?: scanResult.graph.fullGraph
                    return sliceShortName(slice)
                }

                @Composable
                override fun rememberCanvas(): HyperTextCanvas<PlacedScreenDocNode> {
                    val activeSlice = slicesById[selectedSliceId] ?: scanResult.graph.fullGraph
                    val layout = remember(activeSlice, layoutEngine) {
                        layoutEngine.layout(activeSlice, allScreensByFqn)
                    }

                    return rememberHyperTextCanvas(activeSlice.id, layout) {
                        size(layout.widthDp, layout.heightDp)

                        backdrop { zoom ->
                            FramedXYGridBackdrop(zoomScale = zoom, showLabels = false)
                            CurvedScreenDocEdgesLayer(edges = layout.edges, zoomScale = zoom)
                        }

                        decoration(
                            id = "slice-header:${activeSlice.id}",
                            x = 12.dp,
                            y = 4.dp,
                        ) {
                            Text(
                                text = "${sliceShortName(activeSlice)} (${activeSlice.screens.size} screens)",
                                color = Color(0xFF9BE58A),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        boxTargets(
                            items = layout.nodes,
                            id = { it.fqn },
                            label = { it.label },
                            x = { it.xDp },
                            y = { it.yDp },
                            width = { it.widthDp },
                            height = { it.heightDp },
                            payload = { it },
                        ) { placed ->
                            ScreenDocCardOverlay(
                                placed = placed,
                                isFocused = isFocused,
                                isRegistered = placed.fqn in registeredFqns,
                            )
                        }
                    }
                }

                @Composable
                override fun TargetSidePane(
                    target: HyperTextTarget<PlacedScreenDocNode>,
                    actions: HyperTextExplorerActions<PlacedScreenDocNode>,
                ) {
                    val placed = target.payload
                    val screen = placed.screen
                    val isRegistered = placed.fqn in registeredFqns
                    val activeSlice = slicesById[selectedSliceId] ?: scanResult.graph.fullGraph
                    val activeNodeFqns = remember(activeSlice) {
                        activeSlice.screens.map { it.fqn }.toSet() +
                            activeSlice.externalTargets.keys +
                            listOfNotNull(activeSlice.externalRoot?.rootFqn)
                    }
                    val targetPrimarySlice = primarySliceByScreenFqn[placed.fqn]
                    val isExternalInCurrentSlice =
                        placed.role == ScreenDocNodeRole.EXTERNAL_OTHER_PARTITION ||
                            placed.role == ScreenDocNodeRole.EXTERNAL_ROOT

                    SidePanelMenu.SmoothScrollSidePanelMenu(
                        title = placed.label,
                        tag = "$TAG:target",
                        onGoBack = { actions.closeSidePane() },
                        text = {
                            if (screen != null && screen.description.isNotBlank()) {
                                SidePanelMenu.InfoLabel(screen.description, FontWeight.Normal)
                            }
                            SidePanelMenu.InfoLabel(
                                if (isRegistered) "Navigator: Registered" else "WARNING: Missing from Navigator",
                                FontWeight.Bold,
                            )
                            if (screen != null) {
                                when {
                                    screen.openParameters.isEmpty() -> {
                                        SidePanelMenu.InfoLabel("Parameters: None (direct jump OK)", FontWeight.Light)
                                    }
                                    else -> {
                                        for (p in screen.openParameters) {
                                            val prefix = if (p.required) "Requires" else "Optional"
                                            val reasonPart = if (p.reason.isNotBlank()) " — ${p.reason}" else ""
                                            SidePanelMenu.InfoLabel("$prefix: ${p.parameterTypeName}$reasonPart", FontWeight.Light)
                                        }
                                    }
                                }
                                if (screen.returnsResult) {
                                    val variants = if (screen.resultVariants.isNotEmpty()) {
                                        " (${screen.resultVariants.joinToString(" | ")})"
                                    } else ""
                                    SidePanelMenu.InfoLabel("Returns: ${screen.resultTypeName}$variants", FontWeight.Light)
                                }
                                if (screen.subScreens.isNotEmpty()) {
                                    SidePanelMenu.InfoLabel(
                                        "Sub-screens: ${screen.subScreens.joinToString(", ") { it.name }}",
                                        FontWeight.Light,
                                    )
                                }
                            }
                        },
                        buttons = buildList {
                            if (screen != null && screen.canOpenWithoutParameters && isRegistered) {
                                add(
                                    TextMenuItem(
                                        title = "Jump to Screen",
                                        onClicked = {
                                            actions.closeSidePane()
                                            navigateToScreenByFqn(placed.fqn)
                                        },
                                    )
                                )
                            }

                            if (isExternalInCurrentSlice && targetPrimarySlice != null && targetPrimarySlice.id != selectedSliceId) {
                                add(
                                    TextMenuItem(
                                        title = "Open ${sliceShortName(targetPrimarySlice)} Partition",
                                        onClicked = {
                                            switchPartitionAndFitAll(targetPrimarySlice, actions)
                                            actions.closeSidePane()
                                        },
                                    )
                                )
                            }

                            if (screen != null) {
                                for (edge in screen.navigatesTo) {
                                    val targetScreen = allScreensByFqn[edge.targetFqn]
                                    val targetLabel = targetScreen?.screenName ?: edge.targetFqn.substringAfterLast('.')
                                    if (edge.targetFqn in activeNodeFqns) {
                                        add(
                                            TextMenuItem(
                                                title = "Focus $targetLabel",
                                                onClicked = {
                                                    actions.panToTarget(edge.targetFqn)
                                                    actions.closeSidePane()
                                                },
                                            )
                                        )
                                    } else {
                                        val destSlice = primarySliceByScreenFqn[edge.targetFqn]
                                        if (destSlice != null) {
                                            add(
                                                TextMenuItem(
                                                    title = "Switch to ${sliceShortName(destSlice)} ($targetLabel)",
                                                    onClicked = {
                                                        switchPartitionAndFitAll(destSlice, actions)
                                                        actions.closeSidePane()
                                                    },
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            add(
                                TextMenuItem(
                                    title = "Return to Toolbar",
                                    onClicked = { actions.returnToToolbar() },
                                )
                            )
                        },
                    )
                }

                @Composable
                override fun FilterSidePane(
                    actions: HyperTextExplorerActions<PlacedScreenDocNode>,
                ) {
                    val activeSlice = slicesById[selectedSliceId] ?: scanResult.graph.fullGraph
                    SidePanelMenu.SmoothScrollSidePanelMenu(
                        title = "Select Partition",
                        tag = "$TAG:filter",
                        onGoBack = { actions.closeSidePane() },
                        text = {
                            SidePanelMenu.InfoLabel(
                                "Active: ${sliceShortName(activeSlice)} (${activeSlice.screens.size})",
                                FontWeight.Bold,
                            )
                            SidePanelMenu.InfoLabel(
                                "Switching partition resets zoom to Fit All.",
                                FontWeight.Light,
                            )
                        },
                        buttons = allSlices.map { slice ->
                            val label = "${sliceShortName(slice)} (${slice.screens.size})"
                            val isSelected = slice.id == selectedSliceId
                            TextMenuItem(
                                title = if (isSelected) "✓ $label" else label,
                                onClicked = {
                                    switchPartitionAndFitAll(slice, actions)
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
                    focusedTarget: HyperTextTarget<PlacedScreenDocNode>?,
                ): String {
                    val base = "Screen Nodes ($currentVisibleIndex1Based/$visibleCount of $totalCount)"
                    return if (focusedTarget != null) "$base — ${focusedTarget.label}" else base
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun navigateToScreenByFqn(fqn: String) {
        runCatching {
            val clazz = Class.forName(fqn)
            if (NavigationNode::class.java.isAssignableFrom(clazz)) {
                navigationNodeTraverser.navigateToNode(clazz as Class<out NavigationNode<*>>)
            }
        }.onFailure { err ->
            logger.w(TAG, "Unable to jump to screen $fqn: ${err.message}")
        }
    }

    private fun sliceShortName(slice: GraphSlice): String = when {
        slice.id == "all-screens" -> "All Screens"
        slice.title.startsWith("Partition: ") -> slice.title.removePrefix("Partition: ")
        else -> slice.title
    }
}

/**
 * Renders pleasantly curved cubic Bezier edges with large, clearly visible filled arrowheads
 * oriented along the curve's exact incoming tangent.
 */
@Composable
internal fun CurvedScreenDocEdgesLayer(
    edges: List<PlacedScreenDocEdge>,
    zoomScale: Float,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val strokeWidth = (2.4f * zoomScale.coerceIn(0.75f, 1.5f))
        val arrowLength = (11f * zoomScale.coerceIn(0.75f, 1.35f))
        val arrowHalfWidth = (5.5f * zoomScale.coerceIn(0.75f, 1.35f))
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)

        for (edge in edges) {
            val start = Offset((edge.fromX * zoomScale).toPx(), (edge.fromY * zoomScale).toPx())
            val end = Offset((edge.toX * zoomScale).toPx(), (edge.toY * zoomScale).toPx())
            val edgeColor = if (edge.isExternal) Color(0xFFB4C5D6) else Color(0xFF9AD0F5)

            val (c1, c2) = computeBezierControls(start, end, edge.isBackOrSameColumn, zoomScale)

            // Pull the curve endpoint back slightly so the shaft meets the base of the arrowhead cleanly
            val tangentX = end.x - c2.x
            val tangentY = end.y - c2.y
            val len = hypot(tangentX, tangentY).coerceAtLeast(0.001f)
            val ux = tangentX / len
            val uy = tangentY / len
            val shaftEnd = Offset(end.x - ux * (arrowLength * 0.7f), end.y - uy * (arrowLength * 0.7f))

            val path = Path().apply {
                moveTo(start.x, start.y)
                cubicTo(c1.x, c1.y, c2.x, c2.y, shaftEnd.x, shaftEnd.y)
            }

            drawPath(
                path = path,
                color = edgeColor,
                style = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Round,
                    pathEffect = if (edge.isExternal) dashEffect else null,
                ),
            )

            drawFilledArrowhead(
                tip = end,
                ux = ux,
                uy = uy,
                length = arrowLength,
                halfWidth = arrowHalfWidth,
                color = edgeColor,
            )
        }
    }
}

private fun DrawScope.computeBezierControls(
    start: Offset,
    end: Offset,
    isBackOrSameColumn: Boolean,
    zoomScale: Float,
): Pair<Offset, Offset> {
    if (!isBackOrSameColumn) {
        val dx = (end.x - start.x).coerceAtLeast(24f)
        val tension = (dx * 0.48f).coerceAtLeast(24f * zoomScale)
        return Offset(start.x + tension, start.y) to Offset(end.x - tension, end.y)
    }

    val bow = (36.dp * zoomScale).toPx()
    return if (kotlin.math.abs(start.x - end.x) < 4f) {
        // Same column: bow gracefully to the right
        Offset(start.x + bow, start.y) to Offset(end.x + bow, end.y)
    } else {
        // Back-edge: arc cleanly below both cards
        val midY = maxOf(start.y, end.y) + bow
        Offset(start.x, midY) to Offset(end.x, midY)
    }
}

private fun DrawScope.drawFilledArrowhead(
    tip: Offset,
    ux: Float,
    uy: Float,
    length: Float,
    halfWidth: Float,
    color: Color,
) {
    val baseX = tip.x - ux * length
    val baseY = tip.y - uy * length
    val perpX = -uy
    val perpY = ux

    val left = Offset(baseX + perpX * halfWidth, baseY + perpY * halfWidth)
    val right = Offset(baseX - perpX * halfWidth, baseY - perpY * halfWidth)

    val arrowPath = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(left.x, left.y)
        lineTo(right.x, right.y)
        close()
    }
    drawPath(path = arrowPath, color = color, style = Fill)
}

@Composable
internal fun ScreenDocCardOverlay(
    placed: PlacedScreenDocNode,
    isFocused: Boolean,
    isRegistered: Boolean,
) {
    val colors = ThemeWrapper.ThemeHandle.current.colors
    val fillColor = when (placed.role) {
        ScreenDocNodeRole.ROOT, ScreenDocNodeRole.EXTERNAL_ROOT -> Color(0xFF2D5A27)
        ScreenDocNodeRole.RESULT_RETURNING -> Color(0xFF3A2D5C)
        ScreenDocNodeRole.STANDARD -> Color(0xFF1F3B5C)
        ScreenDocNodeRole.EXTERNAL_OTHER_PARTITION -> Color(0xFF2F3A47)
        ScreenDocNodeRole.EXTERNAL_UNDOCUMENTED -> Color(0xFF4A2E2E)
    }
    val defaultBorderColor = when {
        !isRegistered -> Color(0xFFF3B76B)
        placed.role == ScreenDocNodeRole.ROOT || placed.role == ScreenDocNodeRole.EXTERNAL_ROOT -> Color(0xFF9BE58A)
        placed.role == ScreenDocNodeRole.RESULT_RETURNING -> Color(0xFFC4A8F0)
        placed.role == ScreenDocNodeRole.EXTERNAL_OTHER_PARTITION -> Color(0xFFB4C5D6)
        else -> Color(0xFF79B5DC)
    }
    val borderColor = if (isFocused) colors.selectedColor else defaultBorderColor
    val borderWidth = if (isFocused) 2.5.dp else 1.2.dp
    val isDashed = placed.role == ScreenDocNodeRole.EXTERNAL_OTHER_PARTITION ||
        placed.role == ScreenDocNodeRole.EXTERNAL_UNDOCUMENTED ||
        placed.role == ScreenDocNodeRole.EXTERNAL_ROOT

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(fillColor, RoundedCornerShape(5.dp))
            .then(
                if (isDashed && !isFocused) {
                    Modifier
                } else {
                    Modifier.border(borderWidth, borderColor, RoundedCornerShape(5.dp))
                }
            )
            .semantics { selected = isFocused }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isDashed && !isFocused) {
            Canvas(Modifier.matchParentSize()) {
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 5f), 0f),
                    ),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = placed.label,
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = placed.subtitle,
                color = Color(0xFFCDE6F7),
                fontSize = 7.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
