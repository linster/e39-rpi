package ca.stefanm.ibus.gui.apps.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.gallery.impl.GalleryPhotoHelper
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import javax.inject.Inject

/**
 * Generic knob-driven thumbnail grid for any [ActionSubject.ImageCollection]
 * (e.g. photo attachments from an email) with 1-click Slideshow playback and
 * paged full-screen [ImageViewerScreen] browsing (#242).
 */
@ScreenDoc(
    screenName = "PhotoCollectionGridScreen",
    description = "Thumbnail grid for viewing an ActionSubject.ImageCollection and launching a slideshow (#242).",
    navigatesTo = [
        ScreenDoc.NavigateTo(ImageViewerScreen::class, linkDescription = "Open Photo in Sequence"),
        ScreenDoc.NavigateTo(AutoSlideshowScreen::class, linkDescription = "Play Slideshow"),
    ],
)
@ScreenDoc.RequiresParameters(
    parameterType = PhotoCollectionGridScreen.Params::class,
    reason = "Needs the ImageCollection to display in the photo grid",
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class PhotoCollectionGridScreen @Inject constructor(
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val actionRouter: ActionRouter,
) : NavigationNode<Nothing> {

    data class Params(val collection: ActionSubject.ImageCollection)

    companion object {
        const val TAG = "PhotoCollectionGridScreen"

        fun open(
            navigationNodeTraverser: NavigationNodeTraverser,
            collection: ActionSubject.ImageCollection,
        ) {
            if (collection.items.isEmpty()) return
            navigationNodeTraverser.navigateToNodeWithParameters(
                PhotoCollectionGridScreen::class.java,
                Params(collection),
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>> = PhotoCollectionGridScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = content@{ incoming ->
        val params = incoming?.requestParameters as? Params
        if (params == null || params.collection.items.isEmpty()) {
            LaunchedEffect(Unit) { navigationNodeTraverser.goBack() }
            return@content
        }
        val collection = params.collection
        val theme = ThemeWrapper.ThemeHandle.current

        // Materialized local files per index (loaded lazily on IO as tiles appear).
        var materialized by remember(collection) { mutableStateOf<Map<Int, File>>(emptyMap()) }
        var focusedIndex by remember(collection) { mutableStateOf<Int?>(null) }

        LaunchedEffect(collection) {
            collection.items.forEachIndexed { idx, item ->
                val file = withContext(Dispatchers.IO) { item.materializeToFile().getOrNull() }
                if (file != null) {
                    materialized = materialized + (idx to file)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.colors.menuBackground),
        ) {
            BmwSingleLineHeader("${collection.title} (${collection.items.size})")

            key(collection, collection.items.size) {
                val knobState = setupListener(
                    knobListenerService = MenuWindowKnobListener.current,
                    logger = logger,
                    tag = TAG,
                )

                // Top toolbar sharing knobState with GridScroll below
                Row(modifier = Modifier.fillMaxWidth()) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            boxModifier = Modifier.weight(1f),
                            label = "Back",
                            chipOrientation = ItemChipOrientation.N,
                            isSmallSize = true,
                            isSelected = allocatedIndex == currentIndex,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                navigationNodeTraverser.goBack()
                            },
                        )
                    }
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            boxModifier = Modifier.weight(1.4f),
                            label = "▶ Slideshow",
                            chipOrientation = ItemChipOrientation.N,
                            isSmallSize = true,
                            isSelected = allocatedIndex == currentIndex,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                actionRouter.launch(collection, ActionVerb.VIEW, ActionRecipient.SLIDESHOW)
                            },
                        )
                    }
                }

                Divider(color = theme.colors.sideMenuBorder, thickness = 1.dp)

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    val columns = when {
                        maxWidth < 340.dp -> 2
                        maxWidth < 550.dp -> 3
                        else -> 4
                    }
                    val rowHeightFraction = when {
                        maxHeight < 220.dp -> 0.55f
                        else -> 0.42f
                    }
                    val toolbarCount = 2

                    val gridItems: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> =
                        collection.items.mapIndexed { idx, item ->
                            { allocatedIndex, currentIndex ->
                                val isSelected = allocatedIndex == currentIndex
                                LaunchedEffect(isSelected, currentIndex) {
                                    if (isSelected) {
                                        focusedIndex = idx
                                    } else if (currentIndex < toolbarCount) {
                                        focusedIndex = null
                                    }
                                }
                                PhotoCollectionTile(
                                    displayName = item.displayName,
                                    file = materialized[idx],
                                    isSelected = isSelected,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        ImageViewerScreen.openForSequence(
                                            navigationNodeTraverser = navigationNodeTraverser,
                                            parameters = ImageViewerScreen.ImageViewerScreenOpenParameters.PagedSequence(
                                                count = collection.items.size,
                                                initialIndex = idx,
                                                sourceTitle = collection.title,
                                                showInfoByDefault = true,
                                                loadImageBitmap = { i ->
                                                    val target = materialized[i]
                                                        ?: withContext(Dispatchers.IO) {
                                                            collection.items[i].materializeToFile().getOrNull()
                                                        }
                                                    target?.let { decodeFileToImageBitmap(it) }
                                                },
                                                metadataAt = { i ->
                                                    val entry = collection.items[i]
                                                    val f = materialized[i]
                                                    val dims = f?.let { GalleryPhotoHelper.readImageDimensions(it) }
                                                    val sizeBytes = entry.sizeBytes ?: f?.takeIf { it.isFile }?.length()
                                                    val info = buildList {
                                                        add(entry.displayName)
                                                        dims?.let { (w, h) -> add("${w}×${h}") }
                                                        sizeBytes?.takeIf { it > 0L }?.let { add(GalleryPhotoHelper.formatSize(it)) }
                                                    }.joinToString(" · ")
                                                    ImageViewerScreen.PhotoItemMetadata(
                                                        title = entry.displayName,
                                                        infoBarText = info,
                                                        detailLines = listOfNotNull(
                                                            collection.subtitle,
                                                            entry.mimeTypeHint?.let { "Type: $it" },
                                                            dims?.let { (w, h) -> "Dimensions: ${w}×${h}" },
                                                        ),
                                                    )
                                                },
                                            ),
                                        )
                                    },
                                )
                            }
                        }

                    SmoothScroll.GridScroll(
                        modifier = Modifier.fillMaxSize(),
                        knobState = knobState,
                        tag = TAG,
                        logger = logger,
                        rowHeightFraction = rowHeightFraction,
                        columnWeights = List(columns) { 1f },
                        items = gridItems,
                    )
                }
            }

            val footerText = focusedIndex?.let { idx ->
                val item = collection.items.getOrNull(idx)
                if (item != null) {
                    val sizePart = item.sizeBytes?.let { " · ${GalleryPhotoHelper.formatSize(it)}" }.orEmpty()
                    "${idx + 1}/${collection.items.size} · ${item.displayName}$sizePart"
                } else null
            } ?: collection.subtitle ?: "${collection.items.size} picture(s)"

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.colors.sideMenuBorder)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = footerText,
                    color = theme.colors.textMenuColorAccent,
                    fontSize = theme.smallItem.fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    private suspend fun decodeFileToImageBitmap(file: File): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching {
            SkiaImage.makeFromEncoded(file.readBytes()).toComposeImageBitmap()
        }.getOrNull()
    }
}

@Composable
private fun PhotoCollectionTile(
    displayName: String,
    file: File?,
    isSelected: Boolean,
    onClicked: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val context = LocalPlatformContext.current
    val borderColor = if (isSelected) theme.colors.selectedColor else theme.colors.sideMenuBorder
    val borderWidth = if (isSelected) 2.dp else 1.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(2.dp)
            .border(borderWidth, borderColor)
            .background(Color.Black)
            .semantics {
                contentDescription = displayName
                selected = isSelected
            }
            .clickable { onClicked() },
        contentAlignment = Alignment.Center,
    ) {
        if (file != null && file.isFile) {
            AsyncImage(
                model = remember(file.absolutePath) {
                    ImageRequest.Builder(context)
                        .data(file)
                        .size(240, 180)
                        .build()
                },
                contentDescription = displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = "Loading...",
                color = theme.colors.textMenuColorAccent,
                fontSize = theme.smallItem.fontSize,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 3.dp, vertical = 1.dp),
        ) {
            Text(
                text = displayName,
                color = Color.White,
                fontSize = theme.smallItem.fontSize,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
