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
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightRepository
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutOption
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "BacklightSettingsScreen",
    description = "CardputerZero hardware PWM backlight brightness, idle screen timeout, and media wake-lock settings (#145)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class BacklightSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val backlightRepository: BacklightRepository,
    private val screenTimeoutController: ScreenTimeoutController,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "BacklightSettingsScreen"
        val BRIGHTNESS_SLIDER_RANGE: IntProgression = 5..100 step 5

        fun snapToSliderStep(percent: Int): Int =
            (((percent.coerceIn(5, 100) + 2) / 5) * 5).coerceIn(5, 100)
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = BacklightSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val backlightState by backlightRepository.state.collectAsState()
        val keepAwakeMedia by screenTimeoutController.keepScreenOnDuringMedia.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            backlightRepository.refresh()
        }

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            val currentBacklightState = backlightState
            if (currentBacklightState != null && backlightRepository.canControl()) {
                add("Brightness: ${currentBacklightState.percent}%" to {
                    val startPercent = snapToSliderStep(currentBacklightState.percent)
                    modalMenuService.showIntSlider(
                        initialValue = startPercent,
                        validItems = BRIGHTNESS_SLIDER_RANGE,
                        hintText = "Backlight",
                        onCurrentValueChanged = { percent ->
                            scope.launch {
                                backlightRepository.setPercent(percent, persist = true).onFailure { error ->
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            image = Notification.NotificationImage.ALERT_TRIANGLE,
                                            topText = "Backlight Error",
                                            contentText = error.message ?: error.toString(),
                                        )
                                    )
                                }
                            }
                        },
                    )
                })
                add("Screen Timeout: ${ScreenTimeoutOption.formatSeconds(currentBacklightState.timeoutSeconds)}" to {
                    openTimeoutPicker(currentBacklightState.timeoutSeconds)
                })
                add("Keep screen on (video/slideshow): ${if (keepAwakeMedia) "On" else "Off"}" to {
                    screenTimeoutController.setKeepScreenOnDuringMedia(!keepAwakeMedia)
                })
                currentBacklightState.deviceName?.let { deviceName ->
                    add("Device: $deviceName (${currentBacklightState.rawBrightness}/${currentBacklightState.maxBrightness})" to {})
                }
            } else {
                add("Hardware backlight unavailable on this system" to {})
                add("Screen Timeout: ${ScreenTimeoutOption.formatSeconds(currentBacklightState?.timeoutSeconds ?: 0)}" to {
                    openTimeoutPicker(currentBacklightState?.timeoutSeconds ?: 0)
                })
                add("Refresh" to {
                    scope.launch { backlightRepository.refresh() }
                })
            }
        }

        FullScreenMenu.OneColumnSmoothScreen(
            header = "Backlight & Timeout",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = TAG,
            prependGoBackEntry = true,
            items = items,
        )
    }

    private fun openTimeoutPicker(currentSeconds: Int) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Screen Timeout",
                tag = "BacklightTimeoutPicker",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    SidePanelMenu.InfoLabel(
                        "Dim and turn off the backlight after idle inactivity. First press wakes the screen.",
                        FontWeight.Normal,
                    )
                },
                buttons = ScreenTimeoutOption.entries.map { option ->
                    val prefix = if (option.seconds == currentSeconds) "★ " else ""
                    TextMenuItem(
                        title = "$prefix${option.label}",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            screenTimeoutController.setTimeoutSeconds(option.seconds)
                        },
                    )
                },
            )
        }
    }
}
