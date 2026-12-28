package ca.stefanm.ibus.gui.apps.music.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.music.repo.MpdConnectionState
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.gui.docs.MusicScreenDocPartition
import ca.stefanm.ibus.gui.menu.MenuWindow.Companion.MenuWindowKnobListener
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdDirectoryEntry
import ca.stefanm.mpd.MpdPlaylistSummary
import ca.stefanm.mpd.MpdSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

internal sealed interface LibraryLocation {
    val headerTitle: String

    data object Root : LibraryLocation {
        override val headerTitle: String = "Music Library"
    }

    data object Artists : LibraryLocation {
        override val headerTitle: String = "Artists"
    }

    data class Albums(val artist: String? = null) : LibraryLocation {
        override val headerTitle: String = artist ?: "All Albums"
    }

    data class AlbumTracks(val artist: String?, val album: String) : LibraryLocation {
        override val headerTitle: String = album
    }

    data class Folder(val path: String = "") : LibraryLocation {
        override val headerTitle: String = if (path.isEmpty()) "Folders" else "/$path"
    }

    data object Playlists : LibraryLocation {
        override val headerTitle: String = "Playlists"
    }

    data class PlaylistTracks(val name: String) : LibraryLocation {
        override val headerTitle: String = name
    }

    /** Cross-library search results (matching artists, albums, and tracks via MPD `search any`). */
    data class SearchResults(val query: String) : LibraryLocation {
        override val headerTitle: String = "Search: \"${query.trim()}\""
    }
}

internal sealed interface LibraryRow {
    val label: String
    val isAccent: Boolean get() = false

    data class Info(override val label: String) : LibraryRow {
        override val isAccent: Boolean get() = true
    }

    data class Navigate(override val label: String, val destination: LibraryLocation) : LibraryRow

    data class SongRow(
        override val label: String,
        val song: MpdSong,
        val contextSongs: List<MpdSong>,
        val indexInContext: Int,
    ) : LibraryRow

    data class PlaylistRow(
        override val label: String,
        val playlistName: String,
    ) : LibraryRow
}

