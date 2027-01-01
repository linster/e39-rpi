package ca.stefanm.ibus.gui.generalSettings.oobe

import ca.stefanm.e39pim.v1.AkonadiState
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.generalSettings.TimeZoneLabels
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.widgets.themes.Theme
import ca.stefanm.ibus.gui.networkSetup.activateConnection.dbus.GetConnectionListUseCase.ConnectionListItem
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.CalendarStatus
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.ConnectionState
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyAction
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyBindings
import ca.stefanm.ibus.lib.system.FirstBootTask
import ca.stefanm.ibus.lib.system.TimeZoneSettings
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import java.time.ZoneId
import java.time.ZonedDateTime

enum class OobeLaunchMode {
    FIRST_BOOT,
    RE_RUN,
}

enum class OobePimOutcome {
    COMPLETED,
    ALREADY_DONE,
    RUNNING_IN_BACKGROUND,
    SKIPPED,
    NOT_APPLICABLE,
}

data class OobeSession(
    val launchMode: OobeLaunchMode = OobeLaunchMode.FIRST_BOOT,
    val pimOutcome: OobePimOutcome = OobePimOutcome.NOT_APPLICABLE,
)

enum class OobePimPhase {
    READY_TO_START,
    ALREADY_DONE,
    STARTING,
    DONE,
    FAILED,
}

data class OobePimProgress(
    val phase: OobePimPhase,
    val line: String,
)

/**
 * Pure routing and status-line helpers for the Out-of-Box Experience wizard (#192, #194).
 *
 * Wizard order:
 *  Welcome -> [Backends (CardputerZero)] -> Wi-Fi -> Timezone -> Theme -> [PIM Setup] -> Complete
 */
object OobeFlow {

    fun nextAfterWelcome(machineType: MachineType): Class<out NavigationNode<Nothing>> =
        if (machineType.hasOnDemandBackends) OobeBackendsScreen::class.java else OobeWifiScreen::class.java

    fun nextAfterBackends(): Class<out NavigationNode<Nothing>> = OobeWifiScreen::class.java

    fun nextAfterWifi(): Class<out NavigationNode<Nothing>> = OobeTimezoneScreen::class.java

    fun nextAfterTimezone(): Class<out NavigationNode<Nothing>> = OobeThemeScreen::class.java

    fun nextAfterTheme(machineType: MachineType): Class<out NavigationNode<Nothing>> =
        if (machineType.hasPim) OobePimSetupScreen::class.java else OobeCompleteScreen::class.java

    fun formatWifiStatus(
        items: List<ConnectionListItem>,
        nmAvailable: Boolean = true,
    ): String {
        if (!nmAvailable) return "Wi-Fi: NetworkManager unavailable"
        val activeWifi = items
            .filterIsInstance<ConnectionListItem.ConnectionListConnection.WifiAccessPoint>()
            .firstOrNull { it.isConnected }
        if (activeWifi != null) {
            val strengthSuffix = if (activeWifi.strength > 0) " (${activeWifi.strength}%)" else ""
            return "Wi-Fi: Connected to ${activeWifi.ssid}$strengthSuffix"
        }
        val activeOther = items
            .filterIsInstance<ConnectionListItem.ConnectionListConnection.OtherConnection>()
            .firstOrNull { it.isConnected && !isLoopbackConnectionName(it.name) }
        if (activeOther != null) {
            return "Network: Connected (${activeOther.name})"
        }
        return "Wi-Fi: Not connected"
    }

    private fun isLoopbackConnectionName(name: String): Boolean {
        val lower = name.trim().lowercase()
        return lower == "lo" || lower == "loopback" || lower.startsWith("lo ")
    }

    fun formatTimezoneStatusLines(
        zone: ZoneId,
        mode: TimeZoneSettings.Mode,
        now: ZonedDateTime = ZonedDateTime.now(zone),
    ): List<String> {
        val modeLabel = when (mode) {
            TimeZoneSettings.Mode.AUTOMATIC -> "Automatic (from the map)"
            TimeZoneSettings.Mode.MANUAL -> "Manual"
        }
        return listOf(
            "Now: ${TimeZoneLabels.describe(zone, now)}",
            "Mode: $modeLabel",
        )
    }

    fun formatThemeStatus(theme: Theme): String = "Current theme: ${theme.friendlyName}"

    /**
     * Formats the navigation hint line for [OobeWelcomeScreen], reading the active
     * Left / Right / Knob Click keybindings when a physical keyboard is permanently built in
     * or currently attached (avoiding assuming a Type Cover is attached on wall/fridge-mounted
     * Surface RT tablets; #192, #280).
     */
    fun formatControlHint(
        machineType: MachineType,
        bindings: CardputerKeyBindings,
        isPhysicalKeyboardConnected: Boolean = machineType.hasBuiltInPhysicalKeyboard,
    ): String {
        if (!machineType.hasPhysicalKeyboard || !isPhysicalKeyboardConnected) {
            return "Turn the knob to highlight, press to select."
        }
        val left = CardputerKeyBindings.displayName(bindings.keyFor(CardputerKeyAction.KNOB_LEFT))
        val right = CardputerKeyBindings.displayName(bindings.keyFor(CardputerKeyAction.KNOB_RIGHT))
        val click = CardputerKeyBindings.displayName(bindings.keyFor(CardputerKeyAction.KNOB_PRESS))
        val suffix = if (bindings.arrowNavigationEnabled) " (or Arrows/Enter)" else ""
        return "Left [$left], Right [$right], Click [$click]$suffix"
    }

    fun formatElapsed(seconds: Long): String {
        val clamped = seconds.coerceAtLeast(0L)
        val mins = clamped / 60L
        val secs = clamped % 60L
        return if (mins > 0L) "${mins}m %02ds".format(secs) else "${secs}s"
    }

    /**
     * Computes the current [OobePimPhase] and single-line status string for [OobePimSetupScreen].
     *
     * Supports both CardputerZero ([hasOnDemandBackends] = true, user triggers `Start PIM Setup`)
     * and Pi 4 ([hasOnDemandBackends] = false, `e39pim.timer` auto-starts PIM shortly after boot).
     */
    fun computePimProgress(
        firstBootTask: FirstBootTask?,
        backendState: BackendRunState,
        calendarStatus: CalendarStatus?,
        userStarted: Boolean,
        hasOnDemandBackends: Boolean,
        elapsedSeconds: Long,
        nowEpochSeconds: Long,
        errorMessage: String? = null,
    ): OobePimProgress {
        val akonadiRunning =
            calendarStatus?.connectionState is ConnectionState.Connected &&
                calendarStatus.summary?.akonadiRunning == true
        val elapsedSuffix = if (elapsedSeconds > 0L) " (${formatElapsed(elapsedSeconds)})" else ""

        if (errorMessage != null) {
            return OobePimProgress(OobePimPhase.FAILED, "Status: Failed: $errorMessage")
        }

        if (firstBootTask?.state == FirstBootTask.State.FAILED) {
            val detail = firstBootTask.text.ifBlank { "PIM image load failed" }
            return OobePimProgress(OobePimPhase.FAILED, "Status: Failed: $detail")
        }

        // First-boot OCI image unpack is actively running.
        if (firstBootTask?.state == FirstBootTask.State.RUNNING) {
            val left = firstBootTask.minutesLeft(nowEpochSeconds)
            val detail = buildString {
                append("Status: Unpacking PIM image...")
                if (left != null) append(" ~$left min left")
                if (elapsedSeconds > 0L) append(" (${formatElapsed(elapsedSeconds)})")
            }
            return OobePimProgress(OobePimPhase.STARTING, detail)
        }

        // PIM bridge and Akonadi are fully up and responding.
        if (akonadiRunning) {
            return if (userStarted) {
                OobePimProgress(OobePimPhase.DONE, "Status: PIM ready!$elapsedSuffix")
            } else {
                OobePimProgress(OobePimPhase.ALREADY_DONE, "Status: PIM ready (already set up)")
            }
        }

        // One-time image load already completed before opening OOBE (e.g. re-run from Settings
        // on CardputerZero while PIM is currently paused).
        if (!userStarted && hasOnDemandBackends && firstBootTask?.state == FirstBootTask.State.DONE &&
            backendState != BackendRunState.STARTING
        ) {
            val label = backendState.label
            return OobePimProgress(
                OobePimPhase.ALREADY_DONE,
                "Status: PIM image loaded (backend: $label)",
            )
        }

        // User kicked off setup, or backend is actively starting, or Pi 4 auto-start is in progress.
        val activeStartup = userStarted ||
            backendState == BackendRunState.STARTING ||
            (!hasOnDemandBackends && calendarStatus?.summary?.akonadiState == AkonadiState.AKONADI_STATE_STARTING.name)

        if (activeStartup) {
            val line = when {
                firstBootTask?.state == FirstBootTask.State.DONE ||
                    backendState == BackendRunState.RUNNING ||
                    calendarStatus?.summary?.akonadiState == AkonadiState.AKONADI_STATE_STARTING.name ->
                    "Status: Starting PIM bridge & Akonadi...$elapsedSuffix"
                else ->
                    "Status: Requesting PIM backend...$elapsedSuffix"
            }
            return OobePimProgress(OobePimPhase.STARTING, line)
        }

        // Pi 4: e39pim.timer auto-starts ~30s after boot, so monitor passively.
        if (!hasOnDemandBackends) {
            return OobePimProgress(
                OobePimPhase.STARTING,
                "Status: Waiting for PIM setup to start...$elapsedSuffix",
            )
        }

        // CardputerZero before user presses "Start PIM Setup".
        return OobePimProgress(OobePimPhase.READY_TO_START, "Status: Ready to start")
    }
}
