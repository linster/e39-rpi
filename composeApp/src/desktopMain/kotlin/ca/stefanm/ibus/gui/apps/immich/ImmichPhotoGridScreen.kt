package ca.stefanm.ibus.gui.apps.immich

import androidx.compose.foundation.Image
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.docs.ImmichScreenDocPartition
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.immich.ImmichAssetSummary
import ca.stefanm.ibus.lib.immich.ImmichAssetType
import ca.stefanm.ibus.lib.immich.ImmichClient
import ca.stefanm.ibus.lib.immich.ImmichThumbnailCache
import ca.stefanm.ibus.lib.immich.ImmichThumbnailSize
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

sealed interface ImmichPhotoGridParams {
    object AllPhotos : ImmichPhotoGridParams
    data class Album(val albumId: String, val albumName: String) : ImmichPhotoGridParams
}

private sealed interface GridLoadState {
    object Loading : GridLoadState
    data class Loaded(
        val assets: List<ImmichAssetSummary>,
        val page: Int = 1,
        val nextPage: Int? = null,
        val total: Int? = null,
    ) : GridLoadState
    data class Error(val message: String) : GridLoadState
}

/**
 * Knob-driven photo thumbnail grid screen for both the main Immich library (`AllPhotos`, paginated)
 * and individual albums (`Album`).
 *
 * Server page buttons (`⏴` / `⏵`) are placed at the start of the top toolbar (`AllPhotos` mode)
 * so flipping through pages takes minimal knob clicks, followed by the centered title and `Menu`
 * (`Refresh`, `Close Menu`, `Go Back`). Rotating through tiles scrolls rows into view automatically
 * and pressing a tile opens [ImageViewerScreen] in paged-sequence mode.
 */
