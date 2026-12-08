package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.halveIfNotPixelDoubled
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Named

/**
 * Full-screen solid color and brightness-ramp test patterns for diagnosing
 * BMBT sync-on-green loss on bright pictures (e39-rpi-hw#2) and checking
 * RGB channel balance.
 */
object DisplayColorTestModel {

    const val RAMP_STEP_PERCENT = 5

    enum class ColorTestPattern(
        val menuTitle: String,
        val shortLabel: String,
        val solidColor: Color?,
    ) {
        BLACK("Solid Black (0, 0, 0)", "Black 0%", Color(0, 0, 0)),
        RED("Solid Red (255, 0, 0)", "Red 100%", Color(255, 0, 0)),
        BLUE("Solid Blue (0, 0, 255)", "Blue 100%", Color(0, 0, 255)),
        MAGENTA("Solid Magenta (255, 0, 255)", "Magenta (R+B, 0% G)", Color(255, 0, 255)),
        GREY_50("50% Grey (128, 128, 128)", "Grey 50%", Color(128, 128, 128)),
        GREEN("Solid Green (0, 255, 0)", "Green 100%", Color(0, 255, 0)),
        CYAN("Solid Cyan (0, 255, 255)", "Cyan (G+B)", Color(0, 255, 255)),
        YELLOW("Solid Yellow (255, 255, 0)", "Yellow (R+G)", Color(255, 255, 0)),
        WHITE("Solid White (255, 255, 255)", "White 100%", Color(255, 255, 255)),
        COLOR_BARS("Color Bars (RGBCMYWK)", "Color Bars (100%)", null),
    }

    /** Standard 100% EBU/SMPTE 8-bar sequence: White, Yellow, Cyan, Green, Magenta, Red, Blue, Black. */
    val colorBarColors: List<Color> = listOf(
        Color(255, 255, 255),
        Color(255, 255, 0),
        Color(0, 255, 255),
        Color(0, 255, 0),
        Color(255, 0, 255),
        Color(255, 0, 0),
        Color(0, 0, 255),
        Color(0, 0, 0),
    )

    enum class RampChannel(val displayName: String) {
        GREEN("Green"),
        GREY("Grey"),
    }

    sealed interface TestMode {
        data class SolidCycle(val index: Int) : TestMode {
            val pattern: ColorTestPattern
                get() = ColorTestPattern.entries[Math.floorMod(index, ColorTestPattern.entries.size)]
        }

        data class StepChannel(val channel: RampChannel, val percent: Int) : TestMode
    }

    fun percentToByte(percent: Int): Int =
        ((percent.coerceIn(0, 100) * 255 + 50) / 100)

    fun colorFor(mode: TestMode): Color? = when (mode) {
        is TestMode.SolidCycle -> mode.pattern.solidColor
        is TestMode.StepChannel -> {
            val v = percentToByte(mode.percent)
            when (mode.channel) {
                RampChannel.GREEN -> Color(0, v, 0)
                RampChannel.GREY -> Color(v, v, v)
            }
        }
    }

    fun labelFor(mode: TestMode): String = when (mode) {
        is TestMode.SolidCycle -> mode.pattern.shortLabel
        is TestMode.StepChannel -> {
            val p = mode.percent.coerceIn(0, 100)
            val b = percentToByte(p)
            "${mode.channel.displayName} $p% ($b/255)"
        }
    }

    fun step(
        mode: TestMode,
        clicks: Int,
        direction: InputEvent.NavKnobTurned.Direction,
    ): TestMode {
        val delta = clicks * if (direction == InputEvent.NavKnobTurned.Direction.RIGHT) 1 else -1
        return when (mode) {
            is TestMode.SolidCycle -> {
                val count = ColorTestPattern.entries.size
                TestMode.SolidCycle(Math.floorMod(mode.index + delta, count))
            }
            is TestMode.StepChannel -> {
                val next = (mode.percent + delta * RAMP_STEP_PERCENT).coerceIn(0, 100)
                mode.copy(percent = next)
            }
        }
    }
}