internal data class LibraryLoadResult(
    val rows: List<LibraryRow> = emptyList(),
    val playableUris: List<String> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

@ScreenDoc(
    screenName = "MusicLibraryScreen",
    description = "Browse MPD library by Artists, Albums, Folders, and Saved Playlists",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("libraryTrackActions")
@ScreenDoc.OpensSubScreen("libraryPlaylistActions")
@ScreenDoc.OpensSubScreen("libraryAlphabetJump")
@MusicScreenDocPartition
@AutoDiscover
class MusicLibraryScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val mpdRepository: MpdRepository,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "MusicLibraryScreen"

        internal fun formatTrackRow(song: MpdSong, includeArtist: Boolean): String {
            val trackPrefix = song.track?.takeIf { it.isNotBlank() }?.let { "$it. " } ?: ""
            val artistSuffix = if (includeArtist) {
                song.artist?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""
            } else {
                ""
            }
            return "$trackPrefix${song.displayTitle}$artistSuffix"
        }

        internal suspend fun loadLocation(
            mpdRepository: MpdRepository,
            location: LibraryLocation,
            query: String = "",
        ): LibraryLoadResult {
            val trimmedQuery = query.trim()
            return when (location) {
                LibraryLocation.Root -> LibraryLoadResult(
                    rows = listOf(
                        LibraryRow.Navigate("Artists", LibraryLocation.Artists),
                        LibraryRow.Navigate("Albums", LibraryLocation.Albums(artist = null)),
                        LibraryRow.Navigate("Folders", LibraryLocation.Folder("")),
                        LibraryRow.Navigate("Playlists", LibraryLocation.Playlists),
                    ),
                )
                LibraryLocation.Artists -> {
                    val artistsResult = if (trimmedQuery.isEmpty()) {
                        mpdRepository.listArtists()
                    } else {
                        mpdRepository.searchSongs(artist = trimmedQuery).map { songs ->
                            songs.mapNotNull { it.artist?.takeIf(String::isNotBlank) }.distinct().sorted()
                        }
                    }
                    artistsResult.fold(
                        onSuccess = { artists ->
                            val rows = if (artists.isEmpty()) {
                                listOf(
                                    LibraryRow.Info(
                                        if (trimmedQuery.isEmpty()) "No artists in library" else "No matches for \"$trimmedQuery\"",
                                    ),
                                )
                            } else {
                                artists.map { artist ->
                                    LibraryRow.Navigate(artist, LibraryLocation.Albums(artist = artist))
                                }
                            }
                            LibraryLoadResult(rows = rows)
                        },
                        onFailure = { e -> LibraryLoadResult(error = e.message ?: "Failed to load artists") },
                    )
                }
                is LibraryLocation.Albums -> {
                    val albumsResult = if (trimmedQuery.isEmpty()) {
                        mpdRepository.listAlbums(location.artist)
                    } else {
                        mpdRepository.searchSongs(artist = location.artist, album = trimmedQuery).map { songs ->
                            songs
                                .filter { location.artist == null || it.artist == location.artist }
                                .mapNotNull { it.album?.takeIf(String::isNotBlank) }
                                .distinct()
                                .sorted()
                        }
                    }
                    albumsResult.fold(
                        onSuccess = { albums ->
                            val rows = if (albums.isEmpty()) {
                                listOf(
                                    LibraryRow.Info(
                                        if (trimmedQuery.isEmpty()) "No albums found" else "No matches for \"$trimmedQuery\"",
                                    ),
                                )
                            } else {
                                albums.map { album ->
                                    LibraryRow.Navigate(album, LibraryLocation.AlbumTracks(location.artist, album))
                                }
                            }
                            LibraryLoadResult(rows = rows)
                        },
                        onFailure = { e -> LibraryLoadResult(error = e.message ?: "Failed to load albums") },
                    )
                }
            is LibraryLocation.AlbumTracks -> mpdRepository.findSongs(location.artist, location.album).fold(
                onSuccess = { songs ->
                    val rows = if (songs.isEmpty()) {
                        listOf(LibraryRow.Info("No tracks found"))
                    } else {
                        songs.mapIndexed { idx, song ->
                            LibraryRow.SongRow(
                                label = formatTrackRow(song, includeArtist = location.artist == null),
                                song = song,
                                contextSongs = songs,
                                indexInContext = idx,
                            )
                        }
                    }
                    LibraryLoadResult(rows = rows, playableUris = songs.map { it.file })
                },
                onFailure = { e -> LibraryLoadResult(error = e.message ?: "Failed to load tracks") },
            )
            is LibraryLocation.Folder -> mpdRepository.listDirectory(location.path).fold(
                onSuccess = { entries ->
                    val songsInFolder = entries.filterIsInstance<MpdDirectoryEntry.Song>().map { it.song }
                    val rows = if (entries.isEmpty()) {
                        listOf(LibraryRow.Info("Folder is empty"))
                    } else {
                        var songIdx = 0
                        entries.map { entry ->
                            when (entry) {
                                is MpdDirectoryEntry.Directory -> LibraryRow.Navigate(
                                    label = "[DIR] ${entry.path.substringAfterLast('/')}",
                                    destination = LibraryLocation.Folder(entry.path),
                                )
                                is MpdDirectoryEntry.Song -> {
                                    val idx = songIdx++
                                    LibraryRow.SongRow(
                                        label = formatTrackRow(entry.song, includeArtist = true),
                                        song = entry.song,
                                        contextSongs = songsInFolder,
                                        indexInContext = idx,
                                    )
                                }
                                is MpdDirectoryEntry.Playlist -> LibraryRow.PlaylistRow(
                                    label = "[PL] ${entry.name}",
                                    playlistName = entry.name,
                                )
                            }
                        }
                    }
                    LibraryLoadResult(rows = rows, playableUris = songsInFolder.map { it.file })
                },
                onFailure = { e -> LibraryLoadResult(error = e.message ?: "Failed to list folder") },
            )
            LibraryLocation.Playlists -> mpdRepository.listPlaylists().fold(
                onSuccess = { playlists: List<MpdPlaylistSummary> ->
                    val rows = if (playlists.isEmpty()) {
                        listOf(LibraryRow.Info("No saved playlists"))
                    } else {
                        playlists.map { pl ->
                            LibraryRow.Navigate(pl.name, LibraryLocation.PlaylistTracks(pl.name))
                        }
                    }
                    LibraryLoadResult(rows = rows)
                },
                onFailure = { e -> LibraryLoadResult(error = e.message ?: "Failed to load playlists") },
            )
            is LibraryLocation.PlaylistTracks -> mpdRepository.listPlaylistSongs(location.name).fold(
                onSuccess = { songs ->
                    val rows = if (songs.isEmpty()) {
                        listOf(LibraryRow.Info("Playlist is empty"))
                    } else {
                        songs.mapIndexed { idx, song ->
                            LibraryRow.SongRow(
                                label = formatTrackRow(song, includeArtist = true),
                                song = song,
                                contextSongs = songs,
                                indexInContext = idx,
                            )
                        }
                    }
                    LibraryLoadResult(rows = rows, playableUris = songs.map { it.file })
                },
                onFailure = { e -> LibraryLoadResult(error = e.message ?: "Failed to load playlist") },
            )
            is LibraryLocation.SearchResults -> {
                val needle = location.query.trim()
                if (needle.isEmpty()) {
                    LibraryLoadResult(rows = listOf(LibraryRow.Info("Enter a search term")))
                } else {
                    mpdRepository.searchSongs(any = needle).fold(
                        onSuccess = { songs ->
                            if (songs.isEmpty()) {
                                LibraryLoadResult(rows = listOf(LibraryRow.Info("No matches for \"$needle\"")))
                            } else {
                                val matchingArtists = songs
                                    .mapNotNull { it.artist?.takeIf { a -> a.isNotBlank() && a.contains(needle, ignoreCase = true) } }
                                    .distinct()
                                    .sorted()
                                val matchingAlbums = songs
                                    .mapNotNull { song ->
                                        val album = song.album?.takeIf { it.isNotBlank() && it.contains(needle, ignoreCase = true) }
                                            ?: return@mapNotNull null
                                        song.artist to album
                                    }
                                    .distinct()
                                    .sortedWith(compareBy<Pair<String?, String>> { it.second }.thenBy { it.first.orEmpty() })
                                val rows = buildList<LibraryRow> {
                                    matchingArtists.forEach { artist ->
                                        add(LibraryRow.Navigate("[Artist] $artist", LibraryLocation.Albums(artist = artist)))
                                    }
                                    matchingAlbums.forEach { (artist, album) ->
                                        add(LibraryRow.Navigate("[Album] $album", LibraryLocation.AlbumTracks(artist = artist, album = album)))
                                    }
                                    songs.forEachIndexed { idx, song ->
                                        add(
                                            LibraryRow.SongRow(
                                                label = formatTrackRow(song, includeArtist = true),
                                                song = song,
                                                contextSongs = songs,
                                                indexInContext = idx,
                                            ),
                                        )
                                    }
                                }
                                LibraryLoadResult(rows = rows, playableUris = songs.map { it.file })
                            }
                        },
                        onFailure = { e -> LibraryLoadResult(error = e.message ?: "Search failed") },
                    )
                }
            }
            }
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = MusicLibraryScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val connectionState = mpdRepository.connectionState.collectAsState().value
        val scope = rememberCoroutineScope()

        var stack by remember { mutableStateOf<List<LibraryLocation>>(listOf(LibraryLocation.Root)) }
        var reloadNonce by remember { mutableStateOf(0) }
        var searchQueryByLocation by remember { mutableStateOf<Map<LibraryLocation, String>>(emptyMap()) }
        var jumpStartByLocation by remember { mutableStateOf<Map<LibraryLocation, Int>>(emptyMap()) }
        val currentLocation = stack.last()
        val activeQuery = searchQueryByLocation[currentLocation].orEmpty()
        val supportsSearchAndJump = currentLocation is LibraryLocation.Artists ||
            currentLocation is LibraryLocation.Albums

        var loadState by remember(currentLocation, reloadNonce) {
            mutableStateOf(
                if (currentLocation == LibraryLocation.Root) {
                    LibraryLoadResult(
                        rows = listOf(
                            LibraryRow.Navigate("Artists", LibraryLocation.Artists),
                            LibraryRow.Navigate("Albums", LibraryLocation.Albums(artist = null)),
                            LibraryRow.Navigate("Folders", LibraryLocation.Folder("")),
                            LibraryRow.Navigate("Playlists", LibraryLocation.Playlists),
                        ),
                    )
                } else {
                    LibraryLoadResult(isLoading = true)
                },
            )
        }

        LaunchedEffect(currentLocation, activeQuery, reloadNonce, connectionState) {
            if (currentLocation != LibraryLocation.Root) {
                loadState = LibraryLoadResult(isLoading = true)
            }
            loadState = loadLocation(
                mpdRepository = mpdRepository,
                location = currentLocation,
                query = if (supportsSearchAndJump) activeQuery else "",
            )
        }

        val rawJumpStart = if (supportsSearchAndJump) jumpStartByLocation[currentLocation] ?: 0 else 0
        val effectiveJumpStart = if (
            !loadState.isLoading &&
            loadState.error == null &&
            rawJumpStart in 1 until loadState.rows.size
        ) {
            rawJumpStart
        } else {
            0
        }
        val displayedLoadState = remember(loadState, effectiveJumpStart) {
            if (effectiveJumpStart > 0) {
                loadState.copy(rows = loadState.rows.drop(effectiveJumpStart))
            } else {
                loadState
            }
        }
        val activeJumpLetter = remember(displayedLoadState.rows, effectiveJumpStart) {
            if (effectiveJumpStart > 0) {
                displayedLoadState.rows.firstOrNull { it !is LibraryRow.Info }
                    ?.let { MusicLibraryFilter.initialBucket(it.label) }
            } else {
                null
            }
        }

        val navigateBack: () -> Unit = {
            if (stack.size > 1) {
                stack = stack.dropLast(1)
            } else {
                navigationNodeTraverser.goBack()
            }
        }

        key(currentLocation, activeQuery, effectiveJumpStart, displayedLoadState.rows.size, displayedLoadState.isLoading, displayedLoadState.error) {
            val knobState = setupListener(
                knobListenerService = MenuWindowKnobListener.current,
                logger = logger,
                tag = TAG,
            )

            MusicLibraryScreenContent(
                knobState = knobState,
                logger = logger,
                connectionState = connectionState,
                location = currentLocation,
                loadState = displayedLoadState,
                activeQuery = activeQuery,
                activeJumpLetter = activeJumpLetter,
                onBack = navigateBack,
                onSearch = {
                    val promptLabel = when (currentLocation) {
                        LibraryLocation.Artists -> "Search artists"
                        is LibraryLocation.Albums -> "Search albums"
                        else -> "Search library"
                    }
                    val prefilled = when (currentLocation) {
                        is LibraryLocation.SearchResults -> currentLocation.query
                        else -> activeQuery
                    }
                    modalMenuService.showKeyboard(
                        type = Keyboard.KeyboardType.FULL,
                        prefilled = prefilled,
                        prompt = promptLabel,
                        onTextEntered = { entered ->
                            val trimmed = entered.trim()
                            when (currentLocation) {
                                LibraryLocation.Root -> {
                                    if (trimmed.isNotEmpty()) {
                                        stack = stack + LibraryLocation.SearchResults(trimmed)
                                    }
                                }
                                is LibraryLocation.SearchResults -> {
                                    if (trimmed.isEmpty()) {
                                        stack = stack.dropLast(1).ifEmpty { listOf(LibraryLocation.Root) }
                                    } else {
                                        stack = stack.dropLast(1) + LibraryLocation.SearchResults(trimmed)
                                    }
                                }
                                else -> {
                                    searchQueryByLocation = if (trimmed.isEmpty()) {
                                        searchQueryByLocation - currentLocation
                                    } else {
                                        searchQueryByLocation + (currentLocation to trimmed)
                                    }
                                    jumpStartByLocation = jumpStartByLocation - currentLocation
                                }
                            }
                        },
                    )
                },
                onClearSearch = {
                    searchQueryByLocation = searchQueryByLocation - currentLocation
                    jumpStartByLocation = jumpStartByLocation - currentLocation
                },
                onOpenAlphabetJump = {
                    showAlphabetJumpPane(
                        location = currentLocation,
                        rows = loadState.rows,
                        canJumpToTop = effectiveJumpStart > 0,
                        onSelectRowIndex = { rowIdx ->
                            jumpStartByLocation = if (rowIdx <= 0) {
                                jumpStartByLocation - currentLocation
                            } else {
                                jumpStartByLocation + (currentLocation to rowIdx)
                            }
                        },
                    )
                },
                onPlayAll = { playAllAtLocation(scope, currentLocation, loadState) },
                onAddAll = { addAllAtLocation(scope, currentLocation, loadState) },
                onRefresh = { reloadNonce++ },
                onRescan = { triggerRescan(scope) },
                onRowSelected = { row ->
                    when (row) {
                        is LibraryRow.Info -> {}
                        is LibraryRow.Navigate -> stack = stack + row.destination
                        is LibraryRow.SongRow -> showTrackActions(scope, row)
                        is LibraryRow.PlaylistRow -> showPlaylistActions(scope, row.playlistName)
                    }
                },
            )
        }
    }

    private fun playAllAtLocation(
        scope: CoroutineScope,
        location: LibraryLocation,
        loadState: LibraryLoadResult,
    ) {
        scope.launch {
            val uris = resolveLocationUris(location, loadState)
            if (uris.isEmpty()) {
                postNotice("Music Library", "No playable tracks here")
                return@launch
            }
            mpdRepository.replaceQueueAndPlay(uris, startPos = 0).fold(
                onSuccess = { postNotice("Playing", "${uris.size} track(s)") },
                onFailure = { e -> postError("Playback Failed", e.message) },
            )
        }
    }

    private fun addAllAtLocation(
        scope: CoroutineScope,
        location: LibraryLocation,
        loadState: LibraryLoadResult,
    ) {
        scope.launch {
            val uris = resolveLocationUris(location, loadState)
            if (uris.isEmpty()) {
                postNotice("Music Library", "No playable tracks here")
                return@launch
            }
            mpdRepository.addAll(uris).fold(
                onSuccess = { postNotice("Added to Queue", "${uris.size} track(s)") },
                onFailure = { e -> postError("Queue Failed", e.message) },
            )
        }
    }

    private suspend fun resolveLocationUris(
        location: LibraryLocation,
        loadState: LibraryLoadResult,
    ): List<String> = when (location) {
        is LibraryLocation.Folder -> {
            // Recursive folder play/enqueue via listAllSongs (supports nested albums inside folders).
            mpdRepository.listAllSongs(location.path).getOrNull()?.map { it.file }
                ?: loadState.playableUris
        }
        else -> loadState.playableUris
    }

    private fun triggerRescan(scope: CoroutineScope) {
        scope.launch {
            mpdRepository.updateDatabase().fold(
                onSuccess = { jobId -> postNotice("MPD Library", "Rescan started (job #$jobId)") },
                onFailure = { e -> postError("MPD Rescan Failed", e.message) },
            )
        }
    }

    @ScreenDoc.SubScreen(
        screenName = "libraryTrackActions",
        paneDescription = "Track action side pane for a library track (Play Now, Play All Here, Add to Queue)",
    )
    private fun showTrackActions(scope: CoroutineScope, row: LibraryRow.SongRow) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Library Track",
                text = @Composable {
                    InfoLabel(row.song.displayTitle, FontWeight.Bold)
                    row.song.artist?.let { InfoLabel(it) }
                    row.song.album?.let { InfoLabel(it) }
                },
                buttons = listOf(
                    TextMenuItem("Play Now", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            mpdRepository.replaceQueueAndPlay(listOf(row.song.file), startPos = 0)
                                .onFailure { e -> postError("Playback Failed", e.message) }
                        }
                    }),
                    TextMenuItem("Play All Here", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            val uris = row.contextSongs.map { it.file }
                            mpdRepository.replaceQueueAndPlay(uris, startPos = row.indexInContext)
                                .onFailure { e -> postError("Playback Failed", e.message) }
                        }
                    }),
                    TextMenuItem("Add to Queue", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            mpdRepository.add(row.song.file).fold(
                                onSuccess = { postNotice("Added to Queue", row.song.displayTitle) },
                                onFailure = { e -> postError("Queue Failed", e.message) },
                            )
                        }
                    }),
                    TextMenuItem("Cancel", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                ),
            )
        }
    }

    @ScreenDoc.SubScreen(
        screenName = "libraryPlaylistActions",
        paneDescription = "Playlist action side pane (Play Playlist, Add to Queue)",
    )
    private fun showPlaylistActions(scope: CoroutineScope, playlistName: String) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Playlist",
                text = @Composable {
                    InfoLabel(playlistName, FontWeight.Bold)
                },
                buttons = listOf(
                    TextMenuItem("Play Playlist", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            val songs = mpdRepository.listPlaylistSongs(playlistName).getOrElse { e ->
                                postError("Load Failed", e.message)
                                return@launch
                            }
                            if (songs.isEmpty()) {
                                postNotice("Playlist", "Playlist is empty")
                                return@launch
                            }
                            mpdRepository.replaceQueueAndPlay(songs.map { it.file }, startPos = 0)
                                .onFailure { e -> postError("Playback Failed", e.message) }
                        }
                    }),
                    TextMenuItem("Add to Queue", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        scope.launch {
                            mpdRepository.loadPlaylist(playlistName).fold(
                                onSuccess = { postNotice("Added Playlist", playlistName) },
                                onFailure = { e -> postError("Load Failed", e.message) },
                            )
                        }
                    }),
                    TextMenuItem("Cancel", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                ),
            )
        }
    }

    @ScreenDoc.SubScreen(
        screenName = "libraryAlphabetJump",
        paneDescription = "Knob-driven A-Z alphabet jump side pane for Artists and Albums lists (#215)",
    )
    private fun showAlphabetJumpPane(
        location: LibraryLocation,
        rows: List<LibraryRow>,
        canJumpToTop: Boolean,
        onSelectRowIndex: (Int) -> Unit,
    ) {
        val buckets = MusicLibraryFilter.buildAlphabetBuckets(rows)
        val buttons = buildList {
            if (canJumpToTop) {
                add(
                    TextMenuItem(
                        title = "Back to Top",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            onSelectRowIndex(0)
                        },
                    ),
                )
            }
            if (buckets.isEmpty()) {
                add(
                    TextMenuItem(
                        title = "No items to jump to",
                        isSelectable = false,
                        onClicked = {},
                    ),
                )
            } else {
                buckets.forEach { bucket ->
                    add(
                        TextMenuItem(
                            title = bucket.menuLabel(),
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                onSelectRowIndex(bucket.firstRowIndex)
                            },
                        ),
                    )
                }
            }
        }
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Jump A-Z",
                tag = "$TAG:AlphabetJump",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = @Composable {
                    InfoLabel(location.headerTitle, FontWeight.Bold)
                },
                buttons = buttons,
            )
        }
    }

    private fun postNotice(title: String, body: String) {
        notificationHub.postNotificationBackground(
            Notification(Notification.NotificationImage.MUSIC, title, body),
        )
    }

    private fun postError(title: String, message: String?) {
        notificationHub.postNotificationBackground(
            Notification(Notification.NotificationImage.ALERT_TRIANGLE, title, message ?: "Unknown error"),
        )
    }
}

