@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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

        assertTrue(HyperTextViewportState.rectsIntersect(10f, 10f, 50f, 50f, 0f, 0f, 100f, 100f))
        assertTrue(HyperTextViewportState.rectsIntersect(-20f, 10f, 5f, 40f, 0f, 0f, 100f, 100f))
        assertFalse(HyperTextViewportState.rectsIntersect(120f, 10f, 180f, 50f, 0f, 0f, 100f, 100f))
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
    fun dslAutoBoundsAndTargetPolicies() {
        val canvas = buildHyperTextCanvas<String> {
            boxTarget(
                id = "b1",
                label = "Box 1",
                x = 100.dp,
                y = 50.dp,
                width = 120.dp,
                height = 60.dp,
                payload = "box",
            )
            pointTarget(
                id = "p1",
                label = "Pin 1",
                x = 400.dp,
                y = 300.dp,
                hitDiameter = 20.dp,
                payload = "pin",
            )
        }

        // Auto-bounds: maxX = 400 + 10 = 410 -> +40 padding = 450; maxY = 300 + 10 = 310 -> +40 = 350
        assertEquals(DpSize(450.dp, 350.dp), canvas.sizeDp)
        assertEquals(2, canvas.targets.size)

        val box = canvas.targets[0].target
        assertEquals(OverlayAnchor.TOP_LEFT, box.anchor)
        assertEquals(OverlayScalePolicy.SCALE_WITH_CANVAS, box.scalePolicy)
        assertEquals(160.dp, box.centerXDp)
        assertEquals(80.dp, box.centerYDp)

        val pin = canvas.targets[1].target
        assertEquals(OverlayAnchor.CENTER, pin.anchor)
        assertEquals(OverlayScalePolicy.FIXED_SIZE_AT_POINT, pin.scalePolicy)
        assertEquals(400.dp, pin.centerXDp)
        assertEquals(300.dp, pin.centerYDp)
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
    fun baseScreenSnapInHooksOpenFilterAndTargetSidePanesWithAutoClickHybrid() = runComposeUiTest {
        val harness = createHarness()
        var customSubElementClicked = false
        val snapIn = object : HyperTextExplorerSnapIn<String> {
            override val title: String = "Concept Explorer"

            @Composable
            override fun activeFilterSummary(): String = "Branch A"

            @Composable
            override fun rememberCanvas(): HyperTextCanvas<String> = rememberHyperTextCanvas {
                size(1000.dp, 600.dp)
                backdrop { zoom ->
                    FramedXYGridBackdrop(zoomScale = zoom)
                }
                decoration(id = "banner", x = 16.dp, y = 4.dp) {
                    Text("Decoration Banner")
                }
                // autoClick = true (default): clicking anywhere on the box opens TargetSidePane automatically
                boxTarget(
                    id = "auto-box",
                    label = "Auto Box",
                    x = 20.dp,
                    y = 32.dp,
                    width = 96.dp,
                    height = 34.dp,
                    payload = "Auto-click target details",
                )
                // autoClick = false (3C opt-out): overlay controls its own clickable region
                pointTarget(
                    id = "manual-pin",
                    label = "Manual Pin",
                    x = 210.dp,
                    y = 50.dp,
                    payload = "Manual-click pin details",
                    autoClick = false,
                ) {
                    Row {
                        Text("NonClickableGap")
                        Text(
                            "ClickInnerPin",
                            modifier = Modifier.clickable {
                                customSubElementClicked = true
                                activate()
                            },
                        )
                    }
                }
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
        onNodeWithText("Decoration Banner").assertIsDisplayed()

        // 1) North row Filter button opens FilterSidePane via knob
        onNodeWithText("\uD83C\uDFF7*").assertIsDisplayed()
        harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        harness.inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertNotNull(harness.modalMenuService.sidePaneOverlay.value.ui)
        onNodeWithText("CONCEPT FILTERS").assertIsDisplayed()
        harness.modalMenuService.closeSidePaneOverlay(true)
        waitForIdle()

        // 2) autoClick = true: clicking Auto Box opens TargetSidePane without manual clickable modifier
        onNodeWithText("Auto Box").performClick()
        waitForIdle()
        onNodeWithText("AUTO BOX").assertIsDisplayed()
        harness.modalMenuService.closeSidePaneOverlay(true)
        waitForIdle()

        // 3) autoClick = false: clicking NonClickableGap does NOT open side pane; clicking ClickInnerPin DOES
        onNodeWithText("NonClickableGap").performClick()
        waitForIdle()
        assertNull(harness.modalMenuService.sidePaneOverlay.value.ui)
        assertFalse(customSubElementClicked)

        onNodeWithText("ClickInnerPin").performClick()
        waitForIdle()
        assertTrue(customSubElementClicked)
        onNodeWithText("MANUAL PIN").assertIsDisplayed()
    }

    @Test
    fun targetsModeCyclesMixedVisibleBoxAndPointTargetsExcludesDecorationsAndOffscreen() = runComposeUiTest {
        val harness = createHarness()
        var capturedActions: HyperTextExplorerActions<String>? = null

        val snapIn = object : HyperTextExplorerSnapIn<String> {
            override val title: String = "ScreenDoc Explorer"

            @Composable
            override fun rememberCanvas(): HyperTextCanvas<String> = rememberHyperTextCanvas {
                size(1200.dp, 800.dp)
                backdrop { zoom -> FramedXYGridBackdrop(zoomScale = zoom) }
                // Non-interactive decoration should NOT be included in target count or knob cycling
                decoration(id = "note", x = 16.dp, y = 4.dp) { Text("Legend") }

                boxTarget("alpha", "Alpha", 16.dp, 30.dp, 80.dp, 30.dp, payload = "Alpha screen") {
                    capturedActions = actions
                    DefaultTargetBox()
                }
                pointTarget("beta-pin", "Beta Pin", 180.dp, 64.dp, payload = "Beta pin marker") {
                    DefaultPointPin()
                }
                boxTarget("gamma", "Gamma", 900.dp, 600.dp, 80.dp, 30.dp, payload = "Off-screen gamma")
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
        assertEquals(BottomBarController.BottomBarViewState.DateTime, harness.bottomBarController.bottomBarViewState.value)

        // Enter TARGETS mode via dartboard pill
        onNodeWithText("\uD83C\uDFAF").performClick()
        waitForIdle()

        val statusState = harness.bottomBarController.bottomBarViewState.value as BottomBarController.BottomBarViewState.CustomStatus
        assertEquals("Screen Nodes (1/2 of 3) — Alpha", runBlocking { statusState.statusText.first() })

        // Knob right -> moves to pointTarget Beta Pin (2/2 of 3)
        harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        assertEquals("Screen Nodes (2/2 of 3) — Beta Pin", runBlocking { statusState.statusText.first() })

        // Knob press on Beta Pin -> opens its TargetSidePane
        harness.inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertNotNull(harness.modalMenuService.sidePaneOverlay.value.ui)
        onNodeWithText("BETA PIN").assertIsDisplayed()

        // Return to Toolbar restores DateTime bottom bar
        capturedActions!!.returnToToolbar()
        waitForIdle()
        assertNull(harness.modalMenuService.sidePaneOverlay.value.ui)
        assertEquals(BottomBarController.BottomBarViewState.DateTime, harness.bottomBarController.bottomBarViewState.value)
    }

    @Test
    fun headlessRenderMixedBoxAndPointTargetsDslAtBothResolutions() {
        val outDir = System.getenv("HYPERTEXT_RENDER_OUT_DIR")?.takeIf { it.isNotBlank() }?.let(::File)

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
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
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
                            harness.screen.HyperTextExplorerHost(
                                snapIn = snapIn,
                                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
                            )
                        }
                        harness.bottomBarController.BottomPanelView()
                    }
                }
            }.use { scene ->
                repeat(4) { scene.render() }
                scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                    ?: error("Failed to encode PNG for dsl-$suffix")
            }
            assertTrue("PNG dsl-$suffix should be non-empty", bytes.size > 512)
            outDir?.let { dir ->
                dir.mkdirs()
                File(dir, "dsl-mixed-targets-$suffix.png").writeBytes(bytes)
            }
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