@ScreenDoc(
    screenName = "ImmichPhotoGridScreen",
    description = "Immich photo thumbnail grid for all photos or a selected album",
    navigatesTo = [
        ScreenDoc.NavigateTo(ImageViewerScreen::class, linkDescription = "Open Photo Viewer"),
        ScreenDoc.NavigateTo(AutoSlideshowScreen::class, linkDescription = "Play Immich Slideshow"),
    ],
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("immichGridMenu")
@ImmichScreenDocPartition
@AutoDiscover
class ImmichPhotoGridScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val immichClient: ImmichClient,
    private val thumbnailCache: ImmichThumbnailCache,
    private val modalMenuService: ModalMenuService,
    private val actionRouter: ActionRouter,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ImmichPhotoGridScreen"
        const val DEFAULT_PAGE_SIZE = 24
        private val UNSAFE_ID_CHARS = Regex("[^A-Za-z0-9._-]+")

        fun openAllPhotos(navigationNodeTraverser: NavigationNodeTraverser) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ImmichPhotoGridScreen::class.java,
                ImmichPhotoGridParams.AllPhotos,
            )
        }

        fun openAlbum(
            navigationNodeTraverser: NavigationNodeTraverser,
            albumId: String,
            albumName: String,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ImmichPhotoGridScreen::class.java,
                ImmichPhotoGridParams.Album(albumId = albumId, albumName = albumName),
            )
        }

        /**
         * Wraps loaded Immich image assets as a lazy [ActionSubject.ImageCollection] of
         * [ActionSubject.ImmichAssetFile]s cached on disk as each slide is materialized (#255).
         */
        fun buildSlideshowCollection(
            title: String,
            subtitle: String?,
            assets: List<ImmichAssetSummary>,
            immichClient: ImmichClient,
            cacheDir: File = File(ConfigurationStorage.e39BaseFolder, "immich/slideshow-cache"),
        ): ActionSubject.ImageCollection? {
            val images = assets.filter { it.type == ImmichAssetType.IMAGE }
            if (images.isEmpty()) return null
            return ActionSubject.ImageCollection(
                title = title,
                subtitle = subtitle,
                items = images.map { asset ->
                    ActionSubject.ImmichAssetFile(
                        asset = asset,
                        mimeTypeHint = sniffMimeFromFilename(asset.originalFileName),
                        downloadToFile = { a ->
                            materializeImmichAssetPreview(a, immichClient, cacheDir)
                        },
                    )
                },
            )
        }

        internal suspend fun materializeImmichAssetPreview(
            asset: ImmichAssetSummary,
            immichClient: ImmichClient,
            cacheDir: File,
        ): Result<File> = withContext(Dispatchers.IO) {
            val safeId = asset.id.replace(UNSAFE_ID_CHARS, "_").ifBlank { "asset" }
            val existing = cacheDir.listFiles()
                ?.firstOrNull { it.isFile && it.length() > 0L && it.name.startsWith("$safeId.") }
            if (existing != null) return@withContext Result.success(existing)

            immichClient.fetchAssetThumbnail(asset.id, ImmichThumbnailSize.PREVIEW).mapCatching { bytes ->
                cacheDir.mkdirs()
                val ext = sniffImageExtension(bytes, fallbackName = asset.originalFileName)
                val target = File(cacheDir, "$safeId.$ext")
                val tmp = File(cacheDir, "$safeId.$ext.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    target.writeBytes(bytes)
                    tmp.delete()
                }
                target
            }
        }

        internal fun sniffImageExtension(bytes: ByteArray, fallbackName: String? = null): String = when {
            bytes.size >= 4 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte() -> "png"
            bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte() -> "jpg"
            bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte() -> "webp"
            else -> fallbackName
                ?.substringAfterLast('.', "")
                ?.lowercase()
                ?.takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp") }
                ?: "jpg"
        }

        private fun sniffMimeFromFilename(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            else -> "image/jpeg"
        }

        internal fun buildPhotoMetadata(asset: ImmichAssetSummary): ImageViewerScreen.PhotoItemMetadata {
            val infoBarText = buildList {
                add(asset.originalFileName)
                asset.displayDate?.let { add(it) }
                asset.locationLabel?.let { add(it) }
            }.joinToString(" · ")

            val detailLines = buildList {
                add("Type: ${asset.type.name}" + (asset.duration?.let { " · $it" }.orEmpty()))
                asset.displayDate?.let { add("Date: $it") }
                if (asset.width != null && asset.height != null) {
                    add("Size: ${asset.width} × ${asset.height}")
                }
                asset.locationLabel?.let { add("Location: $it") }
                asset.location?.let { loc ->
                    add("GPS: %.4f, %.4f".format(loc.latitude, loc.longitude))
                }
                if (asset.isFavorite) {
                    add("Favorite: ★ Yes")
                }
                add("ID: ${asset.id}")
            }

            val mapSubtitle = listOfNotNull(
                asset.displayDate,
                asset.locationLabel,
            ).joinToString(" · ").ifEmpty { null }

            return ImageViewerScreen.PhotoItemMetadata(
                title = asset.originalFileName,
                infoBarText = infoBarText,
                detailLines = detailLines,
                location = asset.location,
                mapSubtitle = mapSubtitle,
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ImmichPhotoGridScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incomingResult ->
        val params = (incomingResult?.requestParameters as? ImmichPhotoGridParams) ?: ImmichPhotoGridParams.AllPhotos
        val theme = ThemeWrapper.ThemeHandle.current
        val scope = rememberCoroutineScope()

        var page by remember(params) { mutableIntStateOf(1) }
        var reloadNonce by remember(params) { mutableIntStateOf(0) }
        var loadState by remember(params) { mutableStateOf<GridLoadState>(GridLoadState.Loading) }
        var focusedAsset by remember(params) { mutableStateOf<ImmichAssetSummary?>(null) }

        LaunchedEffect(params, page, reloadNonce) {
            loadState = GridLoadState.Loading
            focusedAsset = null
            loadState = when (params) {
                ImmichPhotoGridParams.AllPhotos -> {
                    immichClient.listRecentAssets(page = page, pageSize = DEFAULT_PAGE_SIZE).fold(
                        onSuccess = { res ->
                            GridLoadState.Loaded(
                                assets = res.assets,
                                page = res.page,
                                nextPage = res.nextPage,
                                total = res.total,
                            )
                        },
                        onFailure = { err -> GridLoadState.Error(err.message ?: "Failed to load photos") },
                    )
                }
                is ImmichPhotoGridParams.Album -> {
                    immichClient.getAlbum(params.albumId).fold(
                        onSuccess = { detail ->
                            GridLoadState.Loaded(
                                assets = detail.assets,
                                page = 1,
                                nextPage = null,
                                total = detail.assets.size,
                            )
                        },
                        onFailure = { err -> GridLoadState.Error(err.message ?: "Failed to load album") },
                    )
                }
            }
        }

        val loaded = loadState as? GridLoadState.Loaded
        val showPaging = params is ImmichPhotoGridParams.AllPhotos
        val toolbarButtonCount = if (showPaging) 3 else 1
        val hasPrevPage = showPaging && page > 1
        val hasNextPage = showPaging && loaded?.nextPage != null

        val northTitle = when (params) {
            ImmichPhotoGridParams.AllPhotos -> when {
                loaded == null -> "Photos"
                page > 1 || hasNextPage -> "Photos · Pg $page"
                loaded.total != null -> "Photos (${loaded.total})"
                else -> "Photos (${loaded.assets.size})"
            }
            is ImmichPhotoGridParams.Album -> params.albumName.take(18)
        }

        @ScreenDoc.SubScreen(
            screenName = "immichGridMenu",
            paneDescription = "Grid options side pane with Play Slideshow, Refresh, and Go Back",
        )
        fun openGridMenu() {
            val slideshowCollection = loaded?.let { state ->
                val title = when (params) {
                    ImmichPhotoGridParams.AllPhotos -> "Immich Photos (Page $page)"
                    is ImmichPhotoGridParams.Album -> params.albumName
                }
                buildSlideshowCollection(
                    title = title,
                    subtitle = "Immich",
                    assets = state.assets,
                    immichClient = immichClient,
                )
            }
            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SidePanelMenu(
                    title = "Immich Grid",
                    text = {
                        InfoLabel(
                            when (params) {
                                ImmichPhotoGridParams.AllPhotos -> "All Photos (Page $page)"
                                is ImmichPhotoGridParams.Album -> "Album: ${params.albumName}"
                            },
                            FontWeight.Bold,
                        )
                        loaded?.let { InfoLabel("${it.assets.size} photo(s) shown") }
                    },
                    buttons = buildList {
                        if (slideshowCollection != null) {
                            add(
                                TextMenuItem(
                                    title = "Play Slideshow (${slideshowCollection.items.size})...",
                                    onClicked = {
                                        modalMenuService.closeSidePaneOverlay(true)
                                        actionRouter.launch(
                                            subject = slideshowCollection,
                                            verb = ActionVerb.VIEW,
                                            recipient = ActionRecipient.SLIDESHOW,
                                        )
                                    },
                                )
                            )
                        }
                        add(
                            TextMenuItem(
                                title = "Refresh",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    reloadNonce++
                                },
                            )
                        )
                        add(
                            TextMenuItem(
                                title = "Close Menu",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                },
                            )
                        )
                        add(
                            TextMenuItem(
                                title = "Go Back",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    navigationNodeTraverser.goBack()
                                },
                            )
                        )
                    },
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.colors.menuBackground),
        ) {
            // Re-initialize knob listener when load state / page changes so focus stays valid and
            // NorthButtonRow + SmoothScroll.GridScroll share one consistent knob index space.
            key(params, page, loadState) {
                val knobState = setupListener(
                    knobListenerService = MenuWindowKnobListener.current,
                    logger = logger,
                    tag = TAG,
                )

                ImmichGridNorthBar(
                    knobState = knobState,
                    titleLabel = northTitle,
                    showPaging = showPaging,
                    onPreviousClicked = {
                        if (hasPrevPage) {
                            page = (page - 1).coerceAtLeast(1)
                        }
                    },
                    onNextClicked = {
                        if (hasNextPage) {
                            loaded?.nextPage?.let { page = it }
                        }
                    },
                    onMenuClicked = {
                        openGridMenu()
                    },
                )

                Divider(color = theme.colors.sideMenuBorder, thickness = 1.dp)

                // Main grid viewport
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    val columns = when {
                        maxWidth < 360.dp -> 3
                        maxWidth < 550.dp -> 4
                        else -> 5
                    }
                    val rowHeightFraction = when {
                        maxHeight < 220.dp -> 0.5f
                        else -> 0.34f
                    }

                    when (val state = loadState) {
                        GridLoadState.Loading -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Loading photos...",
                                    color = theme.colors.textMenuColorAccent,
                                    fontSize = theme.bigItem.fontSize,
                                )
                            }
                        }
                        is GridLoadState.Error -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = state.message,
                                    color = theme.statusChipColors.criticalFg,
                                    fontSize = theme.smallItem.fontSize,
                                )
                            }
                        }
                        is GridLoadState.Loaded -> {
                            if (state.assets.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "No photos in this view",
                                        color = theme.colors.textMenuColorAccent,
                                        fontSize = theme.bigItem.fontSize,
                                    )
                                }
                            } else {
                                val sourceTitle = when (params) {
                                    ImmichPhotoGridParams.AllPhotos -> "Photos"
                                    is ImmichPhotoGridParams.Album -> params.albumName
                                }
                                val gridItems: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> =
                                    state.assets.mapIndexed { idx, asset ->
                                        { allocatedIndex, currentIndex ->
                                            val isSelected = allocatedIndex == currentIndex
                                            LaunchedEffect(isSelected, currentIndex) {
                                                if (isSelected) {
                                                    focusedAsset = asset
                                                } else if (currentIndex < toolbarButtonCount) {
                                                    focusedAsset = null
                                                }
                                            }
                                            ImmichGridTile(
                                                asset = asset,
                                                thumbnailCache = thumbnailCache,
                                                isSelected = isSelected,
                                                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                                    scope.launch {
                                                        ImageViewerScreen.openForSequence(
                                                            navigationNodeTraverser = navigationNodeTraverser,
                                                            parameters = ImageViewerScreen.ImageViewerScreenOpenParameters.PagedSequence(
                                                                count = state.assets.size,
                                                                initialIndex = idx,
                                                                sourceTitle = sourceTitle,
                                                                showInfoByDefault = true,
                                                                getCachedPlaceholder = { i ->
                                                                    val id = state.assets[i].id
                                                                    thumbnailCache.getCached(id, ImmichThumbnailSize.PREVIEW)
                                                                        ?: thumbnailCache.getCached(id, ImmichThumbnailSize.THUMBNAIL)
                                                                },
                                                                loadImageBitmap = { i ->
                                                                    val id = state.assets[i].id
                                                                    thumbnailCache.getOrLoad(id, ImmichThumbnailSize.PREVIEW)
                                                                        ?: thumbnailCache.getOrLoad(id, ImmichThumbnailSize.THUMBNAIL)
                                                                },
                                                                prefetch = { i ->
                                                                    thumbnailCache.getOrLoad(state.assets[i].id, ImmichThumbnailSize.PREVIEW)
                                                                },
                                                                metadataAt = { i -> buildPhotoMetadata(state.assets[i]) },
                                                            ),
                                                        )
                                                    }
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
                    }
                }
            }

            // Compact 1-line focused-asset footer strip
            val footerText = focusedAsset?.let { asset ->
                buildList {
                    add(asset.originalFileName)
                    asset.displayDate?.let { add(it) }
                    asset.locationLabel?.let { add(it) }
                }.joinToString(" · ")
            } ?: when {
                loaded != null && params is ImmichPhotoGridParams.AllPhotos ->
                    "Page $page · ${loaded.assets.size} shown" + (loaded.total?.let { " of $it" }.orEmpty())
                loaded != null -> "${loaded.assets.size} photo(s)"
                else -> "Immich"
            }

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
}

