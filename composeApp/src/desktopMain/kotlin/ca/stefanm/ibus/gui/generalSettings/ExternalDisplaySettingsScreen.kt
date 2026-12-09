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
import ca.stefanm.ibus.gui.menu.display.DisplayMetricsRepository
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.hardwareDrivers.display.DisplayMode
import ca.stefanm.ibus.lib.hardwareDrivers.display.DisplayOutputPolicy
import ca.stefanm.ibus.lib.hardwareDrivers.display.DisplayOutputTarget
import ca.stefanm.ibus.lib.hardwareDrivers.display.ExternalDisplayRepository
import ca.stefanm.ibus.lib.hardwareDrivers.display.ExternalDisplayState
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "ExternalDisplaySettingsScreen",
    description = "CardputerZero HDMI TV output status, display policy (Auto/HDMI/LCD), and TV resolution selector (#150)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class ExternalDisplaySettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val externalDisplayRepository: ExternalDisplayRepository,
    private val displayMetricsRepository: DisplayMetricsRepository,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ExternalDisplaySettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val state by externalDisplayRepository.state.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            externalDisplayRepository.refresh()
        }

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            add("Active: ${state.activeOutput.label} (${state.activeResolutionLabel})" to {})
            add("HDMI Cable: ${if (state.hdmiConnected) "Connected" else "Not connected"}" to {})
            if (state.canSwitch) {
                add("Output Mode: ${state.policy.label}" to {
                    openPolicyPicker(state) { chosen ->
                        scope.launch {
                            externalDisplayRepository.setPolicy(chosen)
                                .onSuccess { syncPreviewIfFake(it) }
                                .onFailure { err ->
                                    notificationHub.postNotificationBackground(
                                        Notification(topText = "Display Error", contentText = err.message ?: "Failed to switch output")
                                    )
                                }
                        }
                    }
                })
                if (state.hdmiConnected || state.availableHdmiModes.isNotEmpty()) {
                    add("TV Resolution: ${state.activeResolutionLabel}" to {
                        openModePicker(state) { chosen ->
                            scope.launch {
                                externalDisplayRepository.setHdmiMode(chosen)
                                    .onSuccess { syncPreviewIfFake(it) }
                                    .onFailure { err ->
                                        notificationHub.postNotificationBackground(
                                            Notification(topText = "Display Error", contentText = err.message ?: "Failed to set mode")
                                        )
                                    }
                            }
                        }
                    })
                }
            } else {
                add("Display switching unavailable on this system" to {})
            }
            add("Refresh Status" to {
                scope.launch { externalDisplayRepository.refresh() }
            })
        }

        FullScreenMenu.OneColumnSmoothScreen(
            header = "HDMI / Display Output",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = "ExternalDisplaySettings",
            prependGoBackEntry = true,
            items = items,
        )
    }

    private fun syncPreviewIfFake(next: ExternalDisplayState) {
        if (!externalDisplayRepository.isFake) return
        val profile = when {
            next.activeOutput == DisplayOutputTarget.LCD -> DisplayProfile.CARDPUTER_ZERO
            next.activeWidthPx == 1920 && next.activeHeightPx == 1080 -> DisplayProfile.HDMI_1080P
            next.activeWidthPx == 1280 && next.activeHeightPx == 720 -> DisplayProfile.HDMI_720P
            else -> DisplayProfile.CUSTOM
        }
        val currentZoom = displayMetricsRepository.activeSettings.devZoom
        val targetZoom = if (profile == DisplayProfile.HDMI_1080P) {
            minOf(currentZoom, profile.defaultDevZoom)
        } else {
            currentZoom
        }
        displayMetricsRepository.setPreview(
            profile = profile,
            devZoom = targetZoom,
            customSize = next.activeWidthPx to next.activeHeightPx,
        )
    }

    private fun openPolicyPicker(
        state: ExternalDisplayState,
        onPick: (DisplayOutputPolicy) -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Output Mode",
                tag = "ExternalDisplayPolicy",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    SidePanelMenu.InfoLabel(
                        "Choose whether X/HMI uses an external HDMI TV when plugged in or stays on the built-in LCD.",
                        FontWeight.Normal,
                    )
                },
                buttons = DisplayOutputPolicy.entries.map { policy ->
                    val prefix = if (policy == state.policy) "★ " else ""
                    TextMenuItem(
                        title = "$prefix${policy.label}",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            onPick(policy)
                        },
                    )
                },
            )
        }
    }

    private fun openModePicker(
        state: ExternalDisplayState,
        onPick: (DisplayMode) -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "TV Resolution",
                tag = "ExternalDisplayMode",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    SidePanelMenu.InfoLabel(
                        "Pick HDMI output resolution for TV presentation.",
                        FontWeight.Normal,
                    )
                },
                buttons = state.availableHdmiModes.map { mode ->
                    val active = mode.width == state.activeWidthPx && mode.height == state.activeHeightPx
                    val prefix = if (active) "★ " else ""
                    TextMenuItem(
                        title = "$prefix${mode.label}",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            onPick(mode)
                        },
                    )
                },
            )
        }
    }
}
