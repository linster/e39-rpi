package ca.stefanm.ibus.gui.apps.videoPlayer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenResult
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylist
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylistRepository
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylistResumeStore
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ReorderableListItemLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ReorderableListScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import java.io.File
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "VideoPlaylistEditorScreen",
    description = "Browse saved video playlists and create, edit, or reorder playlist entries using ReorderableListScreen (#8)",
    navigatesTo = [
        ScreenDoc.NavigateTo(VideoPlayerScreen::class, linkDescription = "Play video playlist"),
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "Add video to playlist"),
    ]
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class VideoPlaylistEditorScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val playlistRepository: VideoPlaylistRepository,
    private val resumeStore: VideoPlaylistResumeStore,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "VideoPlaylistEditorScreen"

        fun openPlaylistsManager(navigationNodeTraverser: NavigationNodeTraverser) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                VideoPlaylistEditorScreen::class.java,
                VideoPlaylistEditorParams(playlistFile = null),
            )
        }

        fun openEditor(
            navigationNodeTraverser: NavigationNodeTraverser,
            playlistFile: File,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                VideoPlaylistEditorScreen::class.java,
                VideoPlaylistEditorParams(playlistFile = playlistFile),
            )
        }
    }

    data class VideoPlaylistEditorParams(
        val playlistFile: File? = null,
    )

    private data class EditableEntry(
        val uid: Int,
        val file: File,
        val title: String?,
    )

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = VideoPlaylistEditorScreen::class.java

    private val smoothScrollContext = object : SmoothScroll.SmoothScrollContext {
        override fun knobListenerService() = knobListenerServiceMain
        override fun logger() = logger
        override fun navigationNodeTraverser() = navigationNodeTraverser
        override fun tag() = TAG
    }

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = { incoming ->
        val params = incoming?.requestParameters as? VideoPlaylistEditorParams
        val initialFile = params?.playlistFile
        if (initialFile == null) {
            SavedPlaylistsList()
        } else {
            PlaylistQueueEditor(initialFile = initialFile)
        }
    }

    @Composable
    private fun SavedPlaylistsList() {
        var refreshCounter by remember { mutableStateOf(0) }
        val playlistFiles = remember(refreshCounter) { playlistRepository.listPlaylists() }

        fun playFile(playlistFile: File, fromStart: Boolean) {
            val playlist = runCatching {
                playlistRepository.loadPlaylist(playlistFile, skipMissingFiles = true)
            }.getOrNull()
            if (playlist == null || playlist.items.isEmpty()) {
                notificationHub.postNotificationBackground(
                    Notification(
                        image = Notification.NotificationImage.ALERT_TRIANGLE,
                        topText = "Playlist Empty",
                        contentText = "${playlistFile.nameWithoutExtension} has no playable videos",
                    )
                )
                return
            }
            if (fromStart) {
                resumeStore.clear(playlist.sourceKey)
                VideoPlayerScreen.openWithPlaylist(navigationNodeTraverser, playlist)
            } else {
                val (resumed, sliderPos) = resumeStore.applyResume(playlist)
                VideoPlayerScreen.openWithPlaylist(
                    navigationNodeTraverser = navigationNodeTraverser,
                    playlist = resumed,
                    initialSliderPos = sliderPos,
                )
            }
        }

        fun openPlaylistOptions(playlistFile: File) {
            val loaded = runCatching { playlistRepository.loadPlaylist(playlistFile) }.getOrNull()
            val count = loaded?.items?.size ?: 0
            val savedResume = loaded?.sourceKey?.let { resumeStore.load(it) }
            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = playlistFile.nameWithoutExtension,
                    tag = "$TAG:listOptions",
                    onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                    text = {
                        SidePanelMenu.InfoLabel("$count video(s)")
                        if (savedResume != null && savedResume.trackIndex in 0 until count) {
                            SidePanelMenu.InfoLabel("Resume at track ${savedResume.trackIndex + 1}/$count")
                        }
                    },
                    buttons = buildList {
                        if (count > 0) {
                            add(
                                TextMenuItem(
                                    title = if (savedResume != null) "Resume Playback" else "Play",
                                    onClicked = {
                                        modalMenuService.closeSidePaneOverlay(true)
                                        playFile(playlistFile, fromStart = false)
                                    },
                                )
                            )
                            if (savedResume != null) {
                                add(
                                    TextMenuItem(
                                        title = "Play from Start",
                                        onClicked = {
                                            modalMenuService.closeSidePaneOverlay(true)
                                            playFile(playlistFile, fromStart = true)
                                        },
                                    )
                                )
                            }
                        }
                        add(
                            TextMenuItem(
                                title = "Edit / Reorder...",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    openEditor(navigationNodeTraverser, playlistFile)
                                },
                            )
                        )
                        add(
                            TextMenuItem(
                                title = "Delete Playlist",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    playlistRepository.deletePlaylist(playlistFile)
                                    loaded?.sourceKey?.let { resumeStore.clear(it) }
                                    refreshCounter++
                                },
                            )
                        )
                    },
                )
            }
        }

        val rows: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = buildList {
            add(
                TextMenuItem(
                    title = "Go Back",
                    onClicked = { navigationNodeTraverser.goBack() },
                ).toDynamicLambda()
            )
            add(
                TextMenuItem(
                    title = "New Playlist...",
                    onClicked = {
                        modalMenuService.showKeyboard(
                            type = Keyboard.KeyboardType.FULL,
                            prompt = "New Playlist Name",
                            onTextEntered = { entered ->
                                val trimmed = entered.trim()
                                if (trimmed.isNotEmpty()) {
                                    val created = playlistRepository.createPlaylist(trimmed)
                                    refreshCounter++
                                    openEditor(navigationNodeTraverser, created)
                                }
                            },
                        )
                    },
                ).toDynamicLambda()
            )
            if (playlistFiles.isEmpty()) {
                add(
                    TextMenuItem(
                        title = "No saved playlists yet",
                        isSelectable = false,
                        onClicked = {},
                    ).toDynamicLambda(noChipWhenNotSelectable = true)
                )
            } else {
                playlistFiles.forEach { file ->
                    val count = runCatching { playlistRepository.loadPlaylist(file).items.size }.getOrDefault(0)
                    add(
                        TextMenuItem(
                            title = "${file.nameWithoutExtension} ($count)",
                            onClicked = { openPlaylistOptions(file) },
                        ).toDynamicLambda()
                    )
                }
            }
        }

        key(refreshCounter, playlistFiles) {
            smoothScrollContext.OneColumnSmoothScreenCustomViews(
                header = "Video Playlists",
                prependGoBackEntry = false,
                items = rows,
            )
        }
    }

    @Composable
    private fun PlaylistQueueEditor(initialFile: File) {
        var currentFile by remember(initialFile) { mutableStateOf(initialFile) }
        var reloadToken by remember(initialFile) { mutableStateOf(0) }

        val loadedPlaylist: VideoPlaylist = remember(currentFile, reloadToken) {
            runCatching { playlistRepository.loadPlaylist(currentFile) }
                .getOrElse { VideoPlaylist(name = currentFile.nameWithoutExtension, items = emptyList()) }
        }

        val entries = remember(loadedPlaylist) {
            loadedPlaylist.items.mapIndexed { idx, file ->
                EditableEntry(
                    uid = idx,
                    file = file,
                    title = loadedPlaylist.itemTitles[file],
                )
            }
        }

        fun persistEntries(newEntries: List<EditableEntry>) {
            val updated = loadedPlaylist.copy(
                name = currentFile.nameWithoutExtension,
                items = newEntries.map { it.file },
                itemTitles = newEntries.mapNotNull { entry ->
                    entry.title?.let { entry.file to it }
                }.toMap(),
            )
            playlistRepository.savePlaylist(currentFile, updated)
            reloadToken++
        }

        fun openRemoveSidePane() {
            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Remove Video",
                    tag = "$TAG:removeItem",
                    onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                    text = {
                        SidePanelMenu.InfoLabel("Select an item to remove")
                    },
                    buttons = entries.mapIndexed { idx, entry ->
                        TextMenuItem(
                            title = "${idx + 1}. ${entry.title ?: entry.file.name}",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                persistEntries(entries.filterIndexed { i, _ -> i != idx })
                            },
                        )
                    },
                )
            }
        }

        fun openActionsSidePane() {
            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = currentFile.nameWithoutExtension,
                    tag = "$TAG:editorActions",
                    onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                    text = {
                        SidePanelMenu.InfoLabel("${entries.size} video(s) · Select a row to reorder")
                    },
                    buttons = buildList {
                        if (entries.isNotEmpty()) {
                            add(
                                TextMenuItem(
                                    title = "Play Playlist",
                                    onClicked = {
                                        modalMenuService.closeSidePaneOverlay(true)
                                        val playable = playlistRepository.loadPlaylist(currentFile, skipMissingFiles = true)
                                        if (playable.items.isNotEmpty()) {
                                            val (resumed, sliderPos) = resumeStore.applyResume(playable)
                                            VideoPlayerScreen.openWithPlaylist(
                                                navigationNodeTraverser = navigationNodeTraverser,
                                                playlist = resumed,
                                                initialSliderPos = sliderPos,
                                            )
                                        } else {
                                            notificationHub.postNotificationBackground(
                                                Notification(
                                                    image = Notification.NotificationImage.ALERT_TRIANGLE,
                                                    topText = "No Playable Videos",
                                                    contentText = "Playlist files could not be found on disk",
                                                )
                                            )
                                        }
                                    },
                                )
                            )
                        }
                        add(
                            TextMenuItem(
                                title = "Add Video...",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    navigationNodeTraverser.navigateToNodeWithParameters(
                                        FileManagerScreen::class.java,
                                        FileManagerScreenOpenParameters(
                                            openMode = OpenMode.SELECT_FILE,
                                            fileFilter = Filter.Videos,
                                            onResult = { result ->
                                                if (result is FileManagerScreenResult.FileManagerScreenResultForSelectFile.FileSelected) {
                                                    playlistRepository.appendToPlaylist(currentFile, result.file)
                                                    reloadToken++
                                                }
                                            },
                                        ),
                                    )
                                },
                            )
                        )
                        if (entries.isNotEmpty()) {
                            add(
                                TextMenuItem(
                                    title = "Remove Video...",
                                    onClicked = {
                                        modalMenuService.closeSidePaneOverlay(true)
                                        openRemoveSidePane()
                                    },
                                )
                            )
                        }
                        add(
                            TextMenuItem(
                                title = "Rename Playlist...",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    modalMenuService.showKeyboard(
                                        type = Keyboard.KeyboardType.FULL,
                                        prefilled = currentFile.nameWithoutExtension,
                                        prompt = "Rename Playlist",
                                        onTextEntered = { entered ->
                                            val trimmed = entered.trim()
                                            if (trimmed.isNotEmpty()) {
                                                val renamed = playlistRepository.renamePlaylist(currentFile, trimmed)
                                                if (renamed != null) {
                                                    currentFile = renamed
                                                    reloadToken++
                                                }
                                            }
                                        },
                                    )
                                },
                            )
                        )
                        add(
                            TextMenuItem(
                                title = "Delete Playlist",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    playlistRepository.deletePlaylist(currentFile)
                                    loadedPlaylist.sourceKey?.let { resumeStore.clear(it) }
                                    navigationNodeTraverser.goBack()
                                },
                            )
                        )
                    },
                )
            }
        }

        ReorderableListScreen(
            header = "Playlist: ${currentFile.nameWithoutExtension}",
            smoothScrollContext = smoothScrollContext,
            inputItems = entries,
            inputItemViewFactory = { entry ->
                ReorderableListItemLabel(
                    title = entry.title ?: entry.file.name,
                    subtitle = entry.file.parentFile?.name,
                )
            },
            onNewlyOrderedInputItems = { reordered ->
                persistEntries(reordered)
            },
            onBackSelected = {
                navigationNodeTraverser.goBack()
            },
            newItemOptionProvider = {
                TextMenuItem(
                    title = "Playlist Actions...",
                    onClicked = { openActionsSidePane() },
                )
            },
        )
    }
}
