@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.docs.explorer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import ca.stefanm.ibus.annotations.screendoc.OpenParameterDef
import ca.stefanm.ibus.annotations.screendoc.ScreenDocGraphBuilder
import ca.stefanm.ibus.annotations.screendoc.ScreenDocInput
import ca.stefanm.ibus.annotations.screendoc.ScreenNode
import ca.stefanm.ibus.annotations.screendoc.NavigateEdge
import ca.stefanm.ibus.annotations.screendoc.PartitionDef
import ca.stefanm.ibus.annotations.screendoc.ScreenRegistrationDiff
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerActions
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerBaseScreen
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextTarget
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextViewportState
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.rememberHyperTextViewportState
import ca.stefanm.ibus.gui.docs.RuntimeScreenDocScanResult
import ca.stefanm.ibus.gui.docs.ScreenDocReflectionScanner
import ca.stefanm.ibus.gui.generalSettings.HelpScreen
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.inject.Provider

@OptIn(ExperimentalTestApi::class)
class ScreenDocPartitionExplorerTest {

    private data class Harness(
        val inputFlow: MutableSharedFlow<InputEvent>,
        val mainKnob: KnobListenerService,
        val auxKnob: KnobListenerService,
        val modalKnob: KnobListenerService,
        val modalMenuService: ModalMenuService,
        val bottomBarController: BottomBarController,
        val explorerScreen: ScreenDocPartitionExplorerScreen,
        val helpScreen: HelpScreen,
    )

    private fun createHarness(): Harness {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        lateinit var main: KnobListenerService
        lateinit var aux: KnobListenerService
        lateinit var modalKnob: KnobListenerService
        val id = KnobListenerServiceIdentifier(Provider { main }, Provider { aux }, Provider { modalKnob })
        main = KnobListenerService(inputFlow, id, SilentLogger)
        aux = KnobListenerService(inputFlow, id, SilentLogger)
        modalKnob = KnobListenerService(inputFlow, id, SilentLogger)

        val navigator = Navigator(
            rootNode = object : NavigationNode<Nothing> {
                override val thisClass = this::class.java
                override fun provideMainContent() = @Composable { _: Navigator.IncomingResult? -> }
            },
            logger = SilentLogger,
        )
        val traverser = NavigationNodeTraverser(Provider { navigator }, Provider { emptySet() }, SilentLogger)
        val noopKeyboard = object : ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository {
            override val modifierState = kotlinx.coroutines.flow.MutableStateFlow(
                ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState()
            )
            override val lastKeyEvent = kotlinx.coroutines.flow.MutableStateFlow<ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent?>(null)
            override val lastMappedInputEvent = kotlinx.coroutines.flow.MutableStateFlow<InputEvent?>(null)
            override val isPhysicalKeyboardConnected = kotlinx.coroutines.flow.MutableStateFlow(false)
            override fun currentMachineType() = CarPlatformConfiguration.MachineType.E39
            override fun isKeyboardOpen() = false
            override fun setModifiers(state: ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState) {}
            override fun toggleFn() {}
            override fun toggleSym() {}
            override fun toggleCapsLock() {}
            override fun clearModifiers() {}
            override fun dispatchKeyEvent(event: ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent) =
                ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyDispatchResult(false)
            override suspend fun dispatchKeyEventSuspend(event: ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent) =
                ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyDispatchResult(false)
            override fun handleAwtKeyEvent(event: java.awt.event.KeyEvent, pressed: Boolean) = false
            override fun registerTextInputHandler(handler: (ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent) -> Boolean): () -> Unit = {}
        }
        val modal = ModalMenuService(
            knobListenerServiceMain = main,
            knobListenerServiceModal = modalKnob,
            logger = SilentLogger,
            notificationHub = ca.stefanm.ibus.gui.menu.notifications.NotificationHub(),
            hardwareKeyboardRepository = noopKeyboard,
        )
        val bottomBar = BottomBarController(
            bottomBarClock = BottomBarClock(TimeZoneSettings(SilentLogger)),
            statusChipRegistry = BottomBarStatusChipRegistry(emptySet(), { CarPlatformConfiguration.MachineType.E39 }),
            logger = SilentLogger,
        )
        val scanner = ScreenDocReflectionScanner(Provider { emptySet() })
        val explorer = ScreenDocPartitionExplorerScreen(
            knobListenerServiceMain = main,
            knobListenerServiceMainAux = aux,
            modalMenuService = modal,
            logger = SilentLogger,
            navigationNodeTraverser = traverser,
            trackButtonArbiter = TrackButtonArbiter(inputFlow, SilentLogger),
            bottomBarController = bottomBar,
            reflectionScanner = scanner,
        )
        val help = HelpScreen(main, SilentLogger, traverser)
        return Harness(inputFlow, main, aux, modalKnob, modal, bottomBar, explorer, help)
    }

    @Test
    fun helpAndScreenDocExplorerAreAutoDiscoveredAndRegisteredInNavigator() {
        val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
        assertTrue(HelpScreen::class.java in discovered)
        assertTrue(ScreenDocPartitionExplorerScreen::class.java in discovered)

        val registered = ScreenDocReflectionScanner.extractRegisteredClassesFromNavigationModule()
        assertTrue(HelpScreen::class.java in registered)
        assertTrue(ScreenDocPartitionExplorerScreen::class.java in registered)
    }

    @Test
    fun layeredLayoutEnginePlacesAllLivePartitionsWithoutCardOverlaps() {
        val live = ScreenDocReflectionScanner.scanCompiledModule()
        val allScreensByFqn = live.graph.fullGraph.screens.associateBy { it.fqn }

        assertTrue(live.graph.partitionGraphs.size >= 15)
        for (slice in live.graph.partitionGraphs) {
            val layout = LayeredScreenDocLayoutEngine.layout(slice, allScreensByFqn)
            assertTrue("Slice ${slice.id} should have nodes", layout.nodes.isNotEmpty())

            // Verify zero overlapping cards
            for (i in layout.nodes.indices) {
                for (j in (i + 1) until layout.nodes.size) {
                    val a = layout.nodes[i]
                    val b = layout.nodes[j]
                    val overlap = a.xDp < b.xDp + b.widthDp &&
                        a.xDp + a.widthDp > b.xDp &&
                        a.yDp < b.yDp + b.heightDp &&
                        a.yDp + a.heightDp > b.yDp
                    assertFalse(
                        "Overlap in ${slice.id} between ${a.label} and ${b.label}",
                        overlap,
                    )
                }
            }
        }
    }

    @Test
    fun layeredLayoutEngineHandlesExternalRootExternalTargetsAndCycles() {
        val pMain = PartitionDef("t.MainPart", "Main", "Main")
        val pApps = PartitionDef("t.AppsPart", "Apps", "Apps")
        val pOther = PartitionDef("t.OtherPart", "Other", "Other")
        val input = ScreenDocInput(
            screens = listOf(
                ScreenNode("t.BMWMainMenu", "BMWMainMenu", "BMWMainMenu", "Root", navigatesTo = listOf(NavigateEdge("t.AppA")), allowsGoRoot = true, directPartitionFqns = setOf("t.MainPart")),
                ScreenNode("t.AppA", "AppA", "AppA", "App A", navigatesTo = listOf(NavigateEdge("t.AppB"), NavigateEdge("t.ExtScreen")), allowsGoBack = true, directPartitionFqns = setOf("t.AppsPart")),
                ScreenNode("t.AppB", "AppB", "AppB", "App B", navigatesTo = listOf(NavigateEdge("t.AppA")), allowsGoBack = true, directPartitionFqns = setOf("t.AppsPart")),
                ScreenNode("t.ExtScreen", "ExtScreen", "ExtScreen", "External", allowsGoBack = true, directPartitionFqns = setOf("t.OtherPart")),
            ),
            partitions = listOf(pMain, pApps, pOther),
        )
        val built = ScreenDocGraphBuilder.build(input)
        val appsSlice = built.partitionGraphs.first { it.id == "partition-apps" }
        val layout = LayeredScreenDocLayoutEngine.layout(appsSlice, built.fullGraph.screens.associateBy { it.fqn })

        val byFqn = layout.nodes.associateBy { it.fqn }
        val rootNode = byFqn.getValue("t.BMWMainMenu")
        val appA = byFqn.getValue("t.AppA")
        val appB = byFqn.getValue("t.AppB")
        val ext = byFqn.getValue("t.ExtScreen")

        assertEquals(ScreenDocNodeRole.EXTERNAL_ROOT, rootNode.role)
        assertEquals(ScreenDocNodeRole.EXTERNAL_OTHER_PARTITION, ext.role)
        assertTrue("External root should be left of AppA", rootNode.xDp < appA.xDp)
        assertTrue("AppA should be left of AppB", appA.xDp < appB.xDp)
        assertTrue("External target should be right of AppB", ext.xDp > appB.xDp)

        val cycleBackEdge = layout.edges.first { it.fromFqn == "t.AppB" && it.toFqn == "t.AppA" }
        assertTrue("Cycle edge AppB -> AppA should be flagged as back edge", cycleBackEdge.isBackOrSameColumn)
    }

