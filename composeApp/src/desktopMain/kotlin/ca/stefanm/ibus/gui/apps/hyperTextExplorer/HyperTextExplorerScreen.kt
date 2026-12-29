package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.CenterGradientWithEdgeHighlight
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.RegisterTrackButtonHandler
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "HyperTextExplorerScreen",
    description = "Interactive 2D pan-and-zoom HyperText explorer screen for navigating spatial node layouts (#104)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@AppsScreenDocPartition
@AutoDiscover
class HyperTextExplorerScreen @Inject constructor(
    @param:Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,

    @param:Named(ApplicationModule.KNOB_LISTENER_MAIN_AUX)
    private val knobListenerServiceMainAux: KnobListenerService,

    private val modalMenuService: ModalMenuService,
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val trackButtonArbiter: TrackButtonArbiter,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "HyperTextExplorerScreen"
    }

    enum class ScrollMode {
        SCROLL_LEFT_RIGHT,
        SCROLL_UP_DOWN,
        SELECT,
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = HyperTextExplorerScreen::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = {
        HyperTextExplorer(title = "HyperText Explorer")
    }

    @Composable
    fun HyperTextExplorer(
        title: String,
        viewportState: HyperTextViewportState = rememberHyperTextViewportState(),
        bodyContent: @Composable BoxScope.(zoomScale: Float) -> Unit = { zoomScale ->
            FramedXYGridBackdrop(zoomScale = zoomScale)
        },
    ) {
        val knobStateMain = KnobObserverBuilderState.setupListener(
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            tag = TAG,
        )
        val scrollMode = remember { mutableStateOf(ScrollMode.SELECT) }
        val density = LocalDensity.current

        DisposableEffect(Unit) {
            onDispose {
                knobListenerServiceMainAux.disableListener()
                knobListenerServiceMain.enableListener()
            }
        }

        RegisterTrackButtonHandler(
            arbiter = trackButtonArbiter,
            name = TAG,
            enabled = scrollMode.value != ScrollMode.SELECT,
            onNext = {
                when (scrollMode.value) {
                    ScrollMode.SCROLL_LEFT_RIGHT -> viewportState.panToHorizontalEnd()
                    ScrollMode.SCROLL_UP_DOWN -> viewportState.panToVerticalEnd()
                    ScrollMode.SELECT -> {}
                }
            },
            onPrev = {
                when (scrollMode.value) {
                    ScrollMode.SCROLL_LEFT_RIGHT -> viewportState.panToHorizontalStart()
                    ScrollMode.SCROLL_UP_DOWN -> viewportState.panToVerticalStart()
                    ScrollMode.SELECT -> {}
                }
            },
        )

        LaunchedEffect(scrollMode.value) {
            logger.d(TAG, "ScrollMode changing ${scrollMode.value}")
            when (scrollMode.value) {
                ScrollMode.SCROLL_LEFT_RIGHT,
                ScrollMode.SCROLL_UP_DOWN -> {
                    knobListenerServiceMain.disableListener()
                    knobListenerServiceMainAux.enableListener()
                }
                ScrollMode.SELECT -> {
                    knobListenerServiceMainAux.disableListener()
                    knobListenerServiceMain.enableListener()
                }
            }

            if (scrollMode.value == ScrollMode.SELECT) return@LaunchedEffect

            knobListenerServiceMainAux.knobTurnEvents(true).collect { event ->
                when (event) {
                    InputEvent.NavKnobPressed -> {
                        scrollMode.value = ScrollMode.SELECT
                    }
                    is InputEvent.NavKnobTurned -> {
                        val delta = HyperTextViewportState.KNOB_PAN_STEP_PX * event.direction.toSign()
                        when (scrollMode.value) {
                            ScrollMode.SCROLL_LEFT_RIGHT -> viewportState.panByImmediate(dxPx = delta, dyPx = 0f)
                            ScrollMode.SCROLL_UP_DOWN -> viewportState.panByImmediate(dxPx = 0f, dyPx = delta)
                            ScrollMode.SELECT -> {}
                        }
                    }
                    else -> {}
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
        ) {
            HeaderBar(
                title = title,
                statusText = "${viewportState.zoomPercent}%",
            )

            TopMenuBar(
                knobState = knobStateMain,
                scrollMode = scrollMode.value,
                zoomPercent = viewportState.zoomPercent,
                requestUiModeScroll = { mode ->
                    scrollMode.value = mode
                },
                requestZoomPercentSlider = {
                    val scale = 100f
                    modalMenuService.showFloatSlider(
                        initialValue = viewportState.zoomScale * scale,
                        validItems = (HyperTextViewportState.ZOOM_MIN * scale)..(HyperTextViewportState.ZOOM_MAX * scale),
                        step = 5f,
                        hintText = "Zoom",
                        onCurrentValueChanged = { sliderPercent ->
                            viewportState.setZoom(sliderPercent / scale)
                        },
                    )
                },
                requestZoomFitWidth = { viewportState.fitWidth(density) },
                requestZoomFitHeight = { viewportState.fitHeight(density) },
                requestZoomFitAll = { viewportState.fitAll(density) },
            )

            ScrollablePanZoomSurface(
                state = viewportState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                content = bodyContent,
            )
        }
    }

    @Composable
    fun HeaderBar(
        title: String,
        statusText: String? = null,
    ) {
        CenterGradientWithEdgeHighlight {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title.uppercase(),
                    fontSize = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontSize,
                    fontWeight = FontWeight.Bold,
                    color = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontColor,
                )

                if (statusText != null) {
                    Text(
                        text = statusText.uppercase(),
                        fontSize = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontSize,
                        fontWeight = FontWeight.Bold,
                        color = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontColor,
                    )
                }
            }
        }
    }

    @Composable
    fun TopMenuBar(
        knobState: KnobObserverBuilderState,
        scrollMode: ScrollMode,
        zoomPercent: Int,
        requestUiModeScroll: (ScrollMode) -> Unit,
        requestZoomPercentSlider: () -> Unit,
        requestZoomFitWidth: () -> Unit,
        requestZoomFitHeight: () -> Unit,
        requestZoomFitAll: () -> Unit,
    ) {
        val menuScope = rememberCoroutineScope()
        Row(
            modifier = Modifier
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.width(IntrinsicSize.Min)) {
                val measurements = ThemeWrapper.ThemeHandle.current.smallItem
                val colors = ThemeWrapper.ThemeHandle.current.colors

                Row(
                    modifier = Modifier
                        .padding(
                            top = (measurements.chipWidth * 0.5).dp,
                            start = (measurements.chipWidth * 0.5).dp,
                        )
                        .width(IntrinsicSize.Max),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.background(
                            color = if (scrollMode == ScrollMode.SCROLL_UP_DOWN) {
                                colors.selectedColor
                            } else {
                                colors.textMenuColorAccent
                            },
                            shape = RoundedCornerShape(50),
                        )
                    ) {
                        // Scroll up-down
                        Text(
                            "\uD83D\uDCDC \uD83E\uDC59",
                            fontSize = measurements.fontSize,
                            modifier = Modifier
                                .clickable { requestUiModeScroll(ScrollMode.SCROLL_UP_DOWN) }
                                .padding(horizontal = 3.dp),
                        )
                    }

                    Box(
                        Modifier.background(
                            color = if (scrollMode == ScrollMode.SCROLL_LEFT_RIGHT) {
                                colors.selectedColor
                            } else {
                                colors.textMenuColorAccent
                            },
                            shape = RoundedCornerShape(50),
                        )
                    ) {
                        // Scroll left-right
                        Text(
                            "\uD83D\uDCDC \uD83E\uDC58",
                            fontSize = measurements.fontSize,
                            modifier = Modifier
                                .clickable { requestUiModeScroll(ScrollMode.SCROLL_LEFT_RIGHT) }
                                .padding(horizontal = 3.dp),
                        )
                    }

                    Box(
                        Modifier.background(
                            color = if (scrollMode == ScrollMode.SELECT) {
                                colors.selectedColor
                            } else {
                                colors.textMenuColorAccent
                            },
                            shape = RoundedCornerShape(50),
                        )
                    ) {
                        // Select / pointer
                        Text(
                            "\uD83D\uDDB0",
                            fontSize = measurements.fontSize,
                            modifier = Modifier
                                .clickable { requestUiModeScroll(ScrollMode.SELECT) }
                                .padding(horizontal = 6.dp),
                        )
                    }
                }
            }

            Row(
                Modifier.wrapContentWidth(Alignment.End)
            ) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier,
                        label = "\uD83D\uDCDC",
                        isSmallSize = true,
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            modalMenuService.showModalMenu(
                                dimensions = ModalMenuService.PixelDoubledModalMenuDimensions(
                                    menuTopLeft = IntOffset(320, 50),
                                    menuWidth = 210,
                                ).toNormalModalMenuDimensions(),
                                autoCloseOnSelect = false,
                                menuData = ModalMenu(
                                    chipOrientation = ItemChipOrientation.W,
                                    items = listOf(
                                        ModalMenu.ModalMenuItem(
                                            title = "\uD83D\uDCDC \uD83E\uDC59",
                                            onClicked = {
                                                menuScope.launch {
                                                    modalMenuService.closeModalMenu()
                                                    requestUiModeScroll(ScrollMode.SCROLL_UP_DOWN)
                                                }
                                            },
                                        ),
                                        ModalMenu.ModalMenuItem(
                                            title = "\uD83D\uDCDC \uD83E\uDC58",
                                            onClicked = {
                                                menuScope.launch {
                                                    modalMenuService.closeModalMenu()
                                                    requestUiModeScroll(ScrollMode.SCROLL_LEFT_RIGHT)
                                                }
                                            },
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier,
                        label = "⏻",
                        isSmallSize = true,
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            modalMenuService.showModalMenu(
                                dimensions = ModalMenuService.PixelDoubledModalMenuDimensions(
                                    menuTopLeft = IntOffset(50, 50),
                                    menuWidth = 550,
                                ).toNormalModalMenuDimensions(),
                                menuData = ModalMenu(
                                    chipOrientation = ItemChipOrientation.W,
                                    items = listOf(
                                        ModalMenu.ModalMenuItem(
                                            title = "Back to Explorer",
                                            onClicked = { modalMenuService.closeModalMenu() },
                                        ),
                                        ModalMenu.ModalMenuItem(
                                            title = "Go Back",
                                            onClicked = {
                                                modalMenuService.closeModalMenu()
                                                navigationNodeTraverser.goBack()
                                            },
                                        ),
                                        ModalMenu.ModalMenuItem(
                                            title = "Close Explorer",
                                            onClicked = {
                                                modalMenuService.closeModalMenu()
                                                navigationNodeTraverser.navigateToRoot()
                                            },
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier,
                        label = "\uD83D\uDD0D$zoomPercent%",
                        isSmallSize = true,
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            requestZoomPercentSlider()
                        },
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier,
                        label = "\uD83D\uDD0D\uD83E\uDC58",
                        isSmallSize = true,
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            requestZoomFitWidth()
                        },
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier,
                        label = "\uD83D\uDD0D\uD83E\uDC59",
                        isSmallSize = true,
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            requestZoomFitHeight()
                        },
                    )
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier,
                        label = "\uD83D\uDD0D\uD83D\uDDCE",
                        isSmallSize = true,
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            requestZoomFitAll()
                        },
                    )
                }
            }
        }
    }
}