@Composable
private fun ImmichGridNorthBar(
    knobState: KnobObserverBuilderState,
    titleLabel: String,
    showPaging: Boolean,
    onPreviousClicked: () -> Unit,
    onNextClicked: () -> Unit,
    onMenuClicked: () -> Unit,
) {
    Row(
        modifier = Modifier
            .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
            .fillMaxWidth()
    ) {
        if (showPaging) {
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(0.75F, true),
                    label = "⏴",
                    chipOrientation = ItemChipOrientation.N,
                    isSelected = currentIndex == allocatedIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                        onPreviousClicked()
                    }
                )
            }
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(0.75F, true),
                    label = "⏵",
                    chipOrientation = ItemChipOrientation.N,
                    isSelected = currentIndex == allocatedIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                        onNextClicked()
                    }
                )
            }
        }

        val measurements = ThemeWrapper.ThemeHandle.current.bigItem
        Column(
            Modifier.weight(3F, fill = true).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MenuItem(
                boxModifier = Modifier.padding(
                    top = measurements.chipWidth.dp,
                    bottom = measurements.highlightWidth.dp
                ),
                label = titleLabel,
                chipOrientation = ItemChipOrientation.NONE,
                labelColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent,
                onClicked = {}
            )
        }

        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
            MenuItem(
                boxModifier = Modifier.weight(1.3F, fill = true),
                label = "Menu",
                chipOrientation = ItemChipOrientation.N,
                isSelected = allocatedIndex == currentIndex,
                onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                    onMenuClicked()
                }
            )
        }
    }
}

