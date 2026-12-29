@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.use
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarClock
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipRegistry
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import ca.stefanm.ibus.lib.system.TimeZoneSettings
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.inject.Provider

/**
 * Verifies and optionally exports live HMI screenshots for the textbook examples in
 * `docs/hypertext-explorer/README.md` (#104).
 *
 * Set `HYPERTEXT_DOCS_IMG_DIR=docs/hypertext-explorer/images` when running `:composeApp:desktopTest`
 * to regenerate all documentation PNGs.
 */
class HyperTextExplorerDocsRenderTest {

    private data class Harness(
        val mainKnob: KnobListenerService,
        val modalMenuService: ModalMenuService,
        val bottomBarController: BottomBarController,
        val hostScreen: HyperTextExplorerScreen,
    )

    private fun createHarness(): Harness {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        lateinit var main: KnobListenerService
        lateinit var aux: KnobListenerService
        val id = KnobListenerServiceIdentifier(Provider { main }, Provider { aux }, Provider { main })
        main = KnobListenerService(inputFlow, id, SilentLogger)
        aux = KnobListenerService(inputFlow, id, SilentLogger)

        val navigator = Navigator(
            rootNode = object : NavigationNode<Nothing> {
                override val thisClass = this::class.java
                override fun provideMainContent() = @Composable { _: Navigator.IncomingResult? -> }
            },
            logger = SilentLogger,
        )
        val traverser = NavigationNodeTraverser(Provider { navigator }, Provider { emptySet() }, SilentLogger)
        val modal = createTestModalMenuService()
        val bottomBar = BottomBarController(
            bottomBarClock = BottomBarClock(TimeZoneSettings(SilentLogger)),
            statusChipRegistry = BottomBarStatusChipRegistry(emptySet(), { CarPlatformConfiguration.MachineType.E39 }),
            logger = SilentLogger,
        )
        val host = HyperTextExplorerScreen(main, aux, modal, SilentLogger, traverser, TrackButtonArbiter(inputFlow, SilentLogger), bottomBar)
        return Harness(main, modal, bottomBar, host)
    }

