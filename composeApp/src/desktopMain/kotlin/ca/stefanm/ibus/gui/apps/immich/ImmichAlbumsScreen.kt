package ca.stefanm.ibus.gui.apps.immich

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.ImmichScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.ArbitraryContentsMenuItem
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.immich.ImmichAlbumSummary
import ca.stefanm.ibus.lib.immich.ImmichClient
import ca.stefanm.ibus.lib.immich.ImmichThumbnailCache
import ca.stefanm.ibus.lib.immich.ImmichThumbnailSize
import kotlinx.coroutines.launch
import javax.inject.Inject

private sealed interface AlbumsLoadState {
    object Loading : AlbumsLoadState
    data class Loaded(val albums: List<ImmichAlbumSummary>) : AlbumsLoadState
    data class Error(val message: String) : AlbumsLoadState
}

/**
 * Knob-driven Immich album browser displaying album cover thumbnails and item counts.
 * Selecting an album opens [ImmichPhotoGridScreen] filtered to that album.
 */
@ScreenDoc(
    screenName = "ImmichAlbumsScreen",
    description = "Browse Immich albums with cover thumbnails and asset counts; opens an album in the photo grid viewer",
    navigatesTo = [
        ScreenDoc.NavigateTo(ImmichPhotoGridScreen::class, linkDescription = "Open Album Grid"),
    ],
)
@ScreenDoc.AllowsGoBack
@ImmichScreenDocPartition
@AutoDiscover
class ImmichAlbumsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val immichClient: ImmichClient,
    private val thumbnailCache: ImmichThumbnailCache,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ImmichAlbumsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ImmichAlbumsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val theme = ThemeWrapper.ThemeHandle.current
        val scope = rememberCoroutineScope()
        var loadState by remember { mutableStateOf<AlbumsLoadState>(AlbumsLoadState.Loading) }

        suspend fun loadAlbums() {
            loadState = AlbumsLoadState.Loading
            loadState = immichClient.listAlbums().fold(
                onSuccess = { AlbumsLoadState.Loaded(it) },
                onFailure = { AlbumsLoadState.Error(it.message ?: "Failed to load albums") },
            )
        }

        LaunchedEffect(Unit) {
            loadAlbums()
        }

        val rows: List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit> =
            buildList {
                when (val state = loadState) {
                    AlbumsLoadState.Loading -> {
                        add(
                            TextMenuItem(
                                title = "Loading albums...",
                                isSelectable = false,
                                onClicked = {},
                            ).toDynamicLambda(noChipWhenNotSelectable = true)
                        )
                    }
                    is AlbumsLoadState.Error -> {
                        add(
                            TextMenuItem(
                                title = "Retry (${state.message})",
                                onClicked = { scope.launch { loadAlbums() } },
                            ).toDynamicLambda()
                        )
                    }
                    is AlbumsLoadState.Loaded -> {
                        if (state.albums.isEmpty()) {
                            add(
                                TextMenuItem(
                                    title = "No albums found on server",
                                    isSelectable = false,
                                    onClicked = {},
                                ).toDynamicLambda(noChipWhenNotSelectable = true)
                            )
                            add(
                                TextMenuItem(
                                    title = "Refresh Albums",
                                    onClicked = { scope.launch { loadAlbums() } },
                                ).toDynamicLambda()
                            )
                        } else {
                            state.albums.forEach { album ->
                                add { allocatedIndex, currentIndex ->
                                    AlbumRowItem(
                                        album = album,
                                        thumbnailCache = thumbnailCache,
                                        isSelected = allocatedIndex == currentIndex,
                                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                            ImmichPhotoGridScreen.openAlbum(
                                                navigationNodeTraverser = navigationNodeTraverser,
                                                albumId = album.id,
                                                albumName = album.albumName,
                                            )
                                        },
                                    )
                                }
                            }
                            add(
                                TextMenuItem(
                                    title = "Refresh Albums",
                                    onClicked = { scope.launch { loadAlbums() } },
                                ).toDynamicLambda()
                            )
                        }
                    }
                }
            }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.colors.menuBackground),
        ) {
            val countSuffix = (loadState as? AlbumsLoadState.Loaded)?.let { " (${it.albums.size})" }.orEmpty()
            BmwSingleLineHeader("Immich · Albums$countSuffix")

            key(loadState) {
                SmoothScroll.MenuWindowSmoothScrollContext(TAG).SmoothScroll(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    prependGoBackEntry = true,
                    items = rows,
                )
            }
        }
    }
}

@Composable
private fun AlbumRowItem(
    album: ImmichAlbumSummary,
    thumbnailCache: ImmichThumbnailCache,
    isSelected: Boolean,
    onClicked: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val thumbId = album.albumThumbnailAssetId
    var bitmap by remember(thumbId) {
        mutableStateOf<ImageBitmap?>(thumbId?.let { thumbnailCache.getCached(it, ImmichThumbnailSize.THUMBNAIL) })
    }

    LaunchedEffect(thumbId) {
        if (thumbId != null && bitmap == null) {
            bitmap = thumbnailCache.getOrLoad(thumbId, ImmichThumbnailSize.THUMBNAIL)
        }
    }

    ArbitraryContentsMenuItem(
        boxModifier = Modifier.fillMaxWidth(),
        chipOrientation = ItemChipOrientation.W,
        isSelected = isSelected,
        onClicked = onClicked,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(theme.colors.sideMenuBorder)
                    .border(
                        width = 1.dp,
                        color = if (isSelected) theme.colors.selectedColor else theme.colors.chipColor,
                    ),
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
                        text = album.albumName.take(1).uppercase(),
                        color = theme.colors.textMenuColorAccent,
                        fontSize = theme.smallItem.fontSize,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = album.albumName.ifBlank { "Untitled Album" },
                    color = theme.colors.TEXT_WHITE,
                    fontSize = theme.bigItem.fontSize,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (album.assetCount == 1) "1 item" else "${album.assetCount} items",
                color = theme.colors.textMenuColorAccent,
                fontSize = theme.smallItem.fontSize,
                maxLines = 1,
            )
        }
    }
}
