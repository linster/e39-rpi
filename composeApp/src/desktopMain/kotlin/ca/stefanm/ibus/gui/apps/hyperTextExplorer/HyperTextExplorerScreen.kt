package ca.stefanm.ibus.gui.apps.hyperTextExplorer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.CenterGradientWithEdgeHighlight
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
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
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,

    @Named(ApplicationModule.KNOB_LISTENER_MAIN_AUX)
    private val knobListenerServiceMainAux: KnobListenerService,

    private val modalMenuService: ModalMenuService,
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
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
    ) {
        val knobStateMain = KnobObserverBuilderState.setupListener(
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            tag = TAG,
        )
        val scrollMode = remember { mutableStateOf(ScrollMode.SELECT) }
        val zoomPercent = remember { mutableStateOf(100) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
        ) {
            HeaderBar(
                title = title,
                statusText = "${zoomPercent.value}%",
            )

            TopMenuBar(
                knobState = knobStateMain,
                scrollMode = scrollMode.value,
                zoomPercent = zoomPercent.value,
                requestUiModeScroll = { mode ->
                    scrollMode.value = mode
                },
                requestZoomPercentSlider = {},
                requestZoomFitWidth = {},
                requestZoomFitHeight = {},
                requestZoomFitAll = {},
            )

            ContentArea(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }

    @Composable
    fun ContentArea(
        modifier: Modifier = Modifier,
    ) {
        Box(
            modifier = modifier
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "HyperText Explorer Content Area",
                color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                fontSize = ThemeWrapper.ThemeHandle.current.smallItem.fontSize,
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
                                .padding(start = 5.dp, end = 5.dp),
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
                                .padding(start = 5.dp, end = 5.dp),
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
                                .padding(start = 10.dp, end = 10.dp),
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