@Composable
internal fun MusicLibraryScreenContent(
    knobState: KnobObserverBuilderState,
    logger: Logger,
    connectionState: MpdConnectionState,
    location: LibraryLocation,
    loadState: LibraryLoadResult,
    activeQuery: String = "",
    activeJumpLetter: String? = null,
    onBack: () -> Unit,
    onSearch: () -> Unit = {},
    onClearSearch: () -> Unit = {},
    onOpenAlphabetJump: () -> Unit = {},
    onPlayAll: () -> Unit,
    onAddAll: () -> Unit,
    onRefresh: () -> Unit,
    onRescan: () -> Unit,
    onRowSelected: (LibraryRow) -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val supportsPlayAll = location is LibraryLocation.AlbumTracks ||
        location is LibraryLocation.Folder ||
        location is LibraryLocation.PlaylistTracks
    val supportsSearchAndJump = location is LibraryLocation.Artists ||
        location is LibraryLocation.Albums
    val headerText = when {
        supportsSearchAndJump && !loadState.isLoading && loadState.error == null ->
            MusicLibraryFilter.formatHeaderTitle(location.headerTitle, activeQuery, loadState.rows, activeJumpLetter)
        location is LibraryLocation.SearchResults && !loadState.isLoading && loadState.error == null ->
            "${location.headerTitle} (${MusicLibraryFilter.countMatchRows(loadState.rows)})"
        else -> location.headerTitle
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.colors.menuBackground),
    ) {
        BmwSingleLineHeader(headerText)

        // Connection / error status banner
        val bannerText = when {
            connectionState is MpdConnectionState.Disconnected -> "MPD disconnected: ${connectionState.reason}"
            connectionState is MpdConnectionState.Connecting -> "Connecting to MPD..."
            loadState.error != null -> "Error: ${loadState.error}"
            else -> null
        }
        if (bannerText != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.colors.sideMenuBorder)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = bannerText,
                    color = theme.colors.textMenuColorAccent,
                    fontSize = theme.smallItem.fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Top toolbar sharing knobState with SmoothScroll below
        Row(modifier = Modifier.fillMaxWidth()) {
            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                MenuItem(
                    boxModifier = Modifier.weight(1f),
                    label = "Back",
                    chipOrientation = ItemChipOrientation.N,
                    isSmallSize = true,
                    isSelected = allocatedIndex == currentIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) { onBack() },
                )
            }
            if (supportsPlayAll) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "Play All",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onPlayAll() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "+ Queue",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onAddAll() },
                    )
                }
            } else if (supportsSearchAndJump) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "Search...",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSearch() },
                    )
                }
                if (activeQuery.isNotBlank()) {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            boxModifier = Modifier.weight(1f),
                            label = "Clear",
                            chipOrientation = ItemChipOrientation.N,
                            isSmallSize = true,
                            isSelected = allocatedIndex == currentIndex,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) { onClearSearch() },
                        )
                    }
                } else {
                    KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                        MenuItem(
                            boxModifier = Modifier.weight(1f),
                            label = "A-Z",
                            chipOrientation = ItemChipOrientation.N,
                            isSmallSize = true,
                            isSelected = allocatedIndex == currentIndex,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) { onOpenAlphabetJump() },
                        )
                    }
                }
            } else if (location is LibraryLocation.Root) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "Search...",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSearch() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "Rescan",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onRescan() },
                    )
                }
            } else if (location is LibraryLocation.SearchResults) {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "Search...",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onSearch() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "Play All",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onPlayAll() },
                    )
                }
            } else {
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "Refresh",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onRefresh() },
                    )
                }
                KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                    MenuItem(
                        boxModifier = Modifier.weight(1f),
                        label = "Rescan",
                        chipOrientation = ItemChipOrientation.N,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onRescan() },
                    )
                }
            }
        }

        val items: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = when {
            loadState.isLoading -> listOf { allocatedIndex, currentIndex ->
                MenuItem(
                    label = "Loading...",
                    labelColor = theme.colors.textMenuColorAccent,
                    chipOrientation = ItemChipOrientation.NONE,
                    isSmallSize = true,
                    isSelected = allocatedIndex == currentIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {},
                )
            }
            loadState.rows.isEmpty() -> listOf { allocatedIndex, currentIndex ->
                MenuItem(
                    label = if (loadState.error != null) "Unable to load library" else "Empty",
                    labelColor = theme.colors.textMenuColorAccent,
                    chipOrientation = ItemChipOrientation.NONE,
                    isSmallSize = true,
                    isSelected = allocatedIndex == currentIndex,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {},
                )
            }
            else -> loadState.rows.map { row ->
                val item: @Composable KnobObserverBuilderScope.(Int, Int) -> Unit = { allocatedIndex, currentIndex ->
                    MenuItem(
                        label = row.label,
                        labelColor = if (row.isAccent) theme.colors.textMenuColorAccent else theme.colors.TEXT_WHITE,
                        chipOrientation = if (row is LibraryRow.Info) ItemChipOrientation.NONE else ItemChipOrientation.W,
                        isSmallSize = true,
                        isSelected = allocatedIndex == currentIndex,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onRowSelected(row) },
                    )
                }
                item
            }
        }

        SmoothScroll.SmoothScroll(
            modifier = Modifier.weight(1f),
            knobState = knobState,
            tag = MusicLibraryScreen.TAG,
            logger = logger,
            items = items,
        )
    }
}
