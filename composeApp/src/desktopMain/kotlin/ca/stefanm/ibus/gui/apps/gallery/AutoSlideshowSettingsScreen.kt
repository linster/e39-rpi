package ca.stefanm.ibus.gui.apps.gallery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenFolderSelectionResultHelper
import ca.stefanm.ibus.gui.apps.gallery.impl.AutoSlideshowSettings
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowMediaFilter
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowSettingsRepository
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowSortMode
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowTriggerMode
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.ConnectionSettingRow
import javax.inject.Inject

/**
 * Persistent settings screen for Automatic Photo-Frame / Screensaver Slideshow mode (#200).
 */
@ScreenDoc(
    screenName = "AutoSlideshowSettingsScreen",
    description = "Configures persistent automatic photo-frame and idle screensaver slideshow settings: root folders, recursion, trigger mode, interval, sort order, media filter, overlays, and screen-awake policy (#200).",
    navigatesTo = [
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "Browse & add slideshow folder"),
        ScreenDoc.NavigateTo(AutoSlideshowScreen::class, linkDescription = "Start Photo Frame"),
    ],
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class AutoSlideshowSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val settingsRepository: SlideshowSettingsRepository,
    private val folderSelectionResultHelper: FileManagerScreenFolderSelectionResultHelper,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "AutoSlideshowSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = AutoSlideshowSettingsScreen::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = { incoming ->
        val settings by settingsRepository.settings.collectAsState()
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val compact = machineType == MachineType.CARDPUTER_ZERO ||
            LocalDisplayMetrics.current.layoutClass == DisplayLayoutClass.COMPACT

        // If user returned from FileManagerScreen folder picker, add the chosen folder automatically
        val pickedFolder = folderSelectionResultHelper.parseSelectedFolder(incoming)
        LaunchedEffect(pickedFolder?.absolutePath) {
            if (pickedFolder != null) {
                val added = settingsRepository.addFolder(pickedFolder.absolutePath)
                notificationHub.postNotificationBackground(
                    Notification(
                        topText = if (added) "Added slideshow folder" else "Folder already listed",
                        contentText = pickedFolder.absolutePath,
                    )
                )
            }
        }

        val folderPreview = when {
            settings.rootFolders.isEmpty() -> "None"
            settings.rootFolders.size == 1 -> settings.rootFolders.first()
            else -> "${settings.rootFolders.first()} (+${settings.rootFolders.size - 1})"
        }

        val rows: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = buildList {
            fun addRow(label: String, value: String? = null, section: String? = null, onClick: () -> Unit) {
                add { allocatedIndex, currentIndex ->
                    ConnectionSettingRow(
                        label = label,
                        value = value,
                        sectionHeader = section,
                        isSelected = allocatedIndex == currentIndex,
                        compact = compact,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onClick() },
                    )
                }
            }

            addRow("Start Photo Frame Now", section = "Photo Frame") {
                AutoSlideshowScreen.open(navigationNodeTraverser)
            }
            addRow("Folders (${settings.rootFolders.size})", folderPreview, section = "Media Source") {
                openFoldersPane(settings)
            }
            addRow("Scan subdirectories", yesNo(settings.recursive)) {
                settingsRepository.update { it.copy(recursive = !it.recursive) }
            }
            addRow("Media filter", settings.mediaFilter.label) {
                openOptionPicker(
                    title = "Media Filter",
                    subtitle = "Choose which media files to include",
                    options = SlideshowMediaFilter.entries.map { it.label to it },
                    current = settings.mediaFilter,
                ) { picked ->
                    settingsRepository.update { it.copy(mediaFilter = picked) }
                }
            }
            addRow("Sort / Order", settings.sortMode.label) {
                openOptionPicker(
                    title = "Slide Order",
                    subtitle = "How discovered files are ordered",
                    options = SlideshowSortMode.entries.map { it.label to it },
                    current = settings.sortMode,
                ) { picked ->
                    settingsRepository.update { it.copy(sortMode = picked) }
                }
            }
            addRow("Slide duration", "${settings.slideDurationSeconds} s", section = "Timing & Trigger") {
                modalMenuService.showKeyboard(
                    type = Keyboard.KeyboardType.NUMERIC,
                    prefilled = settings.slideDurationSeconds.toString(),
                    prompt = "Slide duration (${AutoSlideshowSettings.MIN_SLIDE_SECONDS}..${AutoSlideshowSettings.MAX_SLIDE_SECONDS} s)",
                    onTextEntered = { entered ->
                        val v = entered.trim().toIntOrNull()
                        if (v == null || v !in AutoSlideshowSettings.MIN_SLIDE_SECONDS..AutoSlideshowSettings.MAX_SLIDE_SECONDS) {
                            postError("Invalid duration", "Enter ${AutoSlideshowSettings.MIN_SLIDE_SECONDS}..${AutoSlideshowSettings.MAX_SLIDE_SECONDS} seconds.")
                        } else {
                            settingsRepository.update { it.copy(slideDurationSeconds = v) }
                        }
                    },
                )
            }
            addRow("Trigger mode", settings.triggerMode.label) {
                openOptionPicker(
                    title = "Automatic Trigger",
                    subtitle = "When to launch photo-frame slideshow automatically",
                    options = SlideshowTriggerMode.entries.map { it.label to it },
                    current = settings.triggerMode,
                ) { picked ->
                    settingsRepository.update { it.copy(triggerMode = picked) }
                }
            }
            if (settings.triggerMode.idleScreensaverEnabled) {
                addRow("Idle timeout", "${settings.idleTimeoutMinutes} min") {
                    modalMenuService.showKeyboard(
                        type = Keyboard.KeyboardType.NUMERIC,
                        prefilled = settings.idleTimeoutMinutes.toString(),
                        prompt = "Idle timeout (${AutoSlideshowSettings.MIN_IDLE_MINUTES}..${AutoSlideshowSettings.MAX_IDLE_MINUTES} min)",
                        onTextEntered = { entered ->
                            val v = entered.trim().toIntOrNull()
                            if (v == null || v !in AutoSlideshowSettings.MIN_IDLE_MINUTES..AutoSlideshowSettings.MAX_IDLE_MINUTES) {
                                postError("Invalid timeout", "Enter ${AutoSlideshowSettings.MIN_IDLE_MINUTES}..${AutoSlideshowSettings.MAX_IDLE_MINUTES} minutes.")
                            } else {
                                settingsRepository.update { it.copy(idleTimeoutMinutes = v) }
                            }
                        },
                    )
                }
            }
            addRow("Rescan interval", "${settings.rescanIntervalSeconds} s") {
                modalMenuService.showKeyboard(
                    type = Keyboard.KeyboardType.NUMERIC,
                    prefilled = settings.rescanIntervalSeconds.toString(),
                    prompt = "Folder rescan interval (${AutoSlideshowSettings.MIN_RESCAN_SECONDS}..${AutoSlideshowSettings.MAX_RESCAN_SECONDS} s)",
                    onTextEntered = { entered ->
                        val v = entered.trim().toIntOrNull()
                        if (v == null || v !in AutoSlideshowSettings.MIN_RESCAN_SECONDS..AutoSlideshowSettings.MAX_RESCAN_SECONDS) {
                            postError("Invalid rescan interval", "Enter ${AutoSlideshowSettings.MIN_RESCAN_SECONDS}..${AutoSlideshowSettings.MAX_RESCAN_SECONDS} seconds.")
                        } else {
                            settingsRepository.update { it.copy(rescanIntervalSeconds = v) }
                        }
                    },
                )
            }
            addRow("Clock & date overlay", yesNo(settings.showClockOverlay), section = "Overlays & Power") {
                settingsRepository.update { it.copy(showClockOverlay = !it.showClockOverlay) }
            }
            addRow("Weather overlay", yesNo(settings.showWeatherOverlay)) {
                settingsRepository.update { it.copy(showWeatherOverlay = !it.showWeatherOverlay) }
            }
            addRow("Filename overlay", yesNo(settings.showFilenameOverlay)) {
                settingsRepository.update { it.copy(showFilenameOverlay = !it.showFilenameOverlay) }
            }
            addRow("Keep screen awake", yesNo(settings.keepScreenAwake)) {
                settingsRepository.update { it.copy(keepScreenAwake = !it.keepScreenAwake) }
            }
        }

        key(settings.triggerMode.idleScreensaverEnabled) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreenCustomViews(
                header = "Auto-Slideshow Settings",
                prependGoBackEntry = true,
                items = rows,
            )
        }
    }

    private fun openFoldersPane(settings: AutoSlideshowSettings) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Slideshow Folders",
                tag = "$TAG:Folders",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    InfoLabel("${settings.rootFolders.size} configured folder(s)")
                    InfoLabel("Recursive: ${yesNo(settings.recursive)}")
                },
                buttons = buildList {
                    add(
                        TextMenuItem("Browse Folder...") {
                            modalMenuService.closeSidePaneOverlay(true)
                            FileManagerScreen.openForFolderSelection(
                                navigationNodeTraverser,
                                filter = Filter.PicturesAndVideos,
                            )
                        }
                    )
                    add(
                        TextMenuItem("Enter Folder Path...") {
                            modalMenuService.closeSidePaneOverlay(true)
                            modalMenuService.showKeyboard(
                                type = Keyboard.KeyboardType.FULL,
                                prefilled = settings.rootFolders.firstOrNull() ?: AutoSlideshowSettings.DEFAULT_MEDIA_FOLDER,
                                prompt = "Folder path (e.g. /home/hmi/media)",
                                onTextEntered = { entered ->
                                    val path = entered.trim()
                                    if (path.isNotEmpty()) {
                                        settingsRepository.setSingleFolder(path)
                                    }
                                },
                            )
                        }
                    )
                    settings.rootFolders.forEach { folder ->
                        add(
                            TextMenuItem("Remove $folder") {
                                modalMenuService.closeSidePaneOverlay(true)
                                settingsRepository.removeFolder(folder)
                            }
                        )
                    }
                },
            )
        }
    }

    private fun <T> openOptionPicker(
        title: String,
        subtitle: String,
        options: List<Pair<String, T>>,
        current: T,
        onPicked: (T) -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = title,
                tag = "$TAG:Picker",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel(subtitle) },
                buttons = options.map { (label, value) ->
                    TextMenuItem(
                        title = if (value == current) "★ $label" else label,
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            onPicked(value)
                        },
                    )
                },
            )
        }
    }

    private fun postError(title: String, detail: String) {
        notificationHub.postNotificationBackground(
            Notification(
                image = Notification.NotificationImage.ALERT_TRIANGLE,
                topText = title,
                contentText = detail,
            )
        )
    }

    private fun yesNo(v: Boolean): String = if (v) "Yes" else "No"
}
