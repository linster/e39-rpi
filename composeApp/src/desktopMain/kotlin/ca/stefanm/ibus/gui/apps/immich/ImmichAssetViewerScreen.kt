package ca.stefanm.ibus.gui.apps.immich

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.ImmichScreenDocPartition
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.immich.ImmichAssetSummary
import ca.stefanm.ibus.lib.immich.ImmichThumbnailCache
import ca.stefanm.ibus.lib.immich.ImmichThumbnailSize
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

data class ImmichAssetViewerParams(
    val assets: List<ImmichAssetSummary>,
    val initialIndex: Int = 0,
    val sourceTitle: String = "Immich",
)

/**
 * Full-screen knob-driven photo viewer for Immich assets opened from [ImmichPhotoGridScreen].
 *
 * Shows a cached thumbnail immediately while loading the higher-resolution preview, prefetches
 * adjacent assets, and provides Prev / Next / Info / Back controls plus BMBT Menu exit.
 */
@ScreenDoc(
    screenName = "ImmichAssetViewerScreen",
    description = "Full-screen knob-controlled Immich photo viewer with Prev/Next paging and EXIF/metadata side pane",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("immichAssetInfo")
@ImmichScreenDocPartition
@AutoDiscover
class ImmichAssetViewerScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val thumbnailCache: ImmichThumbnailCache,
    private val bottomBarController: BottomBarController,
    private val modalMenuService: ModalMenuService,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerService: KnobListenerService,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ImmichAssetViewerScreen"

        fun open(
            navigationNodeTraverser: NavigationNodeTraverser,
            assets: List<ImmichAssetSummary>,
            initialIndex: Int,
            sourceTitle: String = "Immich",
        ) {
            if (assets.isEmpty()) return
            navigationNodeTraverser.navigateToNodeWithParameters(
                ImmichAssetViewerScreen::class.java,
                ImmichAssetViewerParams(
                    assets = assets,
                    initialIndex = initialIndex.coerceIn(0, assets.lastIndex),
                    sourceTitle = sourceTitle,
                ),
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ImmichAssetViewerScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = content@{ incomingResult ->
        val params = incomingResult?.requestParameters as? ImmichAssetViewerParams
        if (params == null || params.assets.isEmpty()) {
            LaunchedEffect(Unit) { navigationNodeTraverser.goBack() }
            return@content
        }

        bottomBarController.HideBottomPanelWhileInComposition()

        var currentIndex by remember(params) {
            mutableIntStateOf(params.initialIndex.coerceIn(0, params.assets.lastIndex))
        }
        val asset = params.assets[currentIndex]

        var displayBitmap by remember(asset.id) {
            mutableStateOf<ImageBitmap?>(
                thumbnailCache.getCached(asset.id, ImmichThumbnailSize.PREVIEW)
                    ?: thumbnailCache.getCached(asset.id, ImmichThumbnailSize.THUMBNAIL)
            )
        }
        var loadingPreview by remember(asset.id) { mutableStateOf(displayBitmap == null) }

        LaunchedEffect(asset.id) {
            val preview = thumbnailCache.getOrLoad(asset.id, ImmichThumbnailSize.PREVIEW)
            if (preview != null) {
                displayBitmap = preview
            } else if (displayBitmap == null) {
                displayBitmap = thumbnailCache.getOrLoad(asset.id, ImmichThumbnailSize.THUMBNAIL)
            }
            loadingPreview = false

            // Prefetch next & previous previews in background for instant paging.
            params.assets.getOrNull(currentIndex + 1)?.let { next ->
                launch { thumbnailCache.getOrLoad(next.id, ImmichThumbnailSize.PREVIEW) }
            }
            params.assets.getOrNull(currentIndex - 1)?.let { prev ->
                launch { thumbnailCache.getOrLoad(prev.id, ImmichThumbnailSize.PREVIEW) }
            }
        }

        // BMBT Menu button returns cleanly to the grid.
        LaunchedEffect(Unit) {
            knobListenerService.knobTurnEvents(filterEvents = false).collect { event ->
                if (event is InputEvent.BMBTMenuPressed && modalMenuService.sidePaneOverlay.value.ui == null) {
                    navigationNodeTraverser.goBack()
                }
            }
        }

        @ScreenDoc.SubScreen(
            screenName = "immichAssetInfo",
            paneDescription = "Photo details side pane showing filename, date, dimensions, location, and asset ID",
        )
        fun openInfoSidePane() {
            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Photo Info",
                    tag = "$TAG:Info",
                    onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                    text = {
                        InfoLabel(asset.originalFileName, FontWeight.Bold)
                        InfoLabel("Type: ${asset.type.name}" + (asset.duration?.let { " · $it" }.orEmpty()))
                        asset.displayDate?.let { InfoLabel("Date: $it") }
                        if (asset.width != null && asset.height != null) {
                            InfoLabel("Size: ${asset.width} × ${asset.height}")
                        }
                        asset.locationLabel?.let { InfoLabel("Location: $it") }
                        if (asset.isFavorite) {
                            InfoLabel("Favorite: ★ Yes")
                        }
                        InfoLabel("ID: ${asset.id}")
                    },
                    buttons = emptyList(),
                )
            }
        }

        val theme = ThemeWrapper.ThemeHandle.current
        val hasPrev = currentIndex > 0
        val hasNext = currentIndex < params.assets.lastIndex

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            val compact = maxWidth < 360.dp

            // 1. Main full-bleed image
            val img = displayBitmap
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = asset.originalFileName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (loadingPreview) "Loading preview..." else "Preview unavailable",
                        color = theme.colors.textMenuColorAccent,
                        fontSize = theme.bigItem.fontSize,
                    )
                }
            }

            // 2. Compact translucent top info strip
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color(0x99000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${params.sourceTitle} · ${currentIndex + 1}/${params.assets.size}",
                    color = Color.White,
                    fontSize = theme.smallItem.fontSize,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.padding(horizontal = 4.dp))
                val rightLabel = buildList {
                    if (!compact) add(asset.originalFileName)
                    asset.displayDate?.let { add(it) }
                }.joinToString(" · ").ifEmpty { asset.originalFileName }
                Text(
                    text = rightLabel,
                    color = theme.colors.textMenuColorAccent,
                    fontSize = theme.smallItem.fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 3. Bottom 100%-knob-driven control bar
            key(hasPrev, hasNext) {
                val knobState = setupListener(
                    knobListenerService = MenuWindowKnobListener.current,
                    logger = logger,
                    tag = TAG,
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                theme.centerGradientWithEdgeHighlight.backgroundGradientColorList
                            )
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasPrev) {
                        KnobObserverBuilder(knobState) { allocatedIndex, cur ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Prev",
                                isSmallSize = true,
                                isSelected = allocatedIndex == cur,
                                chipOrientation = ItemChipOrientation.W,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    currentIndex = (currentIndex - 1).coerceAtLeast(0)
                                },
                            )
                        }
                    }
                    if (hasNext) {
                        KnobObserverBuilder(knobState) { allocatedIndex, cur ->
                            MenuItem(
                                boxModifier = Modifier.weight(1f),
                                label = "Next",
                                isSmallSize = true,
                                isSelected = allocatedIndex == cur,
                                chipOrientation = ItemChipOrientation.W,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                    currentIndex = (currentIndex + 1).coerceAtMost(params.assets.lastIndex)
                                },
                            )
                        }
                    }
                    KnobObserverBuilder(knobState) { allocatedIndex, cur ->
                        MenuItem(
                            boxModifier = Modifier.weight(1f),
                            label = "Info",
                            isSmallSize = true,
                            isSelected = allocatedIndex == cur,
                            chipOrientation = ItemChipOrientation.W,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                openInfoSidePane()
                            },
                        )
                    }
                    KnobObserverBuilder(knobState) { allocatedIndex, cur ->
                        MenuItem(
                            boxModifier = Modifier.weight(1f),
                            label = "Back",
                            isSmallSize = true,
                            isSelected = allocatedIndex == cur,
                            chipOrientation = ItemChipOrientation.W,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                navigationNodeTraverser.goBack()
                            },
                        )
                    }
                }
            }
        }
    }
}