@Composable
private fun ImmichGridTile(
    asset: ImmichAssetSummary,
    thumbnailCache: ImmichThumbnailCache,
    isSelected: Boolean,
    onClicked: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    var bitmap by remember(asset.id) {
        mutableStateOf<ImageBitmap?>(thumbnailCache.getCached(asset.id, ImmichThumbnailSize.THUMBNAIL))
    }

    LaunchedEffect(asset.id) {
        if (bitmap == null) {
            bitmap = thumbnailCache.getOrLoad(asset.id, ImmichThumbnailSize.THUMBNAIL)
        }
    }

    val borderWidth = if (isSelected) 3.dp else 1.dp
    val borderColor = if (isSelected) theme.colors.selectedColor else theme.colors.sideMenuBorder

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(2.dp)
            .border(borderWidth, borderColor)
            .background(Color(0xFF101820))
            .clickable { onClicked() }
            .semantics(mergeDescendants = true) {
                selected = isSelected
                contentDescription = asset.originalFileName
            },
        contentAlignment = Alignment.Center,
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = "...",
                color = theme.colors.textMenuColorAccent,
                fontSize = theme.smallItem.fontSize,
            )
        }

        // Subtle badge overlay for video or favorite assets
        val badge = buildString {
            if (asset.type == ImmichAssetType.VIDEO) append("▶")
            if (asset.isFavorite) {
                if (isNotEmpty()) append(" ")
                append("★")
            }
        }
        if (badge.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .background(Color(0xAA000000))
                    .padding(horizontal = 3.dp, vertical = 1.dp),
            ) {
                Text(
                    text = badge,
                    color = if (asset.isFavorite) theme.colors.selectedColor else Color.White,
                    fontSize = theme.smallItem.fontSize,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
