package ca.stefanm.ibus.gui.menu.widgets.screenMenu

import androidx.annotation.FloatRange
import androidx.compose.foundation.ScrollbarAdapter
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.PersistedKnobStateHandle
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import kotlin.math.abs



object SmoothScroll {
//https://medium.com/@david.debre/my-experience-with-subcomposelayout-71406b079305
//https://medium.com/@olivervicente/subcomposition-in-jetpack-compose-how-to-use-measurement-phase-data-in-other-children-3965d700af8b

    interface SmoothScrollContext {
        fun knobListenerService(): KnobListenerService
        fun tag() : String?
        fun logger() : Logger
        fun navigationNodeTraverser(): NavigationNodeTraverser
    }

    @Composable
    fun MenuWindowSmoothScrollContext(
        tag : String? = null
    ) : SmoothScrollContext {
        val knobListenerServiceMain = MenuWindow.MenuWindowKnobListener.current
        val logger = MenuWindow.MenuWindowLogger.current
        val navigationNodeTraverser = MenuWindow.MenuWindowNavigationNodeTraverser.current
        
        return object : SmoothScrollContext {
            override fun knobListenerService() = knobListenerServiceMain
            override fun tag() = tag
            override fun logger() = logger
            override fun navigationNodeTraverser() = navigationNodeTraverser
        }
    }

    @Composable
    fun SmoothScrollContext.SmoothScroll(
        modifier: Modifier,
        prependGoBackEntry : Boolean = false,
        tag : String? = null,
        persistedState: PersistedKnobStateHandle? = null,
        items : List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>
    ) {
        SmoothScroll(
            modifier = modifier,
            knobListenerService = knobListenerService(),
            tag = tag ?: tag(),
            logger = logger(),
            prependGoBackEntry = prependGoBackEntry,
            navigationNodeTraverser = navigationNodeTraverser(),
            persistedState = persistedState,
            items = items
        )
    }

    /// Don't use this if you have Toolbar and a smooth scroll, pass in the knobState used for both parts
    /// so that knob input isn't duplicated.
    @Composable
    fun SmoothScroll(
        modifier: Modifier,
        knobListenerService: KnobListenerService,
        tag : String? = null,
        logger: Logger,
        prependGoBackEntry : Boolean = false,
        navigationNodeTraverser: NavigationNodeTraverser? = null,
        persistedState: PersistedKnobStateHandle? = null,
        items : List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>
    ) {
        val knobState = if (persistedState != null) {
            KnobObserverBuilderState.setupPersistedListener(
                handle = persistedState,
                knobListenerService = knobListenerService,
                logger = logger,
                tag = "${(tag ?: "")} SmoothScroll",
            )
        } else {
            KnobObserverBuilderState.setupListener(
                knobListenerService = knobListenerService,
                logger = logger,
                tag = "${(tag ?: "")} SmoothScroll",
            )
        }
        SmoothScroll(
            modifier = modifier,
            knobState = knobState,
            tag = tag,
            logger = logger,
            prependGoBackEntry = prependGoBackEntry,
            navigationNodeTraverser = navigationNodeTraverser,
            items = items
        )
    }