    @Test
    fun explorerDefaultsToAppsSwitchesPartitionWithFitAllAndRespectsRequiresParameters() = runComposeUiTest {
        val harness = createHarness()
        val live = ScreenDocReflectionScanner.scanCompiledModule()
        lateinit var vp: HyperTextViewportState

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
                MenuWindow.MenuWindowKnobListener provides harness.mainKnob,
                MenuWindow.MenuWindowLogger provides SilentLogger,
            ) {
                vp = rememberHyperTextViewportState()
                val snapIn = harness.explorerScreen.rememberScreenDocSnapIn(scanResult = live)
                Box(Modifier.size(400.dp, 234.dp)) {
                    harness.explorerScreen.HyperTextExplorerHost(
                        snapIn = snapIn,
                        viewportState = vp,
                        initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
                    )
                    val overlay = harness.modalMenuService.sidePaneOverlay.collectAsState().value
                    overlay.ui?.let { sidePaneUi ->
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(0.55f).fillMaxHeight())
                            Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                                CompositionLocalProvider(
                                    MenuWindow.MenuWindowKnobListener provides harness.modalKnob,
                                ) {
                                    sidePaneUi()
                                }
                            }
                        }
                    }
                }
            }
        }

        waitForIdle()
        // 1. Defaults to Apps partition
        onNodeWithText("SCREENDOC EXPLORER").assertIsDisplayed()
        onNodeWithText("APPS · 100%").assertIsDisplayed()

        // 2. TARGETS mode bottom bar displays Screen Nodes (i/N of Total)
        val statusState = harness.bottomBarController.bottomBarViewState.value as BottomBarController.BottomBarViewState.CustomStatus
        val initialFooter = runBlocking { statusState.statusText.first() }
        assertTrue("Footer should start with Screen Nodes (...), got: $initialFooter", initialFooter.startsWith("Screen Nodes ("))

        // 3. Switch to Toolbar, open Filter side pane via knob, and select Bluetooth via knob -> triggers fitAll!
        onNodeWithText("\uD83D\uDDB0").performClick()
        waitForIdle()
        harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        harness.inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        onNodeWithText("SELECT PARTITION").assertIsDisplayed()

        // SmoothScroll items: 0 = Go Back, 1 = ✓ Apps (...), 2 = Bluetooth (...)
        repeat(2) {
            harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
            waitForIdle()
        }
        harness.inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()

        assertTrue("Switching to Bluetooth partition should fitAll (zoom < 1.0, was ${vp.zoomScale})", vp.zoomScale < 1.0f)
        assertEquals(0, vp.horizontalScrollState.value)
        assertEquals(0, vp.verticalScrollState.value)
    }

    @Test
    fun targetSidePaneShowsJumpOnlyForParameterlessScreens() = runComposeUiTest {
        val harness = createHarness()
        val pApps = PartitionDef("t.Apps", "Apps", "Apps")
        val freeScreen = ScreenNode("t.FreeScreen", "FreeScreen", "FreeScreen", "Openable directly", allowsGoBack = true, directPartitionFqns = setOf("t.Apps"))
        val gatedScreen = ScreenNode(
            "t.GatedScreen",
            "GatedScreen",
            "GatedScreen",
            "Requires a file",
            allowsGoBack = true,
            directPartitionFqns = setOf("t.Apps"),
            openParameters = listOf(OpenParameterDef("t.FileParam", "FileParam", reason = "Needs source file", required = true)),
        )
        val built = ScreenDocGraphBuilder.build(ScreenDocInput(screens = listOf(freeScreen, gatedScreen), partitions = listOf(pApps)))
        val scanResult = RuntimeScreenDocScanResult(
            graph = built,
            registrationDiff = ScreenRegistrationDiff(
                registeredScreens = listOf("t.FreeScreen", "t.GatedScreen"),
                declaredButUnregistered = emptyList(),
                registeredButUndocumented = emptyList(),
            ),
        )

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
                MenuWindow.MenuWindowKnobListener provides harness.mainKnob,
                MenuWindow.MenuWindowLogger provides SilentLogger,
            ) {
                val snapIn = harness.explorerScreen.rememberScreenDocSnapIn(scanResult = scanResult)
                Box(Modifier.size(400.dp, 234.dp)) {
                    harness.explorerScreen.HyperTextExplorerHost(snapIn = snapIn)
                    val overlay = harness.modalMenuService.sidePaneOverlay.collectAsState().value
                    overlay.ui?.let { sidePaneUi ->
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(0.55f).fillMaxHeight())
                            Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                                CompositionLocalProvider(
                                    MenuWindow.MenuWindowKnobListener provides harness.modalKnob,
                                ) {
                                    sidePaneUi()
                                }
                            }
                        }
                    }
                }
            }
        }

        waitForIdle()
        // Click FreeScreen -> shows Jump to Screen
        onNodeWithText("FreeScreen").performClick()
        waitForIdle()
        onNodeWithText("FREESCREEN").assertIsDisplayed()
        onNodeWithText("Jump to Screen").assertIsDisplayed()
        harness.modalMenuService.closeSidePaneOverlay(true)
        waitForIdle()

        // Click GatedScreen -> shows Requires reason and NO Jump to Screen
        onNodeWithText("GatedScreen").performClick()
        waitForIdle()
        onNodeWithText("GATEDSCREEN").assertIsDisplayed()
        onNodeWithText("Requires: FileParam — Needs source file").assertIsDisplayed()
        assertEquals(0, onAllNodes(androidx.compose.ui.test.hasText("Jump to Screen")).fetchSemanticsNodes().size)
    }

    @Test
    fun headlessRenderCommit7SurfacesAtBothResolutions() {
        val outDir = System.getenv("HYPERTEXT_C7_OUT_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
        val live = ScreenDocReflectionScanner.scanCompiledModule()

        fun renderBoth(
            prefix: String,
            content: @Composable (Harness) -> Unit,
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
                        ?: error("Failed to encode PNG $prefix-$suffix")
                }
                assertTrue("PNG $prefix-$suffix should be non-empty", bytes.size > 512)
                outDir?.let { dir ->
                    dir.mkdirs()
                    File(dir, "$prefix-$suffix.png").writeBytes(bytes)
                }
            }
        }

        // 1. HelpScreen
        renderBoth("01-help-screen") { harness ->
            harness.helpScreen.provideMainContent().invoke(null)
        }

        // 2. Default Apps partition in ScreenDocPartitionExplorerScreen (curved arrows + arrowheads)
        renderBoth("02-screendoc-apps-default") { harness ->
            val snapIn = harness.explorerScreen.rememberScreenDocSnapIn(scanResult = live)
            harness.explorerScreen.HyperTextExplorerHost(
                snapIn = snapIn,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
        }

        // 3. Bluetooth partition (compact multi-column graph with external root + curved arrows + arrowheads)
        renderBoth("03-screendoc-bluetooth-curved") { harness ->
            val snapIn = harness.explorerScreen.rememberScreenDocSnapIn(
                scanResult = live,
                initialPartitionId = "partition-bluetooth",
            )
            val vp = rememberHyperTextViewportState(initialZoom = 0.75f)
            harness.explorerScreen.HyperTextExplorerHost(
                snapIn = snapIn,
                viewportState = vp,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
        }

        // 4. Filter side pane (partition picker)
        renderBoth("04-screendoc-filter-pane") { harness ->
            val snapIn = harness.explorerScreen.rememberScreenDocSnapIn(scanResult = live)
            val vp = rememberHyperTextViewportState()
            harness.explorerScreen.HyperTextExplorerHost(snapIn = snapIn, viewportState = vp)
            LaunchedEffect(Unit) {
                harness.modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                    snapIn.FilterSidePane(noOpActions(vp))
                }
            }
        }

        // 5. Node detail side pane (PdfViewerScreen — shows OptionalParameters + Jump to Screen + Focus links)
        renderBoth("05-screendoc-node-sidepane") { harness ->
            val snapIn = harness.explorerScreen.rememberScreenDocSnapIn(scanResult = live)
            val vp = rememberHyperTextViewportState()
            val canvas = snapIn.rememberCanvas()
            val pdfTarget = canvas.targetDescriptors.firstOrNull { it.label == "PdfViewerScreen" }
                ?: canvas.targetDescriptors.first()
            harness.explorerScreen.HyperTextExplorerHost(
                snapIn = snapIn,
                viewportState = vp,
                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.TARGETS,
            )
            LaunchedEffect(Unit) {
                harness.modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                    snapIn.TargetSidePane(target = pdfTarget, actions = noOpActions(vp))
                }
            }
        }
    }

    @Test
    fun recordInteractiveScreenDocDemoFramesWhenRequested() {
        val framesDir = System.getenv("HYPERTEXT_VIDEO_FRAMES_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: return
        framesDir.mkdirs()

        val live = ScreenDocReflectionScanner.scanCompiledModule()
        val harness = createHarness()
        val w = 400
        val h = 234
        var frameIndex = 0
        lateinit var vp: HyperTextViewportState

        val scene = ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, w to h),
                MenuWindow.MenuWindowKnobListener provides harness.mainKnob,
                MenuWindow.MenuWindowLogger provides SilentLogger,
            ) {
                vp = rememberHyperTextViewportState()
                val snapIn = harness.explorerScreen.rememberScreenDocSnapIn(scanResult = live)
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            harness.explorerScreen.HyperTextExplorerHost(
                                snapIn = snapIn,
                                viewportState = vp,
                                initialScrollMode = HyperTextExplorerBaseScreen.ScrollMode.SELECT,
                            )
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
                                CompositionLocalProvider(
                                    MenuWindow.MenuWindowKnobListener provides harness.modalKnob,
                                ) {
                                    sidePaneUi()
                                }
                            }
                        }
                    }
                    val modalOverlay = harness.modalMenuService.modalMenuOverlay.collectAsState().value
                    modalOverlay?.let {
                        CompositionLocalProvider(
                            MenuWindow.MenuWindowKnobListener provides harness.modalKnob,
                        ) {
                            it()
                        }
                    }
                }
            }
        }

        fun settle(ticks: Int = 3) {
            repeat(ticks) { scene.render() }
        }

        fun capture(repeatFrames: Int = 1) {
            val bytes = scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                ?: error("Failed to encode frame $frameIndex")
            repeat(repeatFrames) {
                File(framesDir, "frame_%04d.png".format(frameIndex++)).writeBytes(bytes)
            }
        }

        fun knobRight(times: Int = 1, holdFrames: Int = 2) {
            repeat(times) {
                harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
                settle(2)
                capture(holdFrames)
            }
        }

        fun knobPress(holdFrames: Int = 6) {
            harness.inputFlow.tryEmit(InputEvent.NavKnobPressed)
            settle(3)
            capture(holdFrames)
        }

        scene.use {
            settle(6)
            // 1. Opening shot: Apps partition at 100% in Toolbar (SELECT) mode
            capture(12)

            // 2. Open mode modal menu (toolbar index 0 = scroll/mode button), pick Pan Left/Right
            knobPress(holdFrames = 8)        // opens mode modal (0=Up/Down, 1=Left/Right, 2=Targets)
            knobRight(1, holdFrames = 6)     // highlight Left/Right
            knobPress(holdFrames = 6)        // enters SCROLL_LEFT_RIGHT (pill lights up!)

            // Pan right smoothly across Apps columns via real knob turns
            knobRight(10, holdFrames = 2)
            capture(6)
            // Press knob -> return to Toolbar (SELECT)
            knobPress(holdFrames = 6)

            // Enter Pan Up/Down via mode menu and pan down smoothly
            knobPress(holdFrames = 6)        // mode modal (0=Up/Down)
            knobPress(holdFrames = 6)        // enters SCROLL_UP_DOWN
            knobRight(8, holdFrames = 2)
            capture(6)
            knobPress(holdFrames = 6)        // return to Toolbar (SELECT)

            // 3. Smooth zoom out to show whole curved graph, then zoom back to 85%
            for (scale in listOf(0.85f, 0.70f, 0.55f, 0.45f, 0.40f)) {
                vp.setZoom(scale)
                settle(3)
                capture(3)
            }
            capture(8)
            for (scale in listOf(0.55f, 0.70f, 0.85f, 1.0f)) {
                vp.setZoom(scale)
                settle(3)
                capture(2)
            }
            capture(5)

            // 4. Open Filter side pane (toolbar index 1 = Filter button) and switch to Bluetooth (auto Fit All!)
            knobRight(1, holdFrames = 6)     // highlight Filter button (🏷*)
            knobPress(holdFrames = 10)       // opens SELECT PARTITION side pane
            knobRight(1, holdFrames = 5)     // ✓ Apps (31)
            knobRight(1, holdFrames = 8)     // Bluetooth (7)
            knobPress(holdFrames = 14)       // switches to Bluetooth + auto Fit All!

            // Zoom Bluetooth to 80% for big crisp curved arrows & cards
            vp.setZoom(0.80f)
            settle(3)
            capture(8)

            // 5. Enter TARGETS mode via mode menu (toolbar left 1 back to index 0 -> press -> down 2 -> press)
            harness.inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT))
            settle(2)
            capture(5)
            knobPress(holdFrames = 6)        // opens mode modal
            knobRight(1, holdFrames = 4)     // Left/Right
            knobRight(1, holdFrames = 7)     // Targets
            knobPress(holdFrames = 12)       // enters TARGETS mode! (dartboard pill lit, footer shows Screen Nodes (1/N of 8))

            // Cycle through visible target cards with the rotary knob:
            // BMWMainMenu (1/3) -> BluetoothPairingMenu (2/3) -> BtEmptyMenu (3/3)
            knobRight(1, holdFrames = 10)
            knobRight(1, holdFrames = 10)

            // Press knob on focused BtEmptyMenu -> opens TargetSidePane with metadata & actions!
            knobPress(holdFrames = 16)

            // Scroll to "Return to Toolbar" (Go Back, Jump to Screen, Return to Toolbar -> 2 ticks right)
            // Wait: BtEmptyMenu has Go Back (0), Jump to Screen (1), Return to Toolbar (2)
            knobRight(1, holdFrames = 6)
            knobRight(1, holdFrames = 10)
            knobPress(holdFrames = 16)       // back to clean Toolbar mode + DateTime footer!
        }

        assertTrue("Expected > 100 demo frames, got $frameIndex", frameIndex > 100)
    }

    private fun noOpActions(vp: HyperTextViewportState): HyperTextExplorerActions<PlacedScreenDocNode> =
        object : HyperTextExplorerActions<PlacedScreenDocNode> {
            override val viewportState = vp
            override fun openTargetSidePane(target: HyperTextTarget<PlacedScreenDocNode>) {}
            override fun openFilterSidePane() {}
            override fun closeSidePane() {}
            override fun returnToToolbar() {}
            override fun panToTarget(targetId: String) {}
            override fun panToCanvasPoint(xDp: Dp, yDp: Dp) {}
            override fun goBack() {}
            override fun navigateToRoot() {}
        }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
