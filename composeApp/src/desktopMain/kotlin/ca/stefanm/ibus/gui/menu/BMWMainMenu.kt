package ca.stefanm.ibus.gui.menu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicPlayerScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerAppHomeScreen
import ca.stefanm.ibus.gui.pim.calendar.CalendarScreen
import ca.stefanm.ibus.gui.pim.email.repo.api.MailFormat
import ca.stefanm.ibus.gui.pim.email.repo.api.MailboxListRepo
import ca.stefanm.ibus.gui.pim.contacts.views.ContactsScreen
import ca.stefanm.ibus.gui.pim.email.views.MailScreen
import ca.stefanm.ibus.car.bordmonitor.screenControl.ScreenPowerWriter
import ca.stefanm.ibus.gui.audio.NowPlayingMenu
import ca.stefanm.ibus.gui.chat.screens.ChatAppHomeScreen
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.generalSettings.SettingsRootMenu
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.lib.hardwareDrivers.pico.PicoScreenStatusManager
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.gui.docs.MainMenusScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.security.HmiLockManager
import ca.stefanm.ibus.gui.security.LockCheckScreen
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@ScreenDoc(
    screenName = "BMWMainMenu",
    description = "The main menu of the HMI",
    navigatesTo = [
        ScreenDoc.NavigateTo(MapScreen::class, linkDescription = "GPS-Navigation"),
        ScreenDoc.NavigateTo(ChatAppHomeScreen::class, linkDescription = "Matrix Chat"),
        ScreenDoc.NavigateTo(CalendarScreen::class, linkDescription = "Calendar"),
        ScreenDoc.NavigateTo(MailScreen::class, linkDescription = "Mail"),
        ScreenDoc.NavigateTo(ContactsScreen::class, linkDescription = "Contacts"),
        ScreenDoc.NavigateTo(NowPlayingMenu::class, linkDescription = "Now Playing"),
        ScreenDoc.NavigateTo(MusicPlayerScreen::class, linkDescription = "Music Player"),
        ScreenDoc.NavigateTo(PdfViewerScreen::class, linkDescription = "PdfViewer"),
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "File manager"),
        ScreenDoc.NavigateTo(SnootPhoneMainMenu::class, linkDescription = "More Apps..."),
        ScreenDoc.NavigateTo(SettingsRootMenu::class, linkDescription = "Settings"),
        ScreenDoc.NavigateTo(LockCheckScreen::class, linkDescription = "Lock Now / Unlock HMI"),
        ScreenDoc.NavigateTo(VideoPlayerAppHomeScreen::class, linkDescription = "Video Player"),
    ]
)
@ScreenDoc.AllowsGoRoot
@MainMenusScreenDocPartition
@AutoDiscover
class BMWMainMenu @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val picoScreenStatusManager: PicoScreenStatusManager,
    private val screenPowerWriter: ScreenPowerWriter,
    private val mailboxListRepo: MailboxListRepo,
    private val configurationStorage: ConfigurationStorage,
    private val hmiLockManager: HmiLockManager,
    private val notificationHub: NotificationHub,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = BMWMainMenu::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {

            BmwSingleLineHeader("Main Menu")

            val unreadMail = remember { mailboxListRepo.unreadInboxCount() }.collectAsState(0L).value
            val lockEnabled = hmiLockManager.lockEnabled.collectAsState().value
            val isLocked = hmiLockManager.isLocked.collectAsState().value

            // What this machine type has (MachineType): no PIM items without the
            // PIM bridge, no "Back to BMW" without a Pico.
            val platform = remember {
                E39Config.CarPlatformConfigSpec.toCarPlatformConfiguration(configurationStorage.config)
            }

            val nwItems = listOf(
                TextMenuItem(
                    title = "GPS-Navigation",
                    onClicked = { navigationNodeTraverser.navigateToNode(MapScreen::class.java) }
                ),
                TextMenuItem(
                    title = "Matrix Chat",
                    onClicked = { navigationNodeTraverser.navigateToNode(ChatAppHomeScreen::class.java)}
                ),
            ) + if (!platform.machineType.hasPim) emptyList() else listOf(
                TextMenuItem(
                    title = "Calendar",
                    onClicked = { navigationNodeTraverser.navigateToNode(CalendarScreen::class.java)}
                ),
                TextMenuItem(
                    title = if (unreadMail > 0) "Mail (${MailFormat.unreadBadge(unreadMail)})" else "Mail",
                    onClicked = { navigationNodeTraverser.navigateToNode(MailScreen::class.java) }
                ),
                TextMenuItem(
                    title = "Contacts",
                    onClicked = { navigationNodeTraverser.navigateToNode(ContactsScreen::class.java) }
                )
            )
            val neItems = listOf<MenuItem>(
                TextMenuItem(
                    title = "Now Playing",
                    onClicked = {
                        navigationNodeTraverser.navigateToNode(
                            NowPlayingMenu::class.java
                        )
                    }
                ),
                TextMenuItem(
                    title = "Music Player",
                    onClicked = {
                        navigationNodeTraverser.navigateToNode(
                            MusicPlayerScreen::class.java
                        )
                    }
                ),
                TextMenuItem(
                    title = "PdfViewer",
                    onClicked = {
                        navigationNodeTraverser.navigateToNode(PdfViewerScreen::class.java)
                    }
                ),
                TextMenuItem(
                    title = "File manager",
                    onClicked = {
                        FileManagerScreen.openForBrowsing(navigationNodeTraverser)
                    }
                )
            )

            val swItems = listOf(
                TextMenuItem(
                    title = "More Apps...",
                    onClicked = { navigationNodeTraverser.navigateToNode(SnootPhoneMainMenu::class.java) }
                ),
                TextMenuItem(
                    title = "Settings",
                    onClicked = { navigationNodeTraverser.navigateToNode(SettingsRootMenu::class.java) }
                ),
            ) + if (!lockEnabled) emptyList() else listOf(
                if (isLocked) {
                    TextMenuItem(
                        title = "Unlock HMI...",
                        onClicked = { navigationNodeTraverser.navigateToNode(LockCheckScreen::class.java) }
                    )
                } else {
                    TextMenuItem(
                        title = "Lock Now",
                        onClicked = {
                            hmiLockManager.lockNow()
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.NONE,
                                    "HMI Locked",
                                    "Sensitive screens are now locked",
                                )
                            )
                            navigationNodeTraverser.navigateToNode(LockCheckScreen::class.java)
                        }
                    )
                }
            )
            val scope = rememberCoroutineScope()
            val seItems = listOf(
                TextMenuItem(
                    title = "Video Player",
                    onClicked = {
                        navigationNodeTraverser.navigateToNode(
                            VideoPlayerAppHomeScreen::class.java
                        )
                    }
                ),
//                TextMenuItem(
//                    title = "Screen Off",
//                    onClicked = {
//                        scope.launch {
//                            screenPowerWriter.turnScreenOff()
//                        }
//                    }
//                ),
            ) + if (!platform.hasPico) emptyList() else listOf(
                TextMenuItem(
                    title = "Back to BMW",
                    onClicked = {
                        scope.launch {
                            picoScreenStatusManager.goBackToBmw()
                        }
                    }
                )
            )

            // The knob's menu keeps the labels it started with (listenForKnob):
            // rebuild it when the unread count or lock state changes.
            key(unreadMail, lockEnabled, isLocked) {
                Box(Modifier.wrapContentWidth().fillMaxSize()) {
                    FullScreenMenu.TwoColumnFillFromCorners(
                        nw = nwItems,
                        ne = neItems,
                        sw = swItems,
                        se = seItems
                    )
                }
            }
        }
    }
}