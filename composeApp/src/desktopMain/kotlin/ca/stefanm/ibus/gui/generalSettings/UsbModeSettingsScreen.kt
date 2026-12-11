package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.font.FontWeight
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.hardwareDrivers.usb.UsbModeRepository
import ca.stefanm.ibus.lib.hardwareDrivers.usb.UsbPortMode
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "UsbModeSettingsScreen",
    description = "CardputerZero USB-C Host / USB Ethernet (SSH & SFTP) mode switcher (#144)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class UsbModeSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val usbModeRepository: UsbModeRepository,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "UsbModeSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = UsbModeSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val status by usbModeRepository.status.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            usbModeRepository.refresh()
        }

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            val simulatedSuffix = if (status.simulated) " (sim)" else ""
            add("Active: ${status.mode.label}$simulatedSuffix" to {})
            if (status.mode == UsbPortMode.GADGET_ETHERNET) {
                val ipAddress = status.usb0Ip
                if (ipAddress != null) {
                    add("USB Ethernet IP: $ipAddress" to {})
                    add("SSH / SFTP: hmi@$ipAddress" to {})
                } else {
                    add("USB Ethernet IP: pending (NetworkManager)" to {})
                }
            }
            add("VBUS 5V Power: ${if (status.vbus5vEnabled) "On" else "Off"}" to {})

            if (!usbModeRepository.canChange()) {
                add("Can't be changed on this system" to {})
            } else {
                UsbPortMode.entries.forEach { target ->
                    val prefix = if (target == status.mode) "★ " else ""
                    add("$prefix${target.label}" to {
                        if (target != status.mode) {
                            openSwitchConfirmation(current = status.mode, target = target) {
                                scope.launch { applyMode(target) }
                            }
                        }
                    })
                }
            }
            add("Refresh Status" to {
                scope.launch { usbModeRepository.refresh() }
            })
        }

        key(status.mode, status.usb0Ip, status.vbus5vEnabled, usbModeRepository.canChange()) {
            FullScreenMenu.OneColumnSmoothScreen(
                header = "USB Mode",
                knobListenerService = knobListenerServiceMain,
                logger = logger,
                navigationNodeTraverser = navigationNodeTraverser,
                logTag = TAG,
                prependGoBackEntry = true,
                items = items,
            )
        }
    }

    private fun openSwitchConfirmation(
        current: UsbPortMode,
        target: UsbPortMode,
        onConfirm: () -> Unit,
    ) {
        val message = if (current == UsbPortMode.GADGET_ETHERNET) {
            "Switching away from USB Ethernet will drop any active USB SSH sessions."
        } else {
            "Switch USB-C port to ${target.label}? Attached USB Host peripherals will disconnect."
        }
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            // Cancel MUST be first so default knob selection never drops an active USB link.
            SidePanelMenu.SidePanelMenu(
                title = "Switch USB Mode?",
                text = {
                    SidePanelMenu.InfoLabel(message, FontWeight.Normal)
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Cancel",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    ),
                    TextMenuItem(
                        title = "Confirm Switch",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            onConfirm()
                        },
                    ),
                ),
            )
        }
    }

    private suspend fun applyMode(target: UsbPortMode) {
        usbModeRepository.setMode(target).fold(
            onSuccess = { next ->
                val detail = next.usb0Ip?.let { "IP $it" } ?: next.mode.label
                notificationHub.postNotificationBackground(
                    Notification(
                        image = Notification.NotificationImage.NONE,
                        topText = "USB Mode Updated",
                        contentText = detail,
                    )
                )
            },
            onFailure = { error ->
                notificationHub.postNotificationBackground(
                    Notification(
                        image = Notification.NotificationImage.ALERT_OCTAGON,
                        topText = "USB Mode Failed",
                        contentText = error.message ?: error.toString(),
                    )
                )
            },
        )
    }
}
