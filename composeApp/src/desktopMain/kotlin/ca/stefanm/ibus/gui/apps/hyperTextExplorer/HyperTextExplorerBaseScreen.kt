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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.CenterGradientWithEdgeHighlight
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.RegisterTrackButtonHandler
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Reusable abstract base app for 2D pan-and-zoom HyperText explorers (#104).
 *
 * Each concrete explorer (such as `ScreenDocPartitionExplorerScreen` or future mind-map
 * explorers) subclasses this as its own standalone [NavigationNode] app and supplies a
 * [HyperTextExplorerSnapIn] providing:
 * - an arbitrary canvas surface composable and spatial [HyperTextTarget] list,
 * - an overridable [HyperTextExplorerSnapIn.TargetOverlayItem] placed on top of the canvas
 *   and wired to the base explorer's enableable target knob listener (`KnobObserverBuilder`),
 * - a custom target detail side pane opened on target selection,
 * - an optional custom filter side pane opened from the north row Filter button, and
 * - a customizable target-selection `i/N of Total` footer formatter.
 */
abstract class HyperTextExplorerBaseScreen<T>(
    protected val knobListenerServiceMain: KnobListenerService,
    protected val knobListenerServiceMainAux: KnobListenerService,
    protected val modalMenuService: ModalMenuService,
    protected val logger: Logger,
    protected val navigationNodeTraverser: NavigationNodeTraverser,
    protected val trackButtonArbiter: TrackButtonArbiter,
    protected val bottomBarController: BottomBarController,
) : NavigationNode<Nothing> {

    enum class ScrollMode {
        SCROLL_LEFT_RIGHT,
        SCROLL_UP_DOWN,
        TARGETS,
        SELECT,
    }

    protected abstract val logTag: String

    @Composable
    protected abstract fun rememberSnapIn(
        incomingResult: Navigator.IncomingResult?,
    ): HyperTextExplorerSnapIn<T>

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = { incomingResult ->
        val snapIn = rememberSnapIn(incomingResult)
        HyperTextExplorerHost(snapIn = snapIn)
    }

    @Composable
    fun HyperTextExplorerHost(
        snapIn: HyperTextExplorerSnapIn<T>,
        viewportState: HyperTextViewportState = rememberHyperTextViewportState(),
        initialScrollMode: ScrollMode = ScrollMode.SELECT,
    ) {
        val scrollMode = remember { mutableStateOf(initialScrollMode) }
        val density = LocalDensity.current

        val canvas = snapIn.rememberCanvas()
        LaunchedEffect(canvas.sizeDp) {
            viewportState.contentSizeDp = canvas.sizeDp
        }

        val allPlacedTargets = canvas.targets
        val targets = canvas.targetDescriptors

        // Read reactive scroll / viewport / zoom values so visibleTargets recomputes live on pan/zoom.
        @Suppress("UNUSED_VARIABLE")
        val scrollXSnapshot = viewportState.horizontalScrollState.value
        @Suppress("UNUSED_VARIABLE")
        val scrollYSnapshot = viewportState.verticalScrollState.value
        @Suppress("UNUSED_VARIABLE")
        val viewportSnapshot = viewportState.viewportSizePx
        @Suppress("UNUSED_VARIABLE")
        val zoomSnapshot = viewportState.zoomScale

        val visiblePlacedTargets = allPlacedTargets.filter { placed ->
            viewportState.isTargetVisible(placed.target, density)
        }
        val visibleTargets = visiblePlacedTargets.map { it.target }

        val knobStateToolbar = KnobObserverBuilderState.setupEnableableListener(
            knobListenerService = knobListenerServiceMain,
            isEnabled = scrollMode.value == ScrollMode.SELECT,
            logger = logger,
            tag = "$logTag:toolbar",
        )
        val knobStateTargets = KnobObserverBuilderState.setupEnableableListener(
            knobListenerService = knobListenerServiceMain,
            isEnabled = scrollMode.value == ScrollMode.TARGETS && visibleTargets.isNotEmpty(),
            logger = logger,
            tag = "$logTag:targets",
        )

        val currentTargetKnobIndex by knobStateTargets.getCurrentSelectedItem().collectAsState(0)
        val allocatedIndexByTargetId = remember { mutableStateMapOf<String, Int>() }

        val focusedVisibleIndex0Based = visibleTargets.indexOfFirst { target ->
            allocatedIndexByTargetId[target.id] == currentTargetKnobIndex
        }
        val focusedTarget = visibleTargets.getOrNull(focusedVisibleIndex0Based)
        val focusedVisibleIndex1Based = if (focusedVisibleIndex0Based >= 0) focusedVisibleIndex0Based + 1 else 0

        val latestTargets by rememberUpdatedState(targets)
        val latestSnapIn by rememberUpdatedState(snapIn)
        val latestDensity by rememberUpdatedState(density)

        val actions = remember(viewportState, modalMenuService, navigationNodeTraverser) {
            object : HyperTextExplorerActions<T> {
                override val viewportState: HyperTextViewportState = viewportState

                override fun openTargetSidePane(target: HyperTextTarget<T>) {
                    val hostActions = this
                    modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                        latestSnapIn.TargetSidePane(target = target, actions = hostActions)
                    }
                }

                override fun openFilterSidePane() {
                    if (!latestSnapIn.supportsFiltering) return
                    val hostActions = this
                    modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                        latestSnapIn.FilterSidePane(actions = hostActions)
                    }
                }

                override fun closeSidePane() {
                    modalMenuService.closeSidePaneOverlay(true)
                }

                override fun returnToToolbar() {
                    modalMenuService.closeSidePaneOverlay(true)
                    scrollMode.value = ScrollMode.SELECT
                }

                override fun panToTarget(targetId: String) {
                    val target = latestTargets.firstOrNull { it.id == targetId } ?: return
                    panToCanvasPoint(target.centerXDp, target.centerYDp)
                }

                override fun panToCanvasPoint(xDp: Dp, yDp: Dp) {
                    viewportState.panToCanvasPoint(xDp = xDp, yDp = yDp, density = latestDensity)
                }

                override fun goBack() {
                    navigationNodeTraverser.goBack()
                }

                override fun navigateToRoot() {
                    navigationNodeTraverser.navigateToRoot()
                }
            }
        }

        val footerTextFlow = remember { MutableStateFlow("") }
        val activeScrollMode = scrollMode.value
        val formattedFooter = if (activeScrollMode == ScrollMode.TARGETS) {
            snapIn.formatTargetFooter(
                currentVisibleIndex1Based = focusedVisibleIndex1Based,
                visibleCount = visibleTargets.size,
                totalCount = targets.size,
                focusedTarget = focusedTarget,
            )
        } else {
            ""
        }
        SideEffect {
            if (activeScrollMode == ScrollMode.TARGETS && footerTextFlow.value != formattedFooter) {
                footerTextFlow.value = formattedFooter
            }
        }

        DisposableEffect(activeScrollMode) {
            if (activeScrollMode == ScrollMode.TARGETS) {
                bottomBarController.bottomBarViewState.value =
                    BottomBarController.BottomBarViewState.CustomStatus(footerTextFlow)
            }
            onDispose {
                if (activeScrollMode == ScrollMode.TARGETS) {
                    bottomBarController.bottomBarViewState.value = BottomBarController.BottomBarViewState.DateTime
                }
            }
        }

        DisposableEffect(Unit) {
            onDispose {
                knobListenerServiceMainAux.disableListener()
                knobListenerServiceMain.enableListener()
                bottomBarController.bottomBarViewState.value = BottomBarController.BottomBarViewState.DateTime
            }
        }

        LaunchedEffect(scrollMode.value) {
            if (scrollMode.value == ScrollMode.TARGETS) {
                knobStateTargets.resetIndexToStart()
            }
        }

        RegisterTrackButtonHandler(
            arbiter = trackButtonArbiter,
            name = logTag,
            enabled = scrollMode.value == ScrollMode.SCROLL_LEFT_RIGHT ||
                scrollMode.value == ScrollMode.SCROLL_UP_DOWN,
            onNext = {
                when (scrollMode.value) {
                    ScrollMode.SCROLL_LEFT_RIGHT -> viewportState.panToHorizontalEnd()
                    ScrollMode.SCROLL_UP_DOWN -> viewportState.panToVerticalEnd()
                    else -> {}
                }
            },
            onPrev = {
                when (scrollMode.value) {
                    ScrollMode.SCROLL_LEFT_RIGHT -> viewportState.panToHorizontalStart()
                    ScrollMode.SCROLL_UP_DOWN -> viewportState.panToVerticalStart()
                    else -> {}
                }
            },
        )

        val useAuxListener = when (scrollMode.value) {
            ScrollMode.SCROLL_LEFT_RIGHT,
            ScrollMode.SCROLL_UP_DOWN -> true
            // Never trap a knob-only user in TARGETS mode when 0 targets are visible in the viewport.
            ScrollMode.TARGETS -> visibleTargets.isEmpty()
            ScrollMode.SELECT -> false
        }

        LaunchedEffect(scrollMode.value, useAuxListener) {
            logger.d(logTag, "ScrollMode=${scrollMode.value} useAux=$useAuxListener")
            if (useAuxListener) {
                knobListenerServiceMain.disableListener()
                knobListenerServiceMainAux.enableListener()
            } else {
                knobListenerServiceMainAux.disableListener()
                knobListenerServiceMain.enableListener()
            }

            if (!useAuxListener) return@LaunchedEffect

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
                            else -> {}
                        }
                    }
                    else -> {}
                }
            }
        }

        val activeFilterSummary = snapIn.activeFilterSummary()?.takeIf { it.isNotBlank() }
        val statusText = if (activeFilterSummary != null) {
            "$activeFilterSummary · ${viewportState.zoomPercent}%"
        } else {
            "${viewportState.zoomPercent}%"
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
        ) {
            HeaderBar(
                title = snapIn.title,
                statusText = statusText,
            )

            TopMenuBar(
                knobState = knobStateToolbar,
                scrollMode = scrollMode.value,
                zoomPercent = viewportState.zoomPercent,
                supportsFiltering = snapIn.supportsFiltering,
                hasActiveFilter = activeFilterSummary != null,
                requestUiModeScroll = { mode ->
                    scrollMode.value = mode
                },
                requestOpenFilter = {
                    actions.openFilterSidePane()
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
            ) { zoomScale ->
                val activeFocusedId = if (scrollMode.value == ScrollMode.TARGETS) focusedTarget?.id else null

                // 1. Backdrop layers
                canvas.backdrops.forEach { backdropLayer ->
                    backdropLayer(zoomScale, activeFocusedId)
                }

                // 2. Non-interactive decorations (excluded from TARGETS knob cycling)
                canvas.decorations.forEach { decoration ->
                    val isVisible = viewportState.isRectVisible(
                        xDp = decoration.xDp,
                        yDp = decoration.yDp,
                        widthDp = decoration.widthDp ?: 64.dp,
                        heightDp = decoration.heightDp ?: 32.dp,
                        density = density,
                        anchor = decoration.anchor,
                        scalePolicy = decoration.scalePolicy,
                    )
                    if (isVisible) {
                        key(decoration.id) {
                            CanvasPlacedOverlay(
                                xDp = decoration.xDp,
                                yDp = decoration.yDp,
                                widthDp = decoration.widthDp,
                                heightDp = decoration.heightDp,
                                zoomScale = zoomScale,
                                anchor = decoration.anchor,
                                scalePolicy = decoration.scalePolicy,
                            ) {
                                decoration.content(zoomScale)
                            }
                        }
                    }
                }

                // 3. Visible interactive target overlays driven by enableable knobStateTargets
                visiblePlacedTargets.forEachIndexed { idx, placed ->
                    val target = placed.target
                    key(target.id) {
                        KnobObserverBuilder(knobStateTargets) { allocatedIndex, currentIndex ->
                            DisposableEffect(target.id, allocatedIndex) {
                                allocatedIndexByTargetId[target.id] = allocatedIndex
                                onDispose {
                                    if (allocatedIndexByTargetId[target.id] == allocatedIndex) {
                                        allocatedIndexByTargetId.remove(target.id)
                                    }
                                }
                            }

                            val onKnobActivate = CallWhen(currentIndexIs = allocatedIndex) {
                                actions.openTargetSidePane(target)
                            }
                            @Suppress("UNUSED_VARIABLE")
                            val knobRegistration = onKnobActivate

                            val isTargetsMode = scrollMode.value == ScrollMode.TARGETS
                            val knobScope = this
                            val targetScope = remember(
                                target,
                                zoomScale,
                                idx,
                                isTargetsMode,
                                allocatedIndex,
                                currentIndex,
                                actions,
                                knobScope,
                            ) {
                                object : HyperTextTargetScope<T> {
                                    override val target: HyperTextTarget<T> = target
                                    override val zoomScale: Float = zoomScale
                                    override val visibleIndex: Int = idx + 1
                                    override val isTargetsModeActive: Boolean = isTargetsMode
                                    override val isFocused: Boolean = isTargetsMode && (allocatedIndex == currentIndex)
                                    override val actions: HyperTextExplorerActions<T> = actions
                                    override val knobScope = knobScope
                                    override val allocatedIndex: Int = allocatedIndex
                                    override val currentIndex: Int = currentIndex
                                    override fun activate() {
                                        actions.openTargetSidePane(target)
                                    }
                                }
                            }

                            CanvasPlacedOverlay(
                                xDp = target.xDp,
                                yDp = target.yDp,
                                widthDp = target.widthDp,
                                heightDp = target.heightDp,
                                zoomScale = zoomScale,
                                anchor = target.anchor,
                                scalePolicy = target.scalePolicy,
                                autoClick = if (placed.autoClick) {
                                    { targetScope.activate() }
                                } else {
                                    null
                                },
                            ) {
                                placed.content.invoke(targetScope)
                            }
                        }
                    }
                }
            }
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
        supportsFiltering: Boolean,
        hasActiveFilter: Boolean,
        requestUiModeScroll: (ScrollMode) -> Unit,
        requestOpenFilter: () -> Unit,
        requestZoomPercentSlider: () -> Unit,
        requestZoomFitWidth: () -> Unit,
        requestZoomFitHeight: () -> Unit,
        requestZoomFitAll: () -> Unit,
    ) {
        val menuScope = rememberCoroutineScope()
        val isToolbarActive = scrollMode == ScrollMode.SELECT
        Row(
            modifier = Modifier
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.width(IntrinsicSize.Min)) {
                val measurements = ThemeWrapper.ThemeHandle.current.smallItem
                val colors = ThemeWrapper.ThemeHandle.current.colors
                val isCompact = LocalDisplayMetrics.current.layoutClass == DisplayLayoutClass.COMPACT
                val scrollUpDownLabel = if (isCompact) "\uD83E\uDC59" else "\uD83D\uDCDC\uD83E\uDC59"
                val scrollLeftRightLabel = if (isCompact) "\uD83E\uDC58" else "\uD83D\uDCDC\uD83E\uDC58"
                val pillHPad = if (isCompact) 2.dp else 3.dp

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
                            scrollUpDownLabel,
                            fontSize = measurements.fontSize,
                            modifier = Modifier
                                .clickable { requestUiModeScroll(ScrollMode.SCROLL_UP_DOWN) }
                                .padding(horizontal = pillHPad),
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
                            scrollLeftRightLabel,
                            fontSize = measurements.fontSize,
                            modifier = Modifier
                                .clickable { requestUiModeScroll(ScrollMode.SCROLL_LEFT_RIGHT) }
                                .padding(horizontal = pillHPad),
                        )
                    }

                    Box(
                        Modifier.background(
                            color = if (scrollMode == ScrollMode.TARGETS) {
                                colors.selectedColor
                            } else {
                                colors.textMenuColorAccent
                            },
                            shape = RoundedCornerShape(50),
                        )
                    ) {
                        // Targets selection mode (dartboard U+1F3AF)
                        Text(
                            "\uD83C\uDFAF",
                            fontSize = measurements.fontSize,
                            modifier = Modifier
                                .clickable { requestUiModeScroll(ScrollMode.TARGETS) }
                                .padding(horizontal = pillHPad),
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
                        // Toolbar / Select mode (mouse U+1F5B0, consistent with PdfViewerScreen)
                        Text(
                            "\uD83D\uDDB0",
                            fontSize = measurements.fontSize,
                            modifier = Modifier
                                .clickable { requestUiModeScroll(ScrollMode.SELECT) }
                                .padding(horizontal = if (isCompact) 3.dp else 5.dp),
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
                        isSelected = isToolbarActive && currentIndex == allocatedIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            modalMenuService.showModalMenu(
                                dimensions = ModalMenuService.PixelDoubledModalMenuDimensions(
                                    menuTopLeft = IntOffset(320, 50),
                                    menuWidth = 220,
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
                                        ModalMenu.ModalMenuItem(
                                            title = "\uD83C\uDFAF Targets",
                                            onClicked = {
                                                menuScope.launch {
                                                    modalMenuService.closeModalMenu()
                                                    requestUiModeScroll(ScrollMode.TARGETS)
                                                }
                                            },
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                }

                if (supportsFiltering) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            boxModifier = Modifier,
                            label = if (hasActiveFilter) "\uD83C\uDFF7*" else "\uD83C\uDFF7",
                            isSmallSize = true,
                            chipOrientation = ItemChipOrientation.N,
                            isSelected = isToolbarActive && currentIndex == allocatedIndex,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                requestOpenFilter()
                            },
                        )
                    }
                }

                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier,
                        label = "⏻",
                        isSmallSize = true,
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = isToolbarActive && currentIndex == allocatedIndex,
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
                        isSelected = isToolbarActive && currentIndex == allocatedIndex,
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
                        isSelected = isToolbarActive && currentIndex == allocatedIndex,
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
                        isSelected = isToolbarActive && currentIndex == allocatedIndex,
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
                        isSelected = isToolbarActive && currentIndex == allocatedIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            requestZoomFitAll()
                        },
                    )
                }
            }
        }
    }
}
