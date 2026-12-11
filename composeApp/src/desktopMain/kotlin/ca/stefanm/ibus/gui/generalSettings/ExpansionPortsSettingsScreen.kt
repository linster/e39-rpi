package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.CheckBoxMenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortSwitch
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortsRepository
import kotlinx.coroutines.launch
import javax.inject.Inject

@ScreenDoc(
    screenName = "ExpansionPortsSettingsScreen",
    description = "CardputerZero Grove & 14-pin EXT header 5V power and function-mux toggles (#148)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class ExpansionPortsSettingsScreen @Inject constructor(
    private val notificationHub: NotificationHub,
    private val expansionPortsRepository: ExpansionPortsRepository,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ExpansionPortsSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ExpansionPortsSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val state by expansionPortsRepository.state.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            expansionPortsRepository.refresh()
        }

        val items: List<MenuItem> = buildList {
            if (state.available.isEmpty()) {
                add(TextMenuItem("Unavailable on this system", isSelectable = false, onClicked = {}))
            } else {
                ExpansionPortSwitch.entries.forEach { portSwitch ->
                    if (state.isAvailable(portSwitch)) {
                        add(
                            CheckBoxMenuItem(
                                title = portSwitch.label,
                                isChecked = state.isEnabled(portSwitch),
                                onCheckChanged = { checked ->
                                    scope.launch {
                                        expansionPortsRepository.setEnabled(portSwitch, checked).onFailure { error ->
                                            notificationHub.postNotificationBackground(
                                                Notification(
                                                    image = Notification.NotificationImage.ALERT_TRIANGLE,
                                                    topText = "${portSwitch.label} failed",
                                                    contentText = error.message ?: error.toString(),
                                                )
                                            )
                                        }
                                    }
                                },
                            )
                        )
                    } else {
                        add(TextMenuItem("${portSwitch.label}: Unavailable", isSelectable = false, onClicked = {}))
                    }
                }
            }
            add(TextMenuItem("Refresh Status", onClicked = {
                scope.launch { expansionPortsRepository.refresh() }
            }))
        }

        key(state) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Expansion Ports",
                prependGoBackEntry = true,
                items = items,
            )
        }
    }
}
