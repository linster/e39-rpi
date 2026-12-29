@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.inject.Provider

@OptIn(ExperimentalTestApi::class)
class HyperTextExplorerUiTest {

    private data class TestHarness(
        val inputFlow: MutableSharedFlow<InputEvent>,
        val mainKnob: KnobListenerService,
        val auxKnob: KnobListenerService,
        val modalMenuService: ModalMenuService,
        val bottomBarController: BottomBarController,
        val screen: HyperTextExplorerScreen,
    )

    private fun createHarness(): TestHarness {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        lateinit var main: KnobListenerService
        lateinit var aux: KnobListenerService
        val id = KnobListenerServiceIdentifier(
            Provider { main },
            Provider { aux },
            Provider { main },
        )
        main = KnobListenerService(inputFlow, id, SilentLogger)
        aux = KnobListenerService(inputFlow, id, SilentLogger)

        val navigator = Navigator(
            rootNode = object : NavigationNode<Nothing> {
                override val thisClass = this::class.java
                override fun provideMainContent() = @Composable { _: Navigator.IncomingResult? -> }
            },
            logger = SilentLogger,
        )
        val traverser = NavigationNodeTraverser(
            navigator = Provider { navigator },
            allNodes = Provider { emptySet() },
            logger = SilentLogger,
        )
        val modalMenuService = createTestModalMenuService()
        val chipRegistry = BottomBarStatusChipRegistry(emptySet(), { CarPlatformConfiguration.MachineType.E39 })
        val bottomBarController = BottomBarController(
            bottomBarClock = BottomBarClock(TimeZoneSettings(SilentLogger)),
            statusChipRegistry = chipRegistry,
            logger = SilentLogger,
        )
        val screen = HyperTextExplorerScreen(
            knobListenerServiceMain = main,
            knobListenerServiceMainAux = aux,
            modalMenuService = modalMenuService,
            logger = SilentLogger,
            navigationNodeTraverser = traverser,
            trackButtonArbiter = TrackButtonArbiter(inputFlow, SilentLogger),
            bottomBarController = bottomBarController,
        )
        return TestHarness(inputFlow, main, aux, modalMenuService, bottomBarController, screen)
    }

    @Test
    fun screenIsRegisteredInAutoDiscoveredNodesRegistry() {
        val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
        assertTrue(
            "HyperTextExplorerScreen must be registered in AutoDiscoveredNodesRegistry",
            HyperTextExplorerScreen::class.java in discovered,
        )
    }

    @Test
    fun zoomClampFitScaleAndRectIntersectionMath() {
        assertEquals(HyperTextViewportState.ZOOM_MIN, HyperTextViewportState.clampZoom(0.01f), 0.0001f)
        assertEquals(HyperTextViewportState.ZOOM_MAX, HyperTextViewportState.clampZoom(99f), 0.0001f)
        assertEquals(1.5f, HyperTextViewportState.clampZoom(1.5f), 0.0001f)

        assertEquals(0.5f, HyperTextViewportState.computeFitWidthScale(400, 800f)!!, 0.0001f)
        assertEquals(0.25f, HyperTextViewportState.computeFitHeightScale(200, 800f)!!, 0.0001f)
        assertEquals(0.25f, HyperTextViewportState.computeFitAllScale(400, 200, 800f, 800f)!!, 0.0001f)

        // Intersecting rect
        assertTrue(HyperTextViewportState.rectsIntersect(10f, 10f, 50f, 50f, 0f, 0f, 100f, 100f))
        // Partially overlapping left edge
        assertTrue(HyperTextViewportState.rectsIntersect(-20f, 10f, 5f, 40f, 0f, 0f, 100f, 100f))
        // Completely off-screen to the right
        assertFalse(HyperTextViewportState.rectsIntersect(120f, 10f, 180f, 50f, 0f, 0f, 100f, 100f))
        // Completely off-screen below
        assertFalse(HyperTextViewportState.rectsIntersect(10f, 120f, 50f, 180f, 0f, 0f, 100f, 100f))
    }

