package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryCalibrationDriver
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryDiagnosticsLabels
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryRepository
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "BatteryDiagnosticsScreen",
    description = "CardputerZero live battery telemetry diagnostics and optional BQ27220 fuel-gauge calibration (#151)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class BatteryDiagnosticsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val batteryRepository: BatteryRepository,
    private val calibrationDriver: BatteryCalibrationDriver,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "BatteryDiagnosticsScreen"
        const val REFRESH_INTERVAL_MS = 3_000L
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = BatteryDiagnosticsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val status by batteryRepository.status.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            if (!batteryRepository.isFake) {
                while (isActive) {
                    batteryRepository.refresh()
                    delay(REFRESH_INTERVAL_MS)
                }
            } else {
                batteryRepository.refresh()
            }
        }

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            add(BatteryDiagnosticsLabels.chargeLine(status) to {})
            add(BatteryDiagnosticsLabels.electricalLine(status) to {})
            add(BatteryDiagnosticsLabels.tempAndHealthLine(status) to {})
            add(BatteryDiagnosticsLabels.capacityLine(status) to {})
            add(BatteryDiagnosticsLabels.cyclesAndTechLine(status) to {})
            add(BatteryDiagnosticsLabels.deviceLine(status) to {})
            if (calibrationDriver.isSupported(status)) {
                add("Fuel Gauge Calibration..." to {
                    openCalibrationConfirm {
                        scope.launch {
                            calibrationDriver.runCalibration()
                                .onSuccess { msg ->
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            image = Notification.NotificationImage.NONE,
                                            topText = "Calibration Complete",
                                            contentText = msg,
                                        )
                                    )
                                }
                                .onFailure { err ->
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            image = Notification.NotificationImage.ALERT_OCTAGON,
                                            topText = "Calibration Failed",
                                            contentText = err.message ?: err.toString(),
                                        )
                                    )
                                }
                        }
                    }
                })
            } else {
                add("Calibration: Not supported on this battery" to {})
            }
            add("Refresh" to {
                scope.launch { batteryRepository.refresh() }
            })
        }

        FullScreenMenu.OneColumnSmoothScreen(
            header = "Battery",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = TAG,
            prependGoBackEntry = true,
            items = items,
        )
    }

    private fun openCalibrationConfirm(onConfirm: () -> Unit) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Calibrate BQ27220?",
                text = {
                    SidePanelMenu.InfoLabel(
                        "Runs coulomb-counter & board offset calibration on the BQ27220 fuel gauge.",
                        FontWeight.Normal,
                    )
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Cancel",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    ),
                    TextMenuItem(
                        title = "Run Calibration",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            onConfirm()
                        },
                    ),
                ),
            )
        }
    }
}
