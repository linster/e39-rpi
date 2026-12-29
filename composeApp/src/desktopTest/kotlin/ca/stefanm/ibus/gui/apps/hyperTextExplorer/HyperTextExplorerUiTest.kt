@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.inject.Provider

@OptIn(ExperimentalTestApi::class)
class HyperTextExplorerUiTest {

    private fun fakeKnobPair(): Pair<MutableSharedFlow<InputEvent>, Pair<KnobListenerService, KnobListenerService>> {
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
        return inputFlow to (main to aux)
    }

    private fun createScreen(
        inputFlow: MutableSharedFlow<InputEvent>,
        mainKnob: KnobListenerService,
        auxKnob: KnobListenerService,
    ): HyperTextExplorerScreen {
        val navigator = Navigator(
            rootNode = object : ca.stefanm.ibus.gui.menu.navigator.NavigationNode<Nothing> {
                override val thisClass = this::class.java
                override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
            },
            logger = SilentLogger,
        )
        val traverser = NavigationNodeTraverser(
            navigator = Provider { navigator },
            allNodes = Provider { emptySet() },
            logger = SilentLogger,
        )
        return HyperTextExplorerScreen(
            knobListenerServiceMain = mainKnob,
            knobListenerServiceMainAux = auxKnob,
            modalMenuService = createTestModalMenuService(),
            logger = SilentLogger,
            navigationNodeTraverser = traverser,
            trackButtonArbiter = TrackButtonArbiter(inputFlow, SilentLogger),
        )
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
    fun zoomClampAndFitScaleMath() {
        assertEquals(HyperTextViewportState.ZOOM_MIN, HyperTextViewportState.clampZoom(0.01f), 0.0001f)
        assertEquals(HyperTextViewportState.ZOOM_MAX, HyperTextViewportState.clampZoom(99f), 0.0001f)
        assertEquals(1.5f, HyperTextViewportState.clampZoom(1.5f), 0.0001f)

        assertEquals(0.5f, HyperTextViewportState.computeFitWidthScale(400, 800f)!!, 0.0001f)
        assertEquals(0.25f, HyperTextViewportState.computeFitHeightScale(200, 800f)!!, 0.0001f)
        assertEquals(0.25f, HyperTextViewportState.computeFitAllScale(400, 200, 800f, 800f)!!, 0.0001f)
    }

    @Test
    fun centerPreservingScrollKeepsLogicalCenterFixedOnZoom() {
        // Viewport 200x100, currently scrolled to (100, 50) -> center is at (200, 100) at 1x.
        // At 2x, that logical point is at (400, 200) -> new scroll should be (300, 150).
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

        // Pan right and down
        state.panBy(dxPx = 80f, dyPx = 60f)
        waitForIdle()
        assertTrue("Horizontal scroll should advance after pan", state.horizontalScrollState.value > 0)
        assertTrue("Vertical scroll should advance after pan", state.verticalScrollState.value > 0)

        // Zoom in to 200%
        state.setZoom(2.0f)
        waitForIdle()
        assertEquals(200, state.zoomPercent)
        assertTrue("Zooming in should expand horizontal scroll range", state.horizontalScrollState.maxValue > initialMaxH)
        assertTrue("Zooming in should expand vertical scroll range", state.verticalScrollState.maxValue > initialMaxV)

        // Fit all shrinks scale to fit 1000x800 inside viewport
        state.fitAll(density)
        waitForIdle()
        assertTrue("Fit All should zoom below 100% for 1000x800 in 400x234", state.zoomScale < 1f)
        assertEquals(0, state.horizontalScrollState.value)
        assertEquals(0, state.verticalScrollState.value)
    }

    @Test
    fun northButtonRowAndBodyRenderTogether() = runComposeUiTest {
        val (inputFlow, knobs) = fakeKnobPair()
        val screen = createScreen(inputFlow, knobs.first, knobs.second)

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                Box(Modifier.size(400.dp, 234.dp)) {
                    screen.HyperTextExplorer(title = "HyperText Explorer")
                }
            }
        }

        waitForIdle()
        onNodeWithText("HYPERTEXT EXPLORER").assertIsDisplayed()
        onNodeWithText("100%").assertIsDisplayed()
        onNodeWithText("(0, 0)").assertIsDisplayed()
    }

    @Test
    fun headlessRenderAtE39AndCardputerResolutions() {
        val (inputFlow, knobs) = fakeKnobPair()
        val screen = createScreen(inputFlow, knobs.first, knobs.second)

        for ((w, h, profile) in listOf(
            Triple(400, 234, DisplayProfile.E39),
            Triple(320, 170, DisplayProfile.CARDPUTER_ZERO),
        )) {
            val bytes = ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) {
                CompositionLocalProvider(
                    ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                    LocalDisplayMetrics provides DisplayMetrics.resolve(profile, w to h),
                ) {
                    screen.HyperTextExplorer(title = "HyperText Explorer")
                }
            }.use { scene ->
                scene.render()
                scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                    ?: error("Failed to encode PNG for ${w}x${h}")
            }
            assertTrue("Rendered PNG for ${w}x${h} should be non-empty", bytes.size > 512)
            System.getenv("HYPERTEXT_RENDER_OUT_DIR")?.takeIf { it.isNotBlank() }?.let { dir ->
                val outFile = java.io.File(dir, "hypertext-${profile.name.lowercase()}-${w}x${h}.png")
                outFile.parentFile?.mkdirs()
                outFile.writeBytes(bytes)
            }
        }
    }
}
