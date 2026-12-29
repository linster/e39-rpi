package ca.stefanm.ibus.gui.menu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.archiver.ArchiverHomeScreen
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicPlayerScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerAppHomeScreen
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.MainMenusScreenDocPartition
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.apps.gallery.SlideShowAppHomeScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichClientHomeScreen
import ca.stefanm.ibus.gui.apps.photoBooth.PhotoBoothScreen
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CameraRepository
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderHomeScreen
import ca.stefanm.ibus.gui.apps.weather.WeatherAppHomeScreen
import ca.stefanm.ibus.gui.audio.NowPlayingMenu
import ca.stefanm.ibus.gui.chat.screens.ChatAppHomeScreen
import ca.stefanm.ibus.gui.generalSettings.SettingsRootMenu
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.security.HmiLockManager
import ca.stefanm.ibus.gui.security.LockCheckScreen
import ca.stefanm.ibus.gui.pim.calendar.CalendarScreen
import ca.stefanm.ibus.gui.pim.contacts.views.ContactsScreen
import ca.stefanm.ibus.gui.pim.email.views.MailScreen
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "SnootPhoneMainMenu",
    description = "A main menu that is meant for 'app' usage, not strictly in the BMW",
    navigatesTo = [
        ScreenDoc.NavigateTo(MapScreen::class, linkDescription = "GPS-Navigation"),
        ScreenDoc.NavigateTo(ChatAppHomeScreen::class, linkDescription = "Matrix Chat"),
        ScreenDoc.NavigateTo(CalendarScreen::class, linkDescription = "Calendar"),
        ScreenDoc.NavigateTo(MailScreen::class, linkDescription = "Mail"),
        ScreenDoc.NavigateTo(ContactsScreen::class, linkDescription = "Contacts"),
        ScreenDoc.NavigateTo(NowPlayingMenu::class, linkDescription = "Now Playing"),
        ScreenDoc.NavigateTo(MusicPlayerScreen::class, linkDescription = "Music Player"),
        ScreenDoc.NavigateTo(PdfViewerScreen::class, linkDescription = "PDF Viewer"),
        ScreenDoc.NavigateTo(HyperTextExplorerScreen::class, linkDescription = "HyperText Explorer"),
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "File Manager"),
        ScreenDoc.NavigateTo(ArchiverHomeScreen::class, linkDescription = "File Archiver"),
        ScreenDoc.NavigateTo(VideoPlayerAppHomeScreen::class, linkDescription = "Video Player"),
        ScreenDoc.NavigateTo(SlideShowAppHomeScreen::class, linkDescription = "Slideshow"),
        ScreenDoc.NavigateTo(PhotoBoothScreen::class, linkDescription = "Photo Booth"),
        ScreenDoc.NavigateTo(ImmichClientHomeScreen::class, linkDescription = "Immich"),
        ScreenDoc.NavigateTo(WeatherAppHomeScreen::class, linkDescription = "Weather"),
        ScreenDoc.NavigateTo(NewsreaderHomeScreen::class, linkDescription = "Newsreader"),
        ScreenDoc.NavigateTo(SettingsRootMenu::class, linkDescription = "Settings"),
        ScreenDoc.NavigateTo(LockCheckScreen::class, linkDescription = "Lock Now / Unlock HMI"),
    ]
)
@MainMenusScreenDocPartition
@AutoDiscover
class SnootPhoneMainMenu @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,

    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
    private val cameraRepository: CameraRepository,
    private val hmiLockManager: HmiLockManager,
    private val notificationHub: NotificationHub,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = SnootPhoneMainMenu::class.java

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = {
        val platform = remember {
            E39Config.CarPlatformConfigSpec.toCarPlatformConfiguration(configurationStorage.config)
        }
        val lockEnabled = hmiLockManager.lockEnabled.collectAsState().value
        val isLocked = hmiLockManager.isLocked.collectAsState().value
        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            add("GPS-Navigation" to { navigateToNode(MapScreen::class.java) })
            add("Matrix Chat" to { navigateToNode(ChatAppHomeScreen::class.java) })
            if (platform.machineType.hasPim) {
                add("Calendar" to { navigateToNode(CalendarScreen::class.java) })
                add("Mail" to { navigateToNode(MailScreen::class.java) })
                add("Contacts" to { navigateToNode(ContactsScreen::class.java) })
            }
            add("Now Playing" to { navigateToNode(NowPlayingMenu::class.java) })
            add("Music Player" to { navigateToNode(MusicPlayerScreen::class.java) })
            add("PDF Viewer" to { navigateToNode(PdfViewerScreen::class.java) })
            add("HyperText Explorer" to { navigateToNode(HyperTextExplorerScreen::class.java) })
            add("File Manager" to { FileManagerScreen.openForBrowsing(navigationNodeTraverser) })
            add("File Archiver" to { navigateToNode(ArchiverHomeScreen::class.java) })
            add("Video Player" to { navigateToNode(VideoPlayerAppHomeScreen::class.java) })
            add("Slideshow" to { navigateToNode(SlideShowAppHomeScreen::class.java) })
            if (platform.machineType == ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType.CARDPUTER_ZERO ||
                cameraRepository.hasAnyCamera()
            ) {
                add("Photo Booth" to { navigateToNode(PhotoBoothScreen::class.java) })
            }
            add("Immich" to { navigateToNode(ImmichClientHomeScreen::class.java) })
            add("Weather" to { navigateToNode(WeatherAppHomeScreen::class.java) })
            add("Newsreader" to { navigateToNode(NewsreaderHomeScreen::class.java) })
            add("Settings" to { navigateToNode(SettingsRootMenu::class.java) })
            if (lockEnabled) {
                if (isLocked) {
                    add("Unlock HMI..." to { navigateToNode(LockCheckScreen::class.java) })
                } else {
                    add("Lock Now" to {
                        hmiLockManager.lockNow()
                        notificationHub.postNotificationBackground(
                            Notification(
                                Notification.NotificationImage.NONE,
                                "HMI Locked",
                                "Sensitive screens are now locked",
                            )
                        )
                        navigateToNode(LockCheckScreen::class.java)
                    })
                }
            }
        }

        key(lockEnabled, isLocked) {
            FullScreenMenu.OneColumnSmoothScreen(
                header = "Snoot phone main menu",
                knobListenerService = knobListenerServiceMain,
                logger = logger,
                navigationNodeTraverser = navigationNodeTraverser,
                logTag = "SnootPhoneMainMenu",
                prependGoBackEntry = false,
                items = items,
            )
        }
    }
}