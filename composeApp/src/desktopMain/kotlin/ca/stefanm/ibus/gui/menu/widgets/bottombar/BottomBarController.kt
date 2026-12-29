package ca.stefanm.ibus.gui.menu.widgets.bottombar

import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipRegistry
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipStrip
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipLayoutPolicy
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@ApplicationScope
class BottomBarController @Inject constructor(
    private val bottomBarClock: BottomBarClock,
    private val statusChipRegistry: BottomBarStatusChipRegistry,
    private val logger: Logger,
) {

    private val bottomBarIsShowing = MutableStateFlow(true)
    val isShowing: StateFlow<Boolean> = bottomBarIsShowing.asStateFlow()

    var bottomBarViewState = MutableStateFlow<BottomBarViewState>(BottomBarViewState.DateTime)

    sealed interface BottomBarViewState {
        object DateTime : BottomBarViewState
        data class SlideShow(val slideShowInfo: Flow<SlideShowInfo>) : BottomBarViewState {
            data class SlideShowInfo(
                val currentFileName: String,
                val currentFileNumber: Int,
                val totalFiles: Int,
                val autoAdvanceRunning: Boolean
            )
        }
        data class MapPoiSelection(val mapPoiSelectionInfo: Flow<PoiSelectionInfo>) : BottomBarViewState {
            data class PoiSelectionInfo(
                /** What's the current index of the item selected? */
                val currentIndex: Int,
                /** Name of the currently highlighted item */
                val currentItemName: String,
                /** How many results are visible? */
                val totalIndices: Int,
                /** How many items were returned from the nearby search and could be scrollable if zoomed out far enough? */
                val resultCount: Int,
            )
        }
        /** Arbitrary single-line center status text (e.g. HyperText Explorer target selection `i/N of Total`). */
        data class CustomStatus(val statusText: Flow<String>) : BottomBarViewState
    }

    companion object {
        const val TAG = "BottomBarController"
    }

    @Composable
    fun HideBottomPanelWhileInComposition() {
        DisposableEffect(Unit) {
            bottomBarIsShowing.value = false
            logger.d(TAG, "HideBottomPanelWhileInComposition entered")
            onDispose {
                bottomBarIsShowing.value = true
                logger.d(TAG, "HideBottomPanelWhileInComposition exited")
            }
        }
    }

    @Composable
    fun BottomPanelView() {
        val showing by bottomBarIsShowing.collectAsState()
        if (showing) {
            LaunchedEffect(bottomBarClock) {
                bottomBarClock.updateValues()
            }
            val state by bottomBarViewState.collectAsState()
            val activeChips by statusChipRegistry.activeChips.collectAsState()
            val layoutClass = LocalDisplayMetrics.current.layoutClass
            val chipLayout = StatusChipLayoutPolicy.selectVisibleChips(
                chips = activeChips,
                layoutClass = layoutClass,
                hasCenterContent = state != BottomBarViewState.DateTime,
            )
            val date by bottomBarClock.dateFlow.collectAsState()
            val time by bottomBarClock.timeFlow.collectAsState()

            BmwFullScreenBottomBar(
                date = date,
                time = time,
                showDate = !chipLayout.compactDateHidden,
                statusChips = {
                    BottomBarStatusChipStrip(
                        chips = chipLayout.visibleChips,
                        layoutClass = layoutClass,
                    )
                },
            ) {
                when (val current = state) {
                    BottomBarViewState.DateTime -> {}
                    is BottomBarViewState.SlideShow -> {
                        val slideShowInfo by current.slideShowInfo.collectAsState(
                            BottomBarViewState.SlideShow.SlideShowInfo("", 0, 0, false)
                        )
                        Text(
                            text = "Slideshow Running ${slideShowInfo.let {
                                "${it.currentFileName.takeLast(20)} : (${it.currentFileNumber}/${it.totalFiles})"
                            }} Auto: ${if (slideShowInfo.autoAdvanceRunning) " ⏵ " else " ⏸ "}",
                            fontSize = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontSize,
                            fontWeight = FontWeight.Bold,
                            color = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    is BottomBarViewState.MapPoiSelection -> {
                        val mapPoiInfo by current.mapPoiSelectionInfo.collectAsState(
                            BottomBarViewState.MapPoiSelection.PoiSelectionInfo(0, "None", 0, 0)
                        )
                        logger.d(TAG, "MapPoiSelection: $mapPoiInfo")
                        val text = "${mapPoiInfo.currentItemName.take(15)} , ${mapPoiInfo.totalIndices} visible of ${mapPoiInfo.resultCount}"

                        Text(
                            text = text,
                            fontSize = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontSize,
                            fontWeight = FontWeight.Bold,
                            color = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    is BottomBarViewState.CustomStatus -> {
                        val statusText by current.statusText.collectAsState("")
                        Text(
                            text = statusText,
                            fontSize = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontSize,
                            fontWeight = FontWeight.Bold,
                            color = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.fontColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