    /**
     *
     *  Note about using this below horizontal toolbars where the toolbar contents are not fixed:
     *
     *  If you are placing this below a horizontal toolbar that has a lot of entries
     *  that are being added, the scrolling may end up being broken. It's because the
     *  call to `knobState.getMaxAllocatedIndex()` does not observe the getmaxAllocatedIndex()
     *  as a flow when building up the SmoothScroll.
     *
     *  What you need to do is to have a derivedStateOf the number of entries in the toolbar,
     *  and put a Key around this smooth scroll.
     *
     *  val toolbarEntires : SnapshotStateList<...> = ...
     *  val toolbarItemCount = derivedStateof { toolbarEntries.value.size }
     *
     *  Toolbar(... , entries = toolbarEntries.value)
     *  key (toolbarItemCount.value) {
     *    SmoothScroll.SmoothScroll( ...)
     *   }
     */
    @Composable
    fun SmoothScroll(
        modifier: Modifier,
        knobState: KnobObserverBuilderState,
        tag : String? = null,
        logger: Logger,
        prependGoBackEntry : Boolean = false,
        navigationNodeTraverser: NavigationNodeTraverser? = null,
        items : List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>
    ) {

        if (items.isEmpty()) {
            return
        }

        val persistedHandle = knobState.persistedHandle
        val initialScrollPx = if (persistedHandle != null && knobState.isReadyToRestore) {
            persistedHandle.snapshot.scrollOffsetPx.coerceAtLeast(0)
        } else {
            0
        }
        val scrollState = rememberScrollState(initialScrollPx)
        // Per row (by its index in the list): where it's laid out. Kept across
        // recompositions: a row's LaunchedEffect may outlive the composition
        // it started in.
        val childIndexToPixelsFromTop = remember { mutableMapOf<Int, Int>() }
        val childIndexToHeight = remember { mutableMapOf<Int, Int>() }
        val childIndexToPage = remember { mutableMapOf<Int, Int>() }
        val viewportHeightPxRef = remember { intArrayOf(0) }
        val previousPage = remember { intArrayOf(if (persistedHandle != null && knobState.isReadyToRestore) -1 else 0) }

        if (persistedHandle != null && knobState.isReadyToRestore) {
            LaunchedEffect(scrollState, persistedHandle, knobState) {
                snapshotFlow { scrollState.value }.collect { offset ->
                    if (!knobState.hasPendingRestore) {
                        persistedHandle.updateScrollOffset(offset)
                    }
                }
            }
        }

        BoxWithConstraints() {
            val viewPortHeight = maxHeight
            //TODO the viewPortHeight might be the whole pane in the paneManager, not the
            //TODO height the incoming modifier actually made it.... (it's breaking pagination on items right on a page)
            //TODO test this by making the toolbar tester have 9 instead of 10 buttons, and see if the maxHeight changes.
            //logger.d("WAT SMOOTH", "viewPortHeight: ${viewPortHeight}")
            // TODO with 10: DEBUG : WAT SMOOTH / viewPortHeight: 220.0.dp
            // TODO with 9 (no wrap): DEBUG : WAT SMOOTH / viewPortHeight: 261.0.dp
            SubcomposeLayout(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .verticalScroll(
                        state = scrollState,
                        enabled = true
                    )
                    .then(modifier)
            ) { constraints ->
                //https://medium.com/@olivervicente/subcomposition-in-jetpack-compose-how-to-use-measurement-phase-data-in-other-children-3965d700af8b
                val measurables = items.let {
                    if (prependGoBackEntry) {
                        listOf<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>(
                            { allocatedIndex, currentIndex ->
                                MenuItem(
                                    label = "Go Back",
                                    chipOrientation = ItemChipOrientation.W,
                                    isSelected = allocatedIndex == currentIndex,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        navigationNodeTraverser?.goBack()
                                    }
                                )
                            }
                        ) + it
                    } else {
                        it
                    }
                }.flatMapIndexed { index, item ->
                    // A row keeps its slot (and with it its knob ID and click
                    // handler) however often this is measured. The slot used to
                    // be index + knobState.getMaxAllocatedIndex(), read at every
                    // measure: after the first layout that maximum includes the
                    // rows, so a later measure (a notification, a changed label)
                    // gave every row a new slot, a reused one of another row
                    // among them: no item highlighted, or a press doing another
                    // row's action. Rows are told apart by their index here, not
                    // by knob ID (a toolbar above may have taken the first IDs).
                    subcompose(slotId = index) {
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            item(allocatedIndex, currentIndex)
                            LaunchedEffect(allocatedIndex, currentIndex) {

                                if (allocatedIndex == currentIndex) {
                                    val targetPage = childIndexToPage[index]
                                    val itemTop = childIndexToPixelsFromTop[index]
                                    val itemHeight = childIndexToHeight[index] ?: 0
                                    val vpHeight = viewportHeightPxRef[0]
                                    if (targetPage != null && itemTop != null) {
                                        if (previousPage[0] == -1) {
                                            // First sync after restoring persisted state: keep the exact
                                            // restored scroll offset if the selected item is already visible,
                                            // otherwise jump cleanly to its page.
                                            val isVisible = vpHeight > 0 &&
                                                itemTop >= scrollState.value &&
                                                (itemTop + itemHeight) <= (scrollState.value + vpHeight)
                                            if (!isVisible) {
                                                val pageStart = childIndexToPixelsFromTop[
                                                    childIndexToPage
                                                        .filterValues { it == targetPage }
                                                        .keys
                                                        .min()
                                                ] ?: itemTop
                                                scrollState.scrollTo(pageStart)
                                            }
                                            previousPage[0] = targetPage
                                        } else if (
                                            targetPage != previousPage[0] ||
                                            (vpHeight > 0 && (itemTop < scrollState.value || (itemTop + itemHeight) > (scrollState.value + vpHeight)))
                                        ) {
                                            //Scroll to the page the item is on (its first item).
                                            scrollState.scrollTo(
                                                childIndexToPixelsFromTop[
                                                    childIndexToPage
                                                        .filterValues { it == targetPage }
                                                        .keys
                                                        .min()
                                                ] ?: itemTop
                                            )
                                            //Update the page we were on before
                                            previousPage[0] = targetPage
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                val placeables = measurables.map {
                    it.measure(constraints)
                }

                val layoutWidth = placeables.maxOf { it.width }
                val layoutHeight = placeables.sumOf { it.height }
                val viewPortHeightPx = viewPortHeight.roundToPx()
                viewportHeightPxRef[0] = viewPortHeightPx

                layout(width = layoutWidth, height = layoutHeight) {
                    var y = 0
                    placeables.forEachIndexed { index, item ->
                        item.placeRelative(x = 0, y = y)
                        childIndexToPixelsFromTop[index] = y
                        childIndexToHeight[index] = item.height
                        childIndexToPage[index] = if (y == 0 || viewPortHeightPx == 0) {
                            0
                        } else {
                            var intermediatePage = y.floorDiv(viewPortHeightPx)

                            // If < 25% of the item is visible, put it on the next page
                            if (abs((y).rem(viewPortHeightPx) - viewPortHeightPx) < (item.height * 0.75)) {
                                intermediatePage += 1
                            }

                            intermediatePage
                        }
                        y += item.height
                    }
                }
            }
            VerticalScrollbar(
                modifier = Modifier
                    .fillMaxHeight()
                    .align(Alignment.TopEnd)
                ,
                adapter = ScrollbarAdapter(scrollState),
                style = ScrollbarStyle(
                    minimalHeight = 8.dp,
                    thickness = 8.dp,
                    shape = RoundedCornerShape(4.dp),
                    hoverDurationMillis = 300,
                    unhoverColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent,
                    hoverColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent
                )
            )
        }
    }

    @Composable
    fun GridScroll(
        modifier: Modifier,
        //TODO make a version of this where you can pass in a knob state
        knobListenerService: KnobListenerService,
        tag : String? = null,
        logger: Logger,
        prependGoBackEntry : Boolean = false,
        goBackEntryProvider : @Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit = @Composable { _, _ -> },
        navigationNodeTraverser: NavigationNodeTraverser? = null,

        /** How tall should each row be as a fraction of viewport height?
         * Because the screen is small, we're not going to be fancy with having a responsive layout.
         * (For example, a 2-wide grid centered in the middle of the layout)
         * For example, 0.85 means that each row should be as high as 85% of the viewport height.
         * For having multiple
         */
        @FloatRange(0.0, 1.0)
        rowHeightFraction : Float,

        /** What's the aspect ratio each item should try to achieve?
         * 1.0F means square.
         */
        desiredItemAspectRatio : Float,

        items : List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>
    ) {

        val knobState = KnobObserverBuilderState.setupListener(
            knobListenerService = knobListenerService,
            logger,
            "${(tag ?: "")} SmoothGrid Scroll"
        )

        GridScroll(
            modifier = modifier,
            knobState = knobState,
            tag = tag,
            logger = logger,
            prependGoBackEntry = prependGoBackEntry,
            goBackEntryProvider = goBackEntryProvider,
            navigationNodeTraverser = navigationNodeTraverser,
            rowHeightFraction = rowHeightFraction,
            desiredItemAspectRatio = desiredItemAspectRatio,
            items = items
        )
    }


    @Composable
    fun GridScroll(
        modifier: Modifier,
        knobState: KnobObserverBuilderState,
        tag : String? = null,
        logger: Logger,
        prependGoBackEntry : Boolean = false,
        goBackEntryProvider : @Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit = @Composable { _, _ -> },
        navigationNodeTraverser: NavigationNodeTraverser? = null,

        /** How tall should each row be as a fraction of viewport height?
         * Because the screen is small, we're not going to be fancy with having a responsive layout.
         * (For example, a 2-wide grid centered in the middle of the layout)
         * For example, 0.85 means that each row should be as high as 85% of the viewport height.
         * For having multiple
         */
        @FloatRange(0.0, 1.0)
        rowHeightFraction : Float,

        /** What's the aspect ratio each item should try to achieve?
         * 1.0F means square.
         */
        desiredItemAspectRatio : Float,

        items : List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>
    ) {

        if (items.isEmpty()) {
            return
        }



        val scrollState = rememberScrollState(0)

        val childIndexToPixelsFromTop = mutableMapOf<Int, Int>()

        val childIndexToPage = mutableMapOf<Int, Int>()
        var previousPage = 0

        BoxWithConstraints {
            val viewPortHeight = maxHeight
            val viewPortWidth = maxWidth

            SubcomposeLayout(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .verticalScroll(
                        state = scrollState,
                        enabled = true
                    )
                    .then(modifier)
            ) { constraints ->

                val measurables = items.let {
                    if (prependGoBackEntry) {
                        listOf<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>(
                            { allocatedIndex, currentIndex ->
                                goBackEntryProvider(allocatedIndex, currentIndex)
                            }
                        ) + it
                    } else {
                        it
                    }
                }.flatMapIndexed { index, item ->
                    subcompose(slotId = index) {
                        //TODO maybe we want to put the height and aspect ratios as a modifier on a Box
                        //TODO surrounding this?
                        Box(
                            Modifier
                                .height((viewPortHeight.value * rowHeightFraction).dp)
                                .aspectRatio(desiredItemAspectRatio, true)
                        ) {
                            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                                item(allocatedIndex, currentIndex)
                                LaunchedEffect(allocatedIndex, currentIndex) {
                                    //TODO Same thing here this is broken when there's a toolbar before the grid, but
                                    //TODO its less noticable because there's more per page on the grid.
                                    if (allocatedIndex == currentIndex) {
                                        if (
                                            childIndexToPage[currentIndex] != previousPage /* We've moved a page */
                                            && childIndexToPixelsFromTop.containsKey(currentIndex)
                                        ) {
                                            childIndexToPixelsFromTop[currentIndex]?.let {
                                                //Scrolls to the item that happens to be on the next page
                                                //scrollState.scrollTo(it)
                                                //What we actually want is to scroll to the page.
                                                scrollState.scrollTo(
                                                    childIndexToPixelsFromTop[
                                                        childIndexToPage
                                                            .filterValues { it == childIndexToPage[currentIndex] ?: 0 }
                                                            .keys
                                                            .min()
                                                    ] ?: 0
                                                )
                                            }
                                            //Update the page we were on before
                                            previousPage = childIndexToPage[currentIndex] ?: -1
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                //Now I think we can measure each measurable.
                //I placed them in a Box so that the constraints can be applied to their size.
                val placeables = measurables.map {
                    it.measure(constraints)
                }

                val placeablesByRow : MutableList<MutableList<Placeable>> = mutableListOf()
                placeablesByRow.add(mutableListOf())
                var rowIndex = 0

                val viewPortWidthPx = viewPortWidth.roundToPx()
                val viewPortHeightPx = viewPortHeight.roundToPx()

                val placablesCopy = placeables.toMutableList()
                while (placablesCopy.isNotEmpty()) {
                    val candidate = placablesCopy.removeFirst()

                    if (placeablesByRow[rowIndex].sumOf { it.width } + candidate.width <= viewPortWidthPx) {
                        //Place the candidate in this row
                    } else {
                        //Place the candidate in the next row
                        rowIndex += 1
                    }

                    if (placeablesByRow.indices.last < rowIndex) {
                        placeablesByRow.add(mutableListOf())
                    }
                    placeablesByRow[rowIndex].add(candidate)
                }

                val layoutHeight = placeablesByRow.sumOf { row ->
                    row.maxOf { sq -> sq.height }
                }

                layout(width = viewPortWidthPx, height = layoutHeight) {

                    var x = 0
                    var y = 0

                    var slotId = 0 //TODO look at the toolbar case.
                    placeablesByRow.forEachIndexed { rowIndex, row ->
                        var rowHeight = 0
                        row.forEachIndexed { itemIndex, item ->
                            item.placeRelative(x = x, y = y)

                            childIndexToPixelsFromTop[slotId] = y
                            childIndexToPage[slotId] = if (y == 0 || viewPortHeightPx == 0) {
                                0
                            } else {
                                var intermediatePage = y.floorDiv(viewPortHeightPx)
                                if (abs((y).rem(viewPortHeightPx) - viewPortHeightPx) < (item.height * 0.75)) {
                                    intermediatePage += 1
                                }
                                intermediatePage
                            }
                            x += item.width
                            rowHeight = maxOf(rowHeight, item.height)

                            slotId += 1
                        }
                        x = 0
                        y += rowHeight
                    }
                }
            }

            VerticalScrollbar(
                modifier = Modifier
                    .fillMaxHeight()
                    .align(Alignment.TopEnd)
                ,
                adapter = ScrollbarAdapter(scrollState),
                style = ScrollbarStyle(
                    minimalHeight = 8.dp,
                    thickness = 8.dp,
                    shape = RoundedCornerShape(4.dp),
                    hoverDurationMillis = 300,
                    unhoverColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent,
                    hoverColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent
                )
            )

        }
    }

    /**
     * A scrollable grid with explicit [columnWeights] per row (e.g. a narrow
     * first column followed by 7 equal day columns). Each row is
     * [rowHeightFraction] of the viewport height, and turning the knob onto an
     * off-screen row scrolls it into view. Safe to place below a toolbar
     * sharing the same [knobState].
     */
    @Composable
    fun GridScroll(
        modifier: Modifier = Modifier,
        knobState: KnobObserverBuilderState,
        tag: String? = null,
        logger: Logger,
        @FloatRange(0.0, 1.0)
        rowHeightFraction: Float,
        columnWeights: List<Float>,
        items: List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>,
    ) {
        if (items.isEmpty() || columnWeights.isEmpty()) {
            return
        }

        val scrollState = rememberScrollState(0)
        val childIndexToPixelsFromTop = remember { mutableMapOf<Int, Int>() }
        val childIndexToHeight = remember { mutableMapOf<Int, Int>() }

        val scrollbarWidth = 7.dp
        val scrollbarGap = 2.dp

        BoxWithConstraints(modifier = modifier) {
            val viewPortHeight = maxHeight
            val gridWidth = (maxWidth - scrollbarWidth - scrollbarGap).coerceAtLeast(1.dp)
            val rowHeight = (viewPortHeight.value * rowHeightFraction).dp
            val totalWeight = columnWeights.sum()
            val colCount = columnWeights.size

            SubcomposeLayout(
                modifier = Modifier
                    .padding(end = scrollbarWidth + scrollbarGap)
                    .verticalScroll(state = scrollState, enabled = true)
            ) { constraints ->
                val measurables = items.flatMapIndexed { index, item ->
                    val col = index % colCount
                    val cellWidth = (gridWidth.value * (columnWeights[col] / totalWeight)).dp
                    subcompose(slotId = index) {
                        Box(Modifier.width(cellWidth).height(rowHeight)) {
                            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                                item(allocatedIndex, currentIndex)
                                LaunchedEffect(allocatedIndex, currentIndex) {
                                    if (allocatedIndex == currentIndex && scrollState.viewportSize > 0) {
                                        val top = childIndexToPixelsFromTop[index] ?: return@LaunchedEffect
                                        val height = childIndexToHeight[index] ?: return@LaunchedEffect
                                        val viewTop = scrollState.value
                                        val viewBottom = scrollState.value + scrollState.viewportSize
                                        if (top < viewTop) {
                                            scrollState.scrollTo(top.coerceIn(0, scrollState.maxValue))
                                        } else if (top + height > viewBottom) {
                                            scrollState.scrollTo((top + height - scrollState.viewportSize).coerceIn(0, scrollState.maxValue))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val cellConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val placeables = measurables.map { it.measure(cellConstraints) }
                val rows = placeables.chunked(colCount)
                val layoutHeight = rows.sumOf { row -> row.maxOfOrNull { it.height } ?: 0 }

                layout(width = gridWidth.roundToPx(), height = layoutHeight) {
                    var y = 0
                    var index = 0
                    rows.forEach { row ->
                        var x = 0
                        val rowH = row.maxOfOrNull { it.height } ?: 0
                        row.forEach { placeable ->
                            placeable.placeRelative(x = x, y = y)
                            childIndexToPixelsFromTop[index] = y
                            childIndexToHeight[index] = rowH
                            x += placeable.width
                            index++
                        }
                        y += rowH
                    }
                }
            }

            VerticalScrollbar(
                modifier = Modifier
                    .fillMaxHeight()
                    .align(Alignment.TopEnd),
                adapter = ScrollbarAdapter(scrollState),
                style = ScrollbarStyle(
                    minimalHeight = 8.dp,
                    thickness = scrollbarWidth,
                    shape = RoundedCornerShape(4.dp),
                    hoverDurationMillis = 300,
                    unhoverColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent,
                    hoverColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent,
                )
            )
        }
    }

}