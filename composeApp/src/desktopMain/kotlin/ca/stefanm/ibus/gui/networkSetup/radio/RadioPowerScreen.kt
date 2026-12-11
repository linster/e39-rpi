package ca.stefanm.ibus.gui.networkSetup.radio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.NetworkScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.CheckBoxMenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.system.radio.RadioPowerRepository
import kotlinx.coroutines.launch
import javax.inject.Inject

@ScreenDoc(
    screenName = "RadioPowerScreen",
    description = "CardputerZero Wi-Fi radio, Bluetooth radio, and Airplane Mode power toggles (#149)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@NetworkScreenDocPartition
@AutoDiscover
class RadioPowerScreen @Inject constructor(
    private val notificationHub: NotificationHub,
    private val radioPowerRepository: RadioPowerRepository,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "RadioPowerScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = RadioPowerScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val state by radioPowerRepository.state.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            radioPowerRepository.refresh()
        }

        val items: List<MenuItem> = buildList {
            if (state.hasAnyRadio) {
                add(
                    CheckBoxMenuItem(
                        title = "Airplane Mode",
                        isChecked = state.isAirplaneMode,
                        onCheckChanged = { checked ->
                            scope.launch {
                                radioPowerRepository.setAirplaneMode(checked).onFailure { error ->
                                    notifyFailure("Airplane Mode", error)
                                }
                            }
                        },
                    )
                )
            }
            if (state.wifiAvailable) {
                add(
                    CheckBoxMenuItem(
                        title = "Wi-Fi Radio",
                        isChecked = state.wifiEnabled,
                        onCheckChanged = { checked ->
                            scope.launch {
                                radioPowerRepository.setWifiEnabled(checked).onFailure { error ->
                                    notifyFailure("Wi-Fi Radio", error)
                                }
                            }
                        },
                    )
                )
            } else {
                add(TextMenuItem("Wi-Fi: Unavailable", isSelectable = false, onClicked = {}))
            }

            if (state.bluetoothAvailable) {
                add(
                    CheckBoxMenuItem(
                        title = "Bluetooth Radio",
                        isChecked = state.bluetoothEnabled,
                        onCheckChanged = { checked ->
                            scope.launch {
                                radioPowerRepository.setBluetoothEnabled(checked).onFailure { error ->
                                    notifyFailure("Bluetooth Radio", error)
                                }
                            }
                        },
                    )
                )
            } else {
                add(TextMenuItem("Bluetooth: Unavailable", isSelectable = false, onClicked = {}))
            }

            add(TextMenuItem("Refresh Status", onClicked = {
                scope.launch { radioPowerRepository.refresh() }
            }))
        }

        key(state) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Radio Power / Airplane",
                prependGoBackEntry = true,
                items = items,
            )
        }
    }

    private fun notifyFailure(what: String, error: Throwable) {
        notificationHub.postNotificationBackground(
            Notification(
                image = Notification.NotificationImage.ALERT_TRIANGLE,
                topText = "$what not changed",
                contentText = error.message ?: error.toString(),
            )
        )
    }
}
