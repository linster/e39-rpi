package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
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
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BlankingTimeoutPreset
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.KeepAwakeWindow
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.SurfaceRtBlankingPolicy
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.SurfaceRtBlankingPolicyRepository
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryChargeState
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryRepository
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryStatus
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import javax.inject.Inject
import javax.inject.Named
import kotlin.time.Clock

/**
 * Surface RT thin-client screen blanking policy screen.
 *
 * Allows independent idle dim/blank timeouts on Battery vs AC power, plus scheduled AC-only
 * keep-awake time windows (defaulting to Breakfast, Lunch, and Dinner) so a wall- or fridge-mounted
 * tablet stays lit during meals without running all night and risking LCD burn-in.
 */
@ScreenDoc(
    screenName = "SurfaceRtBlankingPolicyScreen",
    description = "Surface RT screen blanking policy for Battery and AC power, including scheduled AC keep-awake windows (Breakfast, Lunch, Dinner)",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class SurfaceRtBlankingPolicyScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @param:Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val configurationStorage: ConfigurationStorage,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val policyRepository: SurfaceRtBlankingPolicyRepository,
    private val batteryRepository: BatteryRepository,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "SurfaceRtBlankingPolicyScreen"

        val ACTIVE_BRIGHTNESS_RANGE: IntProgression =
            SurfaceRtBlankingPolicy.MIN_ACTIVE_BRIGHTNESS_PCT..SurfaceRtBlankingPolicy.MAX_ACTIVE_BRIGHTNESS_PCT step 5
        val DIM_BRIGHTNESS_RANGE: IntProgression =
            SurfaceRtBlankingPolicy.MIN_DIM_BRIGHTNESS_PCT..SurfaceRtBlankingPolicy.MAX_DIM_BRIGHTNESS_PCT step 5

        internal data class QuickWindowPreset(
            val label: String,
            val startMinutes: Int,
            val endMinutes: Int,
        )

        internal val QUICK_WINDOW_PRESETS = listOf(
            QuickWindowPreset("Breakfast", 7 * 60, 9 * 60),
            QuickWindowPreset("Morning Coffee", 6 * 60, 8 * 60),
            QuickWindowPreset("Lunch", 11 * 60 + 30, 13 * 60 + 30),
            QuickWindowPreset("Dinner", 17 * 60 + 30, 20 * 60 + 30),
            QuickWindowPreset("Evening", 19 * 60, 22 * 60),
        )

        internal fun isOnAcPower(batteryStatus: BatteryStatus?): Boolean? = when (batteryStatus?.chargeState) {
            BatteryChargeState.CHARGING,
            BatteryChargeState.FULL,
            BatteryChargeState.NOT_CHARGING -> true
            BatteryChargeState.DISCHARGING -> false
            BatteryChargeState.UNKNOWN,
            null -> null
        }

        internal fun formatStatusLine(
            policy: SurfaceRtBlankingPolicy,
            batteryStatus: BatteryStatus?,
            localTime: LocalTime,
        ): String {
            val onAc = isOnAcPower(batteryStatus)
            return when (onAc) {
                true -> {
                    val eval = policy.evaluate(onAcPower = true, localTime = localTime, idleSeconds = 0)
                    "Now (On AC · ${KeepAwakeWindow.formatMinutes(KeepAwakeWindow.minutesFromLocalTime(localTime))}): ${eval.reason}"
                }
                false -> {
                    val eval = policy.evaluate(onAcPower = false, localTime = localTime, idleSeconds = 0)
                    "Now (On Battery): ${eval.reason}"
                }
                null -> {
                    val window = policy.matchingAcKeepAwakeWindow(localTime)
                    if (policy.acAlwaysOn) {
                        "AC Policy: Always keep awake (burn-in risk)"
                    } else if (window != null) {
                        "AC Window active now: ${window.label} (${window.formatRange()})"
                    } else {
                        "AC Policy: Dim ${BlankingTimeoutPreset.formatSeconds(policy.acDimAfterSec)} / Blank ${BlankingTimeoutPreset.formatSeconds(policy.acBlankAfterSec)}"
                    }
                }
            }
        }

        internal fun snapToStep(value: Int, range: IntProgression): Int {
            val step = range.step
            val clamped = value.coerceIn(range.first, range.last)
            return (((clamped - range.first + step / 2) / step) * step + range.first)
                .coerceIn(range.first, range.last)
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = SurfaceRtBlankingPolicyScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val policy by policyRepository.policy.collectAsState()
        val batteryStatus by batteryRepository.status.collectAsState()
        val nowLocalTime = Clock.System.now()
            .toLocalDateTime(TimeZone.currentSystemDefault())
            .time

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            if (!machineType.hasScreenBlankingPolicy) {
                add("Surface RT only (inactive on ${machineType.name})" to {})
            }

            add(formatStatusLine(policy, batteryStatus, nowLocalTime) to {})

            // Battery policy
            add("Battery · Dim After: ${BlankingTimeoutPreset.formatSeconds(policy.batteryDimAfterSec)}" to {
                openTimeoutPicker(
                    title = "Battery Dim After",
                    description = "Dim the Surface RT panel after this idle time on battery.",
                    currentSeconds = policy.batteryDimAfterSec,
                    onPicked = { policyRepository.setBatteryDimAfterSec(it) },
                )
            })
            add("Battery · Blank After: ${BlankingTimeoutPreset.formatSeconds(policy.batteryBlankAfterSec)}" to {
                openTimeoutPicker(
                    title = "Battery Blank After",
                    description = "Turn off the Surface RT backlight after this idle time on battery.",
                    currentSeconds = policy.batteryBlankAfterSec,
                    onPicked = { policyRepository.setBatteryBlankAfterSec(it) },
                )
            })

            // AC power policy
            add("AC · Dim After: ${BlankingTimeoutPreset.formatSeconds(policy.acDimAfterSec)}" to {
                openTimeoutPicker(
                    title = "AC Dim After",
                    description = "Dim the panel when on AC power outside keep-awake time windows.",
                    currentSeconds = policy.acDimAfterSec,
                    onPicked = { policyRepository.setAcDimAfterSec(it) },
                )
            })
            add("AC · Blank After: ${BlankingTimeoutPreset.formatSeconds(policy.acBlankAfterSec)}" to {
                openTimeoutPicker(
                    title = "AC Blank After",
                    description = "Turn off the backlight when on AC power outside keep-awake time windows (helps prevent burn-in).",
                    currentSeconds = policy.acBlankAfterSec,
                    onPicked = { policyRepository.setAcBlankAfterSec(it) },
                )
            })
            val acAlwaysOnLabel = if (policy.acAlwaysOn) "On (burn-in risk)" else "Off (use windows)"
            add("AC · Always Keep Awake: $acAlwaysOnLabel" to {
                if (policy.acAlwaysOn) {
                    policyRepository.setAcAlwaysOn(false)
                } else {
                    openAcAlwaysOnWarning()
                }
            })

            // AC Keep-Awake Time Windows
            policy.acKeepAwakeWindows.forEach { window ->
                add("AC Keep-Awake · ${window.formatSummary()}" to {
                    openWindowEditor(window)
                })
            }
            add("+ Add AC Keep-Awake Window..." to {
                openAddWindowMenu()
            })

            // Brightness levels
            add("Active Brightness: ${policy.activeBrightnessPct}%" to {
                modalMenuService.showIntSlider(
                    initialValue = snapToStep(policy.activeBrightnessPct, ACTIVE_BRIGHTNESS_RANGE),
                    validItems = ACTIVE_BRIGHTNESS_RANGE,
                    hintText = "Active Brightness %",
                    onCurrentValueChanged = { pct -> policyRepository.setActiveBrightnessPct(pct) },
                )
            })
            add("Dim Brightness: ${policy.dimBrightnessPct}%" to {
                modalMenuService.showIntSlider(
                    initialValue = snapToStep(policy.dimBrightnessPct, DIM_BRIGHTNESS_RANGE),
                    validItems = DIM_BRIGHTNESS_RANGE,
                    hintText = "Dim Brightness %",
                    onCurrentValueChanged = { pct -> policyRepository.setDimBrightnessPct(pct) },
                )
            })

            add("Reset to Defaults (Breakfast / Lunch / Dinner)" to {
                openResetConfirmation()
            })
        }

        FullScreenMenu.OneColumnSmoothScreen(
            header = "Screen Blanking Policy",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = TAG,
            prependGoBackEntry = true,
            items = items,
        )
    }

    private fun openTimeoutPicker(
        title: String,
        description: String,
        currentSeconds: Int,
        onPicked: (Int) -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = title,
                tag = "SurfaceRtBlankingTimeoutPicker",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    SidePanelMenu.InfoLabel(description, FontWeight.Normal)
                },
                buttons = BlankingTimeoutPreset.entries.map { preset ->
                    val prefix = if (preset.seconds == currentSeconds) "★ " else ""
                    TextMenuItem(
                        title = "$prefix${preset.label}",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            onPicked(preset.seconds)
                        },
                    )
                },
            )
        }
    }

    private fun openAcAlwaysOnWarning() {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Keep Awake Always on AC?",
                text = {
                    SidePanelMenu.InfoLabel(
                        "Keeping the screen on 24/7 on AC power can cause LCD image retention / burn-in.",
                        FontWeight.Bold,
                    )
                    SidePanelMenu.InfoLabel(
                        "Tip: Leave this Off and use AC Keep-Awake Windows (e.g. Breakfast, Lunch, Dinner) instead.",
                        FontWeight.Normal,
                    )
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Keep Off (Recommended)",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    ),
                    TextMenuItem(
                        title = "Enable Always On (AC)",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            policyRepository.setAcAlwaysOn(true)
                        },
                    ),
                ),
            )
        }
    }

    private fun openWindowEditor(window: KeepAwakeWindow) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = window.label,
                tag = "SurfaceRtWindowEditor",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    SidePanelMenu.InfoLabel(
                        "AC Keep-Awake Window: ${window.formatRange()}",
                        FontWeight.Bold,
                    )
                    SidePanelMenu.InfoLabel(
                        if (window.enabled) "Enabled · Screen stays awake on AC during this time."
                        else "Disabled · Screen follows normal AC dim/blank timeouts.",
                        FontWeight.Normal,
                    )
                },
                buttons = listOf(
                    TextMenuItem(
                        title = if (window.enabled) "Disable Window" else "Enable Window",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            policyRepository.toggleWindowEnabled(window.id)
                        },
                    ),
                    TextMenuItem(
                        title = "Set Start Time (${KeepAwakeWindow.formatMinutes(window.startMinutes)})...",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            modalMenuService.showTimePicker(
                                startTime = window.startLocalTime,
                                onLocalTimePicked = { picked ->
                                    policyRepository.updateWindow(
                                        id = window.id,
                                        startMinutes = KeepAwakeWindow.minutesFromLocalTime(picked),
                                    )
                                },
                            )
                        },
                    ),
                    TextMenuItem(
                        title = "Set End Time (${KeepAwakeWindow.formatMinutes(window.endMinutes)})...",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            modalMenuService.showTimePicker(
                                startTime = window.endLocalTime,
                                onLocalTimePicked = { picked ->
                                    policyRepository.updateWindow(
                                        id = window.id,
                                        endMinutes = KeepAwakeWindow.minutesFromLocalTime(picked),
                                    )
                                },
                            )
                        },
                    ),
                    TextMenuItem(
                        title = "Rename Window...",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            modalMenuService.showKeyboard(
                                type = Keyboard.KeyboardType.FULL,
                                prefilled = window.label,
                                prompt = "Window name (e.g. Breakfast)",
                                onTextEntered = { entered ->
                                    val trimmed = entered.trim()
                                    if (trimmed.isNotEmpty()) {
                                        policyRepository.updateWindow(id = window.id, label = trimmed)
                                    }
                                },
                            )
                        },
                    ),
                    TextMenuItem(
                        title = "Delete Window",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            policyRepository.removeWindow(window.id)
                        },
                    ),
                    TextMenuItem(
                        title = "Close",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    ),
                ),
            )
        }
    }

    private fun openAddWindowMenu() {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Add AC Keep-Awake Window",
                tag = "SurfaceRtAddWindowMenu",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    SidePanelMenu.InfoLabel(
                        "Pick a preset meal/time window or create a custom one. You can fine-tune start & end times after adding.",
                        FontWeight.Normal,
                    )
                },
                buttons = buildList {
                    add(
                        TextMenuItem(
                            title = "Custom Window...",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                openCustomWindowFlow()
                            },
                        )
                    )
                    QUICK_WINDOW_PRESETS.forEach { preset ->
                        val range = "${KeepAwakeWindow.formatMinutes(preset.startMinutes)}–${KeepAwakeWindow.formatMinutes(preset.endMinutes)}"
                        add(
                            TextMenuItem(
                                title = "${preset.label} ($range)",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    policyRepository.addWindow(
                                        label = preset.label,
                                        startMinutes = preset.startMinutes,
                                        endMinutes = preset.endMinutes,
                                    )
                                },
                            )
                        )
                    }
                    add(
                        TextMenuItem(
                            title = "Cancel",
                            onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                        )
                    )
                },
            )
        }
    }

    private fun openCustomWindowFlow() {
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.FULL,
            prefilled = "",
            prompt = "New AC window name",
            onTextEntered = { rawName ->
                val name = rawName.trim().ifEmpty { "Custom" }
                modalMenuService.showTimePicker(
                    startTime = LocalTime(8, 0),
                    onLocalTimePicked = { start ->
                        val startMin = KeepAwakeWindow.minutesFromLocalTime(start)
                        val defaultEnd = KeepAwakeWindow.minutesToLocalTime((startMin + 120) % KeepAwakeWindow.MINUTES_PER_DAY)
                        modalMenuService.showTimePicker(
                            startTime = defaultEnd,
                            onLocalTimePicked = { end ->
                                val endMin = KeepAwakeWindow.minutesFromLocalTime(end)
                                policyRepository.addWindow(
                                    label = name,
                                    startMinutes = startMin,
                                    endMinutes = endMin,
                                )
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        image = Notification.NotificationImage.NONE,
                                        topText = "Window Added",
                                        contentText = "$name (${KeepAwakeWindow.formatMinutes(startMin)}–${KeepAwakeWindow.formatMinutes(endMin)})",
                                    )
                                )
                            },
                        )
                    },
                )
            },
        )
    }

    private fun openResetConfirmation() {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Reset Blanking Policy?",
                text = {
                    SidePanelMenu.InfoLabel(
                        "Restore default Battery (2m/5m), AC (5m/10m), and Breakfast / Lunch / Dinner AC keep-awake windows?",
                        FontWeight.Normal,
                    )
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Reset to Defaults",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            policyRepository.resetDefaults()
                            notificationHub.postNotificationBackground(
                                Notification(
                                    image = Notification.NotificationImage.NONE,
                                    topText = "Blanking Policy Reset",
                                    contentText = "Restored default timeouts and mealtime AC windows",
                                )
                            )
                        },
                    ),
                    TextMenuItem(
                        title = "Cancel",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    ),
                ),
            )
        }
    }
}
