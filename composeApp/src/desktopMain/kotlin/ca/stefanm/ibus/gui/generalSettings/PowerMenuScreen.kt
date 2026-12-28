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
import ca.stefanm.ibus.gui.security.HmiLockManager
import ca.stefanm.ibus.gui.security.LockCheckScreen
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.system.PowerAction
import ca.stefanm.ibus.lib.system.SystemPowerController
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "PowerMenuScreen",
    description = "Power menu (Power Off, Reboot, Restart HMI) with Cancel-default confirmation panes (#143)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class PowerMenuScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val systemPowerController: SystemPowerController,
    private val hmiLockManager: HmiLockManager,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "PowerMenuScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = PowerMenuScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val capabilities by systemPowerController.capabilities.collectAsState()
        val lockEnabled by hmiLockManager.lockEnabled.collectAsState()
        val isLocked by hmiLockManager.isLocked.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            systemPowerController.refreshCapabilities()
        }

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            if (lockEnabled && !isLocked) {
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
            if (capabilities.canPowerControl) {
                add("Power Off" to {
                    openConfirmationPane(
                        action = PowerAction.POWEROFF,
                        prompt = "Shut down the device cleanly?",
                        progressTitle = "Powering off...",
                        progressText = "Shutting down system",
                        onConfirm = { scope.launch { runPowerAction(PowerAction.POWEROFF) } },
                    )
                })
                add("Reboot" to {
                    openConfirmationPane(
                        action = PowerAction.REBOOT,
                        prompt = "Restart the device now?",
                        progressTitle = "Rebooting...",
                        progressText = "Restarting system",
                        onConfirm = { scope.launch { runPowerAction(PowerAction.REBOOT) } },
                    )
                })
            } else {
                add("Power Off (Unavailable)" to {
                    notifyUnavailable("Power Off")
                })
                add("Reboot (Unavailable)" to {
                    notifyUnavailable("Reboot")
                })
            }

            if (capabilities.canRestartHmi) {
                add("Restart HMI" to {
                    openConfirmationPane(
                        action = PowerAction.RESTART_HMI,
                        prompt = "Restart the HMI application?",
                        progressTitle = "Restarting HMI...",
                        progressText = "Reloading HMI service",
                        onConfirm = { scope.launch { runPowerAction(PowerAction.RESTART_HMI) } },
                    )
                })
            } else {
                add("Restart HMI (Unavailable)" to {
                    notifyUnavailable("Restart HMI")
                })
            }

            if (!capabilities.canPowerControl && !capabilities.canRestartHmi) {
                add("Unavailable on this system" to {})
            }
        }

        key(capabilities, lockEnabled, isLocked) {
            FullScreenMenu.OneColumnSmoothScreen(
                header = "Power",
                knobListenerService = knobListenerServiceMain,
                logger = logger,
                navigationNodeTraverser = navigationNodeTraverser,
                logTag = TAG,
                prependGoBackEntry = true,
                items = items,
            )
        }
    }

    private fun openConfirmationPane(
        action: PowerAction,
        prompt: String,
        progressTitle: String,
        progressText: String,
        onConfirm: () -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            // Cancel MUST be the first item so default knob focus never triggers poweroff/reboot.
            SidePanelMenu.SidePanelMenu(
                title = "${action.label}?",
                text = {
                    SidePanelMenu.InfoLabel(prompt, FontWeight.Medium)
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Cancel",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                        }
                    ),
                    TextMenuItem(
                        title = "Confirm ${action.label}",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            notificationHub.postNotificationBackground(
                                Notification(
                                    image = Notification.NotificationImage.ALERT_TRIANGLE,
                                    topText = progressTitle,
                                    contentText = progressText,
                                )
                            )
                            onConfirm()
                        }
                    ),
                )
            )
        }
    }

    private suspend fun runPowerAction(action: PowerAction) {
        val result = when (action) {
            PowerAction.POWEROFF -> systemPowerController.poweroff()
            PowerAction.REBOOT -> systemPowerController.reboot()
            PowerAction.RESTART_HMI -> systemPowerController.restartHmi()
        }
        result.onFailure { err ->
            notificationHub.postNotificationBackground(
                Notification(
                    image = Notification.NotificationImage.ALERT_OCTAGON,
                    topText = "${action.label} failed",
                    contentText = err.message ?: err.toString(),
                )
            )
        }
    }

    private fun notifyUnavailable(actionLabel: String) {
        notificationHub.postNotificationBackground(
            Notification(
                image = Notification.NotificationImage.NONE,
                topText = "$actionLabel unavailable",
                contentText = "Unavailable on this system",
            )
        )
    }
}