    @Test
    fun centerPreservingScrollKeepsLogicalCenterFixedOnZoom() {
        val target = HyperTextViewportState.computeCenterPreservingScroll(
            currentScrollX = 100,
            currentScrollY = 50,
            viewportWidthPx = 200,
            viewportHeightPx = 100,
            oldScale = 1.0f,
            newScale = 2.0f,
        )
        assertEquals(IntOffset(300, 150), target)
    }

    @Test
    fun scrollableSurfacePansAndZoomsInCompose() = runComposeUiTest {
        lateinit var state: HyperTextViewportState
        lateinit var density: Density

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                density = LocalDensity.current
                state = rememberHyperTextViewportState(
                    initialContentSizeDp = DpSize(1000.dp, 800.dp),
                    initialZoom = 1f,
                )
                Box(Modifier.size(400.dp, 234.dp)) {
                    ScrollablePanZoomSurface(
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                    ) { zoom ->
                        FramedXYGridBackdrop(zoomScale = zoom)
                    }
                }
            }
        }

        waitForIdle()
        assertTrue("Horizontal scroll range should be > 0", state.horizontalScrollState.maxValue > 0)
        assertTrue("Vertical scroll range should be > 0", state.verticalScrollState.maxValue > 0)

        val initialMaxH = state.horizontalScrollState.maxValue
        val initialMaxV = state.verticalScrollState.maxValue

        state.panBy(dxPx = 80f, dyPx = 60f)
        waitForIdle()
        assertTrue("Horizontal scroll should advance after pan", state.horizontalScrollState.value > 0)
        assertTrue("Vertical scroll should advance after pan", state.verticalScrollState.value > 0)

        state.setZoom(2.0f)
        waitForIdle()
        assertEquals(200, state.zoomPercent)
        assertTrue("Zooming in should expand horizontal scroll range", state.horizontalScrollState.maxValue > initialMaxH)
        assertTrue("Zooming in should expand vertical scroll range", state.verticalScrollState.maxValue > initialMaxV)

        state.fitAll(density)
        waitForIdle()
        assertTrue("Fit All should zoom below 100% for 1000x800 in 400x234", state.zoomScale < 1f)
        assertEquals(0, state.horizontalScrollState.value)
        assertEquals(0, state.verticalScrollState.value)
    }

    @Test
    fun baseScreenSnapInHooksOpenFilterAndTargetSidePanes() = runComposeUiTest {
        val harness = createHarness()
        var capturedActions: HyperTextExplorerActions<String>? = null
        val customTarget = HyperTextTarget(
            id = "node-1",
            label = "Sample Concept",
            xDp = 120.dp,
            yDp = 40.dp,
            widthDp = 100.dp,
            heightDp = 36.dp,
            payload = "Concept details",
        )
        val snapIn = object : HyperTextExplorerSnapIn<String> {
            override val title: String = "Concept Explorer"

            @Composable
            override fun activeFilterSummary(): String = "Branch A"

            @Composable
            override fun rememberTargets(): List<HyperTextTarget<String>> = listOf(customTarget)

            @Composable
            override fun BoxScope.CanvasSurface(
                zoomScale: Float,
                focusedTargetId: String?,
                actions: HyperTextExplorerActions<String>,
            ) {
                capturedActions = actions
                FramedXYGridBackdrop(zoomScale = zoomScale)
                Text("Custom Surface Marker")
            }

            @Composable
            override fun TargetSidePane(
                target: HyperTextTarget<String>,
                actions: HyperTextExplorerActions<String>,
            ) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = target.label,
                    tag = "test:target",
                    onGoBack = { actions.closeSidePane() },
                    text = { SidePanelMenu.InfoLabel(target.payload) },
                    buttons = listOf(TextMenuItem("Return to Toolbar") { actions.returnToToolbar() }),
                )
            }

            @Composable
            override fun FilterSidePane(actions: HyperTextExplorerActions<String>) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Concept Filters",
                    tag = "test:filter",
                    onGoBack = { actions.closeSidePane() },
                    text = { SidePanelMenu.InfoLabel("Choose branch") },
                    buttons = listOf(TextMenuItem("Branch A") { actions.closeSidePane() }),
                )
            }

            override fun formatTargetFooter(
                currentVisibleIndex1Based: Int,
                visibleCount: Int,
                totalCount: Int,
                focusedTarget: HyperTextTarget<String>?,
            ): String = "Concept ($currentVisibleIndex1Based/$visibleCount of $totalCount)"
        }

        assertEquals("Concept (3/5 of 10)", snapIn.formatTargetFooter(3, 5, 10, customTarget))

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
                MenuWindow.MenuWindowKnobListener provides harness.mainKnob,
                MenuWindow.MenuWindowLogger provides SilentLogger,
            ) {
                Box(Modifier.size(400.dp, 234.dp)) {
                    harness.screen.HyperTextExplorerHost(snapIn = snapIn)
                    val overlay = harness.modalMenuService.sidePaneOverlay.collectAsState().value
                    overlay.ui?.let { sidePaneUi ->
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(0.55f).fillMaxHeight())
                            Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                                sidePaneUi()
                            }
                        }
                    }
                }
            }
        }

        waitForIdle()
        onNodeWithText("CONCEPT EXPLORER").assertIsDisplayed()
        onNodeWithText("BRANCH A · 100%").assertIsDisplayed()
        onNodeWithText("Custom Surface Marker").assertIsDisplayed()

        // North row Filter button shows active badge and opens the custom FilterSidePane via knob
        onNodeWithText("\uD83C\uDFF7*").assertIsDisplayed()
        harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        harness.inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertNotNull(harness.modalMenuService.sidePaneOverlay.value.ui)
        onNodeWithText("CONCEPT FILTERS").assertIsDisplayed()

        // Close filter side pane, then open TargetSidePane via host actions
        capturedActions!!.closeSidePane()
        waitForIdle()
        assertNull(harness.modalMenuService.sidePaneOverlay.value.ui)

        capturedActions!!.openTargetSidePane(customTarget)
        waitForIdle()
        assertNotNull(harness.modalMenuService.sidePaneOverlay.value.ui)
        onNodeWithText("SAMPLE CONCEPT").assertIsDisplayed()
        onNodeWithText("Concept details").assertIsDisplayed()
    }

    @Test
    fun targetsModeCyclesOnlyVisibleTargetsUpdatesFooterAndReturnsToToolbar() = runComposeUiTest {
        val harness = createHarness()
        var capturedActions: HyperTextExplorerActions<String>? = null
        val visibleAlpha = HyperTextTarget("alpha", "Alpha", 16.dp, 24.dp, 80.dp, 30.dp, "Alpha screen")
        val visibleBeta = HyperTextTarget("beta", "Beta", 130.dp, 48.dp, 80.dp, 30.dp, "Beta screen")
        val offscreenGamma = HyperTextTarget("gamma", "Gamma", 900.dp, 600.dp, 80.dp, 30.dp, "Off-screen gamma")

        val snapIn = object : HyperTextExplorerSnapIn<String> {
            override val title: String = "ScreenDoc Explorer"

            @Composable
            override fun rememberTargets(): List<HyperTextTarget<String>> =
                listOf(visibleAlpha, visibleBeta, offscreenGamma)

            @Composable
            override fun BoxScope.CanvasSurface(
                zoomScale: Float,
                focusedTargetId: String?,
                actions: HyperTextExplorerActions<String>,
            ) {
                capturedActions = actions
                FramedXYGridBackdrop(zoomScale = zoomScale)
            }

            @Composable
            override fun TargetSidePane(
                target: HyperTextTarget<String>,
                actions: HyperTextExplorerActions<String>,
            ) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = target.label,
                    tag = "targetsTest:pane",
                    onGoBack = { actions.closeSidePane() },
                    text = { SidePanelMenu.InfoLabel(target.payload) },
                    buttons = listOf(TextMenuItem("Return to Toolbar") { actions.returnToToolbar() }),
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

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
                MenuWindow.MenuWindowKnobListener provides harness.mainKnob,
                MenuWindow.MenuWindowLogger provides SilentLogger,
            ) {
                Box(Modifier.size(400.dp, 234.dp)) {
                    harness.screen.HyperTextExplorerHost(snapIn = snapIn)
                    val overlay = harness.modalMenuService.sidePaneOverlay.collectAsState().value
                    overlay.ui?.let { sidePaneUi ->
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(0.55f).fillMaxHeight())
                            Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                                sidePaneUi()
                            }
                        }
                    }
                }
            }
        }

        waitForIdle()
        // Initially in SELECT mode -> BottomBarController is DateTime
        assertEquals(BottomBarController.BottomBarViewState.DateTime, harness.bottomBarController.bottomBarViewState.value)

        // Click the dartboard pill to enter TARGETS mode
        onNodeWithText("\uD83C\uDFAF").performClick()
        waitForIdle()

        val statusState = harness.bottomBarController.bottomBarViewState.value as BottomBarController.BottomBarViewState.CustomStatus
        assertEquals("Screen Nodes (1/2 of 3) — Alpha", runBlocking { statusState.statusText.first() })

        // Turn knob right once -> moves to Beta (2/2 of 3), skipping off-screen Gamma
        harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        assertEquals("Screen Nodes (2/2 of 3) — Beta", runBlocking { statusState.statusText.first() })

        // Turn knob right again -> wraps back to Alpha (1/2 of 3), never hitting off-screen Gamma
        harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        assertEquals("Screen Nodes (1/2 of 3) — Alpha", runBlocking { statusState.statusText.first() })

        // Press knob in TARGETS mode -> opens TargetSidePane for Alpha
        harness.inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertNotNull(harness.modalMenuService.sidePaneOverlay.value.ui)
        onNodeWithText("ALPHA").assertIsDisplayed()
        onNodeWithText("Return to Toolbar").assertIsDisplayed()

        // Invoke Return to Toolbar (Option C) -> closes side pane and restores DateTime footer
        capturedActions!!.returnToToolbar()
        waitForIdle()
        assertNull(harness.modalMenuService.sidePaneOverlay.value.ui)
        assertEquals(BottomBarController.BottomBarViewState.DateTime, harness.bottomBarController.bottomBarViewState.value)
    }

    @Test
    fun headlessRenderAllCommit4SurfacesAtBothResolutions() {
        val outDir = System.getenv("HYPERTEXT_RENDER_OUT_DIR")?.takeIf { it.isNotBlank() }?.let(::File)

        fun renderBothResolutions(
            filePrefix: String,
            includeBottomBar: Boolean = false,
            content: @Composable (TestHarness) -> Unit,
        ) {
            for ((w, h, profile, suffix) in listOf(
                Quad(400, 234, DisplayProfile.E39, "e39-400x234"),
                Quad(320, 170, DisplayProfile.CARDPUTER_ZERO, "cardputer-320x170"),
            )) {
                val harness = createHarness()
                val bytes = ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) {
                    CompositionLocalProvider(
                        ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                        LocalDisplayMetrics provides DisplayMetrics.resolve(profile, w to h),
                        MenuWindow.MenuWindowKnobListener provides harness.mainKnob,
                        MenuWindow.MenuWindowLogger provides SilentLogger,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    content(harness)
                                }
                                if (includeBottomBar) {
                                    harness.bottomBarController.BottomPanelView()
                                }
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
                    repeat(4) { scene.render() }
                    scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                        ?: error("Failed to encode PNG for $filePrefix-$suffix")
                }
                assertTrue("PNG $filePrefix-$suffix should be non-empty", bytes.size > 512)
                outDir?.let { dir ->
                    dir.mkdirs()
                    File(dir, "$filePrefix-$suffix.png").writeBytes(bytes)
                }
            }
        }

        // 1. Default base UI with 4 knob-state pills + visible targets on canvas
        renderBothResolutions("01-explorer-4-pills-toolbar", includeBottomBar = true) { harness ->
            harness.screen.provideMainContent().invoke(null)
        }

        // 2. TARGETS mode active: dartboard pill highlighted, focused target highlighted, customizable i/N of Total footer
        renderBothResolutions("02-targets-mode-active", includeBottomBar = true) { harness ->
            val snapIn = harness.screen.rememberDemoSnapInForTest()
            harness.screen.HyperTextExplorerHost(
                snapIn = snapIn,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
        }

        // 3. Target side pane opened from TARGETS mode showing "Return to Toolbar" (Option C)
        renderBothResolutions("03-target-side-pane-return", includeBottomBar = true) { harness ->
            val snapIn = harness.screen.rememberDemoSnapInForTest()
            val vp = rememberHyperTextViewportState()
            val sampleTarget = snapIn.rememberTargets().first()
            harness.screen.HyperTextExplorerHost(
                snapIn = snapIn,
                viewportState = vp,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
            androidx.compose.runtime.LaunchedEffect(Unit) {
                harness.modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                    snapIn.TargetSidePane(
                        target = sampleTarget,
                        actions = object : HyperTextExplorerActions<String> {
                            override val viewportState = vp
                            override fun openTargetSidePane(target: HyperTextTarget<String>) {}
                            override fun openFilterSidePane() {}
                            override fun closeSidePane() {}
                            override fun returnToToolbar() {}
                            override fun panToTarget(targetId: String) {}
                            override fun panToCanvasPoint(xDp: Dp, yDp: Dp) {}
                            override fun goBack() {}
                            override fun navigateToRoot() {}
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun HyperTextExplorerScreen.rememberDemoSnapInForTest(): HyperTextExplorerSnapIn<String> =
        object : HyperTextExplorerSnapIn<String> {
            override val title: String = "HyperText Explorer"

            @Composable
            override fun rememberTargets(): List<HyperTextTarget<String>> = listOf(
                HyperTextTarget("origin", "Origin", 16.dp, 32.dp, 84.dp, 32.dp, "Logical origin of the XY plane"),
                HyperTextTarget("node-a", "Node A", 130.dp, 50.dp, 88.dp, 32.dp, "Sample spatial node A"),
                HyperTextTarget("node-b", "Node B", 240.dp, 92.dp, 88.dp, 32.dp, "Sample spatial node B"),
                HyperTextTarget("center", "Canvas Center", 540.dp, 370.dp, 120.dp, 40.dp, "Center point of the 1200×800 dp canvas"),
            )

            @Composable
            override fun BoxScope.CanvasSurface(
                zoomScale: Float,
                focusedTargetId: String?,
                actions: HyperTextExplorerActions<String>,
            ) = FramedXYGridBackdrop(zoomScale = zoomScale)

            @Composable
            override fun TargetSidePane(
                target: HyperTextTarget<String>,
                actions: HyperTextExplorerActions<String>,
            ) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = target.label,
                    tag = "render:target",
                    onGoBack = { actions.closeSidePane() },
                    text = {
                        SidePanelMenu.InfoLabel(target.payload)
                        SidePanelMenu.InfoLabel("Bounds: (16, 32) 84×32 dp")
                    },
                    buttons = listOf(
                        TextMenuItem("Center on Target") {},
                        TextMenuItem("Return to Toolbar") {},
                    ),
                )
            }

            override fun formatTargetFooter(
                currentVisibleIndex1Based: Int,
                visibleCount: Int,
                totalCount: Int,
                focusedTarget: HyperTextTarget<String>?,
            ): String = "Markers ($currentVisibleIndex1Based/$visibleCount of $totalCount)" +
                (focusedTarget?.let { " — ${it.label}" } ?: "")
        }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