    private fun renderE39Png(
        outDir: File?,
        fileName: String,
        content: @Composable (Harness) -> Unit,
    ) {
        val w = 400
        val h = 234
        val harness = createHarness()
        val bytes = ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, w to h),
                MenuWindow.MenuWindowKnobListener provides harness.mainKnob,
                MenuWindow.MenuWindowLogger provides SilentLogger,
            ) {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            content(harness)
                        }
                        harness.bottomBarController.BottomPanelView()
                    }
                    val overlay = harness.modalMenuService.sidePaneOverlay.collectAsState().value
                    overlay.ui?.let { sidePaneUi ->
                        if (overlay.darkenBackground) {
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                        }
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(0.55f).fillMaxHeight())
                            Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                                sidePaneUi()
                            }
                        }
                    }
                }
            }
        }.use { scene ->
            repeat(5) { scene.render() }
            scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                ?: error("Failed to encode PNG for $fileName")
        }
        assertTrue("Docs PNG $fileName should be non-empty", bytes.size > 512)
        outDir?.let { dir ->
            dir.mkdirs()
            File(dir, fileName).writeBytes(bytes)
        }
    }

    @Test
    fun rendersAllTextbookDocumentationExamples() {
        val outDir = System.getenv("HYPERTEXT_DOCS_IMG_DIR")?.takeIf { it.isNotBlank() }?.let(::File)

        // 1. Anatomy screenshot (default sandbox with mixed boxTarget + pointTarget in TARGETS mode)
        renderE39Png(outDir, "01-anatomy-targets-mode.png") { harness ->
            val snapIn = object : HyperTextExplorerSnapIn<String> {
                override val title: String = "HyperText Explorer"
                @Composable override fun rememberCanvas(): HyperTextCanvas<String> = rememberHyperTextCanvas {
                    size(1200.dp, 800.dp)
                    backdrop { zoom -> FramedXYGridBackdrop(zoomScale = zoom) }
                    boxTarget("origin", "Origin", 16.dp, 32.dp, 84.dp, 32.dp, "Origin")
                    boxTarget("node-a", "Node A", 130.dp, 50.dp, 88.dp, 32.dp, "Node A")
                    pointTarget("pin-info", "Info Pin", 275.dp, 104.dp, "Info Pin")
                    boxTarget("center", "Canvas Center", 540.dp, 370.dp, 120.dp, 40.dp, "Center")
                }
                @Composable override fun TargetSidePane(target: HyperTextTarget<String>, actions: HyperTextExplorerActions<String>) {}
                override fun formatTargetFooter(
                    currentVisibleIndex1Based: Int,
                    visibleCount: Int,
                    totalCount: Int,
                    focusedTarget: HyperTextTarget<String>?,
                ): String = "Markers ($currentVisibleIndex1Based/$visibleCount of $totalCount)" +
                    (focusedTarget?.let { " — ${it.label}" } ?: "")
            }
            harness.hostScreen.HyperTextExplorerHost(
                snapIn = snapIn,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
        }

        // 2 & 3. Worked Example 1: ScreenDoc Partition Explorer (canvas + side pane)
        data class DemoScreenNode(
            val id: String,
            val name: String,
            val kind: String,
            val x: Dp,
            val y: Dp,
            val w: Dp,
            val h: Dp,
            val accent: Color,
            val parameterless: Boolean,
        )
        val navScreens = listOf(
            DemoScreenNode("main", "BMWMainMenu", "Root Menu", 16.dp, 52.dp, 98.dp, 34.dp, Color(0xFF2D5A27), true),
            DemoScreenNode("map", "MapScreen", "Screen", 142.dp, 18.dp, 92.dp, 34.dp, Color(0xFF1F3B5C), true),
            DemoScreenNode("poi", "PoiSelector", "Returns Result", 142.dp, 82.dp, 92.dp, 34.dp, Color(0xFF3A2D5C), false),
            DemoScreenNode("guide", "GuidanceSetup", "Screen", 262.dp, 48.dp, 102.dp, 34.dp, Color(0xFF1F3B5C), true),
            DemoScreenNode("settings", "MapSettings", "Screen", 460.dp, 180.dp, 96.dp, 34.dp, Color(0xFF1F3B5C), true),
        )
        val navEdges = listOf(
            ("main" to "map"),
            ("map" to "poi"),
            ("map" to "guide"),
            ("poi" to "guide"),
        )
        val screenDocSnapIn = object : HyperTextExplorerSnapIn<String> {
            override val title: String = "ScreenDoc Explorer"
            @Composable override fun activeFilterSummary(): String = "Navigation"
            @Composable override fun rememberCanvas(): HyperTextCanvas<String> = rememberHyperTextCanvas {
                size(620.dp, 260.dp)
                backdrop { zoom ->
                    FramedXYGridBackdrop(zoomScale = zoom, showLabels = false)
                    Canvas(Modifier.fillMaxSize()) {
                        val byId = navScreens.associateBy { it.id }
                        navEdges.forEach { (fromId, toId) ->
                            val a = byId[fromId] ?: return@forEach
                            val b = byId[toId] ?: return@forEach
                            val start = Offset(((a.x + a.w) * zoom).toPx(), ((a.y + a.h / 2f) * zoom).toPx())
                            val end = Offset((b.x * zoom).toPx(), ((b.y + b.h / 2f) * zoom).toPx())
                            drawLine(Color(0xFF79B5DC), start, end, strokeWidth = 2f)
                            drawCircle(Color(0xFF79B5DC), radius = 3.5f, center = end)
                        }
                    }
                }
                decoration(id = "part-label", x = 142.dp, y = 2.dp) {
                    Text(
                        "Partition: Navigation",
                        color = Color(0xFF9BE58A),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                boxTargets(
                    items = navScreens,
                    id = { it.id },
                    label = { it.name },
                    x = { it.x },
                    y = { it.y },
                    width = { it.w },
                    height = { it.h },
                    payload = { "${it.kind} · openable=${it.parameterless}" },
                ) { screen ->
                    val colors = ThemeWrapper.ThemeHandle.current.colors
                    val border = if (isFocused) colors.selectedColor else Color(0xFF79B5DC)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(screen.accent, RoundedCornerShape(4.dp))
                            .border(if (isFocused) 2.5.dp else 1.2.dp, border, RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(screen.name, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(screen.kind, color = Color(0xFFCDE6F7), fontSize = 7.5.sp, maxLines = 1)
                        }
                    }
                }
            }
            @Composable override fun TargetSidePane(target: HyperTextTarget<String>, actions: HyperTextExplorerActions<String>) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = target.label,
                    tag = "docs:screendoc",
                    onGoBack = { actions.closeSidePane() },
                    text = {
                        SidePanelMenu.InfoLabel("Partition: Navigation", FontWeight.Bold)
                        SidePanelMenu.InfoLabel("Registered in Navigator: Yes", FontWeight.Normal)
                        SidePanelMenu.InfoLabel("Links to: MapScreen", FontWeight.Light)
                    },
                    buttons = listOf(
                        TextMenuItem("Jump to Screen") {},
                        TextMenuItem("Focus MapScreen") {},
                        TextMenuItem("Return to Toolbar") {},
                    ),
                )
            }
            override fun formatTargetFooter(
                currentVisibleIndex1Based: Int,
                visibleCount: Int,
                totalCount: Int,
                focusedTarget: HyperTextTarget<String>?,
            ): String = "Screen Nodes ($currentVisibleIndex1Based/$visibleCount of $totalCount)" +
                (focusedTarget?.let { " — ${it.label}" } ?: "")
        }

        renderE39Png(outDir, "02-example-screendoc-canvas.png") { harness ->
            harness.hostScreen.HyperTextExplorerHost(
                snapIn = screenDocSnapIn,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
        }

        renderE39Png(outDir, "03-example-screendoc-sidepane.png") { harness ->
            val vp = rememberHyperTextViewportState()
            val rootTarget = screenDocSnapIn.rememberCanvas().targetDescriptors.first()
            harness.hostScreen.HyperTextExplorerHost(
                snapIn = screenDocSnapIn,
                viewportState = vp,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
            LaunchedEffect(Unit) {
                harness.modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                    screenDocSnapIn.TargetSidePane(
                        target = rootTarget,
                        actions = noOpActions(vp),
                    )
                }
            }
        }

        // 4. Worked Example 2: Mind Map Explorer (central concept + curved branches + box & point targets)
        renderE39Png(outDir, "04-example-mindmap-canvas.png") { harness ->
            val snapIn = object : HyperTextExplorerSnapIn<String> {
                override val title: String = "Mind Map Explorer"
                @Composable override fun activeFilterSummary(): String = "E39 Trip"
                @Composable override fun rememberCanvas(): HyperTextCanvas<String> = rememberHyperTextCanvas {
                    size(600.dp, 320.dp)
                    backdrop { zoom ->
                        Canvas(Modifier.fillMaxSize()) {
                            val cx = (185.dp * zoom).toPx()
                            val cy = (66.dp * zoom).toPx()
                            val branchEnds = listOf(
                                Triple(58.dp, 30.dp, Color(0xFF79B5DC)),
                                Triple(58.dp, 102.dp, Color(0xFF9BE58A)),
                                Triple(315.dp, 30.dp, Color(0xFFF3B76B)),
                                Triple(315.dp, 102.dp, Color(0xFFC4A8F0)),
                            )
                            branchEnds.forEach { (tx, ty, color) ->
                                val ex = (tx * zoom).toPx()
                                val ey = (ty * zoom).toPx()
                                val path = Path().apply {
                                    moveTo(cx, cy)
                                    cubicTo((cx + ex) / 2f, cy, (cx + ex) / 2f, ey, ex, ey)
                                }
                                drawPath(path, color = color, style = Stroke(width = 2.5f))
                            }
                        }
                    }

                    // Center concept (CENTER-anchored boxTarget!)
                    boxTarget(
                        id = "root",
                        label = "Road Trip",
                        x = 185.dp,
                        y = 66.dp,
                        width = 92.dp,
                        height = 36.dp,
                        anchor = OverlayAnchor.CENTER,
                        payload = "Central trip idea",
                    ) {
                        val colors = ThemeWrapper.ThemeHandle.current.colors
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Color(0xFF284B7A), RoundedCornerShape(18.dp))
                                .border(if (isFocused) 2.5.dp else 1.5.dp, if (isFocused) colors.selectedColor else Color.White, RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Branch ideas (boxTargets)
                    boxTarget("route", "Route", 18.dp, 16.dp, 74.dp, 28.dp, "Scenic highways")
                    boxTarget("music", "Playlists", 18.dp, 88.dp, 74.dp, 28.dp, "MPD offline queue")
                    boxTarget("tools", "Spare Kit", 278.dp, 16.dp, 78.dp, 28.dp, "Fuses & OBD")

                    // Quick floating note pin (pointTarget!)
                    pointTarget("note-fuel", "Fuel Stop", 315.dp, 102.dp, "Top up before mountain pass")

                    // Off-screen branch for visible vs total footer demo
                    boxTarget("lodging", "Lodging", 480.dp, 220.dp, 80.dp, 28.dp, "Cabin booking")
                }
                @Composable override fun TargetSidePane(target: HyperTextTarget<String>, actions: HyperTextExplorerActions<String>) {}
                override fun formatTargetFooter(
                    currentVisibleIndex1Based: Int,
                    visibleCount: Int,
                    totalCount: Int,
                    focusedTarget: HyperTextTarget<String>?,
                ): String = "Concept ($currentVisibleIndex1Based/$visibleCount of $totalCount)" +
                    (focusedTarget?.let { " — ${it.label}" } ?: "")
            }
            harness.hostScreen.HyperTextExplorerHost(
                snapIn = snapIn,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
        }

        // 5. Worked Example 3: Annotated Hardware Schematic (E39 Trunk Fuse & IBus Panel)
        renderE39Png(outDir, "05-example-schematic-canvas.png") { harness ->
            val snapIn = object : HyperTextExplorerSnapIn<String> {
                override val title: String = "E39 Fuse & IBus Panel"
                @Composable override fun activeFilterSummary(): String = "IBus"
                @Composable override fun rememberCanvas(): HyperTextCanvas<String> = rememberHyperTextCanvas {
                    size(640.dp, 300.dp)
                    backdrop { zoom ->
                        Canvas(Modifier.fillMaxSize()) {
                            // Drawn schematic plate & bus rails
                            val plateTL = Offset((12.dp * zoom).toPx(), (12.dp * zoom).toPx())
                            val plateSz = Size((350.dp * zoom).toPx(), (116.dp * zoom).toPx())
                            drawRoundRect(Color(0xFF17283D), topLeft = plateTL, size = plateSz, cornerRadius = CornerRadius(8f, 8f))
                            drawRoundRect(Color(0xFF5A8BB5), topLeft = plateTL, size = plateSz, cornerRadius = CornerRadius(8f, 8f), style = Stroke(2f))
                            // IBus signal trace
                            val railY = (92.dp * zoom).toPx()
                            drawLine(Color(0xFFF3B76B), Offset((24.dp * zoom).toPx(), railY), Offset((346.dp * zoom).toPx(), railY), strokeWidth = 3f)
                        }
                    }

                    // Non-interactive schematic label
                    decoration(id = "rail-title", x = 22.dp, y = 16.dp) {
                        Text("REAR CARRIER — K-BUS / I-BUS RAIL", color = Color(0xFFF3B76B), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                    }

                    // Scaled relay bay zone (boxTarget)
                    boxTarget("relay-k1", "Relay K1", 24.dp, 36.dp, 86.dp, 40.dp, "Accessory power relay")

                    // Fixed-screen-size fuse pins along the IBus trace (pointTargets)
                    pointTarget("f43", "F43 5A", 165.dp, 92.dp, "Bordmonitor / Nav / IBus")
                    pointTarget("f56", "F56 30A", 285.dp, 92.dp, "DSP Audio Amplifier")

                    // Off-screen fuse
                    pointTarget("f64", "F64 10A", 520.dp, 180.dp, "CD Changer / RPi Power")
                }
                @Composable override fun TargetSidePane(target: HyperTextTarget<String>, actions: HyperTextExplorerActions<String>) {}
                override fun formatTargetFooter(
                    currentVisibleIndex1Based: Int,
                    visibleCount: Int,
                    totalCount: Int,
                    focusedTarget: HyperTextTarget<String>?,
                ): String = "Circuit ($currentVisibleIndex1Based/$visibleCount of $totalCount)" +
                    (focusedTarget?.let { " — ${it.label}" } ?: "")
            }
            harness.hostScreen.HyperTextExplorerHost(
                snapIn = snapIn,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
        }
    }

    private fun <T> noOpActions(vp: HyperTextViewportState): HyperTextExplorerActions<T> =
        object : HyperTextExplorerActions<T> {
            override val viewportState = vp
            override fun openTargetSidePane(target: HyperTextTarget<T>) {}
            override fun openFilterSidePane() {}
            override fun closeSidePane() {}
            override fun returnToToolbar() {}
            override fun panToTarget(targetId: String) {}
            override fun panToCanvasPoint(xDp: Dp, yDp: Dp) {}
            override fun goBack() {}
            override fun navigateToRoot() {}
        }
}
