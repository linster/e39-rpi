package ca.stefanm.ibus.gui.apps.gallery.impl

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

object ImageViewerToolbars {

    /** Only used when not in slideshow mode. */
    @Composable
    fun HeaderBar(params: ImageViewerScreen.ImageViewerScreenOpenParameters) {
        val headerText = when (params) {
            is ImageViewerScreen.ImageViewerScreenOpenParameters.SingleBytes -> return
            is ImageViewerScreen.ImageViewerScreenOpenParameters.SingleFile -> params.image.absolutePath.takeLast(30)
            is ImageViewerScreen.ImageViewerScreenOpenParameters.SlideShow -> return
            is ImageViewerScreen.ImageViewerScreenOpenParameters.PagedSequence -> return
        }
        BmwSingleLineHeader(headerText)
    }

    @Composable
    fun SlideShowToolbar(
        knobState: KnobObserverBuilderState,
        params: ImageViewerScreen.ImageViewerScreenOpenParameters.SlideShow,
        onHideOverlay: (() -> Unit)? = null,
    ) {
        Row(
            modifier = Modifier
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground.copy(alpha = 0.88f))
                .fillMaxWidth()
        ) {
            // Keep Forward (➡) first so advancing through a slideshow is a single knob press.
            if (params.hasNext()) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1F, true),
                        label = "➡ ",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            params.onImageNavigateForward(false)
                        }
                    )
                }
            }
            if (params.hasPrev()) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1F, true),
                        label = " ⬅",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            params.onImageNavigateBackward()
                        }
                    )
                }
            }
            val measurements = ThemeWrapper.ThemeHandle.current.smallItem
            MenuItem(
                boxModifier = Modifier.weight(1.5F, true)
                    .padding(
                        top = measurements.chipWidth.dp,
                        bottom = measurements.highlightWidth.dp
                    ),
                label = "Show:",
                chipOrientation = ItemChipOrientation.NONE,
                isSelected = false,
                isSmallSize = true,
                onClicked = {}
            )
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(1.5F, true),
                    label = "End",
                    chipOrientation = ItemChipOrientation.N,
                    isSelected = currentIndex == allocatedIndex,
                    isSmallSize = true,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                        params.onEndSlideshowRequested()
                    }
                )
            }

            if (params.wasStartedWithAutoAdvance) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1.5F, true),
                        label = "Pause",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            params.onPauseAutoAdvanceRequested()
                        }
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1.5F, true),
                        label = "Resume",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            params.onResumeAutoAdvanceRequested()
                        }
                    )
                }
            }

            if (onHideOverlay != null) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1.2F, true),
                        label = "Hide",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onHideOverlay()
                        }
                    )
                }
            }
        }
    }

    @Composable
    fun PagedToolbar(
        knobState: KnobObserverBuilderState,
        hasPrev: Boolean,
        hasNext: Boolean,
        onPrev: () -> Unit,
        onNext: () -> Unit,
        onExit: () -> Unit,
        showInfo: Boolean = false,
        onInfoClicked: (() -> Unit)? = null,
        onHideOverlay: (() -> Unit)? = null,
        onPlayVideo: (() -> Unit)? = null,
    ) {
        Row(
            modifier = Modifier
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground.copy(alpha = 0.88f))
                .fillMaxWidth()
        ) {
            // Keep Forward (➡) first so stepping through photos is a single knob press.
            if (hasNext) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(0.85F, true),
                        label = "➡ ",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onNext()
                        }
                    )
                }
            }
            if (hasPrev) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(0.85F, true),
                        label = " ⬅",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onPrev()
                        }
                    )
                }
            }
            if (onPlayVideo != null) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1.35F, true),
                        label = "▶ Play",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onPlayVideo()
                        }
                    )
                }
            }
            if (onInfoClicked != null) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1.1F, true),
                        label = if (showInfo) "Info*" else "Info",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onInfoClicked()
                        }
                    )
                }
            }
            if (onHideOverlay != null) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1.0F, true),
                        label = "Hide",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onHideOverlay()
                        }
                    )
                }
            }
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(1.2F, true),
                    label = "Close",
                    chipOrientation = ItemChipOrientation.N,
                    isSelected = currentIndex == allocatedIndex,
                    isSmallSize = true,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                        onExit()
                    }
                )
            }
        }
    }

    @Composable
    fun SingleToolbar(
        knobState: KnobObserverBuilderState,
        onExit: () -> Unit,
        showInfo: Boolean = false,
        onToggleInfo: (() -> Unit)? = null,
        onHideOverlay: (() -> Unit)? = null,
    ) {
        Row(
            modifier = Modifier
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground.copy(alpha = 0.88f))
                .fillMaxWidth()
        ) {
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(1F, true),
                    label = "Close",
                    chipOrientation = ItemChipOrientation.N,
                    isSelected = currentIndex == allocatedIndex,
                    isSmallSize = true,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                        onExit()
                    }
                )
            }
            if (onToggleInfo != null) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1F, true),
                        label = if (showInfo) "Info*" else "Info",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onToggleInfo()
                        }
                    )
                }
            }
            if (onHideOverlay != null) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1F, true),
                        label = "Hide",
                        chipOrientation = ItemChipOrientation.N,
                        isSelected = currentIndex == allocatedIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            onHideOverlay()
                        }
                    )
                }
            }
        }
    }

    @Composable
    fun PhotoInfoBar(
        infoText: String,
        modifier: Modifier = Modifier,
    ) {
        val headerFooter = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
            Text(
                text = infoText,
                fontSize = headerFooter.fontSize,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