@ScreenDoc(
    screenName = "DisplayColorTestScreen",
    description = "Full-screen solid color and brightness-ramp test patterns (bypasses bottom bar and brightness tint) " +
            "for testing BMBT video sync and RGB levels."
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("colorTestMenu")
@ScreenDoc.OpensSubScreen("colorTestFullScreen")
@SettingsScreenDocPartition
@AutoDiscover
class DisplayColorTestScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerService: KnobListenerService,
    private val bottomBarController: BottomBarController,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "DisplayColorTestScreen"
        const val HUD_AUTO_HIDE_MS = 1_500L
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = DisplayColorTestScreen::class.java

    private sealed interface ViewState {
        object Menu : ViewState
        data class FullScreen(val mode: DisplayColorTestModel.TestMode) : ViewState
    }

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        var viewState by remember { mutableStateOf<ViewState>(ViewState.Menu) }

        when (val state = viewState) {
            ViewState.Menu -> colorTestMenu(
                onStartMode = { mode ->
                    logger.i(TAG, "Starting display color test: ${DisplayColorTestModel.labelFor(mode)}")
                    viewState = ViewState.FullScreen(mode)
                }
            )
            is ViewState.FullScreen -> colorTestFullScreen(
                mode = state.mode,
                onModeChanged = { next ->
                    logger.i(TAG, "Display color test changed: ${DisplayColorTestModel.labelFor(next)}")
                    viewState = ViewState.FullScreen(next)
                },
                onExit = {
                    logger.i(TAG, "Exiting display color test")
                    viewState = ViewState.Menu
                }
            )
        }
    }

    @ScreenDoc.SubScreen(
        screenName = "colorTestMenu",
        paneDescription = "Choose a solid color, color bars, or brightness ramp to display full-screen."
    )
    @ScreenDoc.SubScreen.AllowsCloseParent
    @ScreenDoc.SubScreen.NavigateToSubscreen("colorTestFullScreen")
    @Composable
    fun colorTestMenu(
        onStartMode: (DisplayColorTestModel.TestMode) -> Unit,
    ) {
        val items: List<MenuItem> = buildList {
            add(TextMenuItem(
                title = "Cycle All Colors (Turn Knob)",
                onClicked = { onStartMode(DisplayColorTestModel.TestMode.SolidCycle(0)) }
            ))
            add(TextMenuItem(
                title = "Step Green Brightness (0-100%)",
                onClicked = {
                    onStartMode(
                        DisplayColorTestModel.TestMode.StepChannel(
                            DisplayColorTestModel.RampChannel.GREEN,
                            0
                        )
                    )
                }
            ))
            add(TextMenuItem(
                title = "Step Grey Brightness (0-100%)",
                onClicked = {
                    onStartMode(
                        DisplayColorTestModel.TestMode.StepChannel(
                            DisplayColorTestModel.RampChannel.GREY,
                            0
                        )
                    )
                }
            ))
            DisplayColorTestModel.ColorTestPattern.entries.forEachIndexed { idx, pattern ->
                add(TextMenuItem(
                    title = pattern.menuTitle,
                    onClicked = { onStartMode(DisplayColorTestModel.TestMode.SolidCycle(idx)) }
                ))
            }
        }

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Display Color Test",
            prependGoBackEntry = true,
            items = items,
        )
    }

    @ScreenDoc.SubScreen(
        screenName = "colorTestFullScreen",
        paneDescription = "Full-screen pure color or color-bar pattern. Turn knob to cycle/step, click to return to menu."
    )
    @ScreenDoc.SubScreen.NavigateToSubscreen("colorTestMenu")
    @OptIn(ExperimentalCoroutinesApi::class)
    @Composable
    fun colorTestFullScreen(
        mode: DisplayColorTestModel.TestMode,
        onModeChanged: (DisplayColorTestModel.TestMode) -> Unit,
        onExit: () -> Unit,
    ) {
        bottomBarController.HideBottomPanelWhileInComposition()

        var currentMode by remember { mutableStateOf(mode) }
        LaunchedEffect(mode) { currentMode = mode }

        // Briefly identify the pattern on entry / knob turn, then hide completely so
        // 100% of screen pixels are pure solid color for APL and scope measurements.
        var showHud by remember { mutableStateOf(true) }
        LaunchedEffect(currentMode) {
            showHud = true
            delay(HUD_AUTO_HIDE_MS)
            showHud = false
        }

        LaunchedEffect(Unit) {
            knobListenerService.knobTurnEvents().collect { event ->
                when (event) {
                    is InputEvent.NavKnobTurned -> {
                        val next = DisplayColorTestModel.step(currentMode, event.clicks, event.direction)
                        currentMode = next
                        onModeChanged(next)
                    }
                    is InputEvent.NavKnobPressed -> onExit()
                    else -> {}
                }
            }
        }

        FullScreenPatternCanvas(
            mode = currentMode,
            showHud = showHud,
        )
    }
}

@Composable
internal fun FullScreenPatternCanvas(
    mode: DisplayColorTestModel.TestMode,
    showHud: Boolean,
) {
    val solidColor = DisplayColorTestModel.colorFor(mode)
    Box(
        modifier = if (solidColor != null) {
            Modifier.fillMaxSize().background(solidColor)
        } else {
            Modifier.fillMaxSize()
        }
    ) {
        if (solidColor == null) {
            Row(Modifier.fillMaxSize()) {
                for (barColor in DisplayColorTestModel.colorBarColors) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(barColor))
                }
            }
        }

        if (showHud) {
            val hint = when (mode) {
                is DisplayColorTestModel.TestMode.SolidCycle -> "Turn: next · Click: menu"
                is DisplayColorTestModel.TestMode.StepChannel -> "Turn: ±5% · Click: menu"
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp.halveIfNotPixelDoubled())
                    .background(Color(0f, 0f, 0f, 0.72f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp.halveIfNotPixelDoubled(), vertical = 6.dp.halveIfNotPixelDoubled())
            ) {
                Text(
                    text = "${DisplayColorTestModel.labelFor(mode)}  ·  $hint",
                    color = Color.White,
                    fontSize = 18.sp.halveIfNotPixelDoubled(),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
