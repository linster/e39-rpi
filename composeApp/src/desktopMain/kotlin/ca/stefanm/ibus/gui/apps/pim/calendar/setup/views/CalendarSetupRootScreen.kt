package ca.stefanm.ibus.gui.pim.calendar.setup.views

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.CalendarScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.pim.accounts.views.PimAccountsScreen
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.PimBackendSettings
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.PimBackendSettingsRepository
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.BridgeSummary
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.ConnectionState
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Calendar setup: where the PIM bridge (e39-rpi-pim) is, whether it and
 * Akonadi behind it are running, and links to [CalendarListScreen] and
 * [PimAccountsScreen].
 */
@ScreenDoc(
    screenName = "CalendarSetupRootScreen",
    description = "Configures the PIM bridge backend host/port, checks Akonadi status, and links to Calendars and PIM Accounts",
    navigatesTo = [
        ScreenDoc.NavigateTo(PimAccountsScreen::class, linkDescription = "Accounts"),
        ScreenDoc.NavigateTo(CalendarListScreen::class, linkDescription = "Calendars"),
    ]
)
@ScreenDoc.AllowsGoBack
@CalendarScreenDocPartition
@AutoDiscover
class CalendarSetupRootScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val settingsRepository: PimBackendSettingsRepository,
    private val remoteCalendarRepository: RemoteCalendarRepository,
) : NavigationNode<Nothing> {
    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = CalendarSetupRootScreen::class.java

    private fun apply(change: () -> Unit) {
        try {
            change()
        } catch (e: IllegalArgumentException) {
            notificationHub.postNotificationBackground(
                Notification(
                    Notification.NotificationImage.ALERT_CIRCLE,
                    topText = "Not changed.",
                    contentText = e.message ?: ""
                )
            )
        }
    }

    override fun provideMainContent(): @Composable
        (incomingResult: Navigator.IncomingResult?) -> Unit = @Composable { _ ->

        val settings = settingsRepository.settings.collectAsState().value
        val liveStatus = remember { remoteCalendarRepository.status() }.collectAsState(null).value
        val manualSummary = remember { mutableStateOf<BridgeSummary?>(null) }
        val state = liveStatus?.connectionState ?: remoteCalendarRepository.connectionState.collectAsState().value
        val summary = liveStatus?.summary ?: manualSummary.value
        val pimBackendState = liveStatus?.pimBackendState ?: BackendRunState.UNAVAILABLE
        val scope = rememberCoroutineScope()

        fun check() {
            scope.launch {
                manualSummary.value = remoteCalendarRepository.checkConnection().getOrNull()
            }
        }

        val statusItems = CalendarSetupLabels.statusLines(settings, state, summary, pimBackendState)
        val calendarsLabel = CalendarSetupLabels.calendarsButtonLabel(state, summary)

        val items: List<MenuItem> = buildList {
            statusItems.forEach { line ->
                add(TextMenuItem(title = line, isSelectable = false, onClicked = {}))
            }
            add(
                TextMenuItem(
                    title = "Accounts...",
                    onClicked = { navigationNodeTraverser.navigateToNode(PimAccountsScreen::class.java) }
                )
            )
            add(
                TextMenuItem(
                    title = calendarsLabel,
                    onClicked = { navigationNodeTraverser.navigateToNode(CalendarListScreen::class.java) }
                )
            )
            add(
                TextMenuItem(
                    title = "Test Connection",
                    onClicked = { check() }
                )
            )
            add(
                TextMenuItem(
                    title = "Set Host...",
                    onClicked = {
                        modalMenuService.showKeyboard(Keyboard.KeyboardType.FULL, settings.host) {
                            apply { settingsRepository.setHost(it) }
                        }
                    }
                )
            )
            add(
                TextMenuItem(
                    title = "Set Port...",
                    onClicked = {
                        modalMenuService.showKeyboard(Keyboard.KeyboardType.NUMERIC, settings.port.toString()) {
                            apply {
                                settingsRepository.setPort(
                                    requireNotNull(it.trim().toIntOrNull()) { "Invalid port '$it'" }
                                )
                            }
                        }
                    }
                )
            )
            add(
                TextMenuItem(
                    title = "Reset to ${PimBackendSettings.DEFAULT.target}",
                    onClicked = { apply { settingsRepository.resetToDefaults() } }
                )
            )
        }

        key(settings, state, summary, pimBackendState) {
            SmoothScroll.MenuWindowSmoothScrollContext("CalendarSetupRootScreen").OneColumnSmoothScreen(
                header = "Calendar Setup",
                prependGoBackEntry = true,
                items = items,
            )
        }
    }
}

/** Pure formatting helpers for [CalendarSetupRootScreen] and [CalendarListScreen] (unit-tested). */
object CalendarSetupLabels {

    fun statusLines(
        settings: PimBackendSettings,
        state: ConnectionState,
        summary: BridgeSummary?,
        pimBackendState: BackendRunState = BackendRunState.UNAVAILABLE,
    ): List<String> = buildList {
        add("PIM bridge: ${settings.target}")
        add(
            if (state !is ConnectionState.Connected && pimBackendState == BackendRunState.STARTING) {
                "Status: starting PIM backend..."
            } else {
                when (state) {
                    is ConnectionState.Connecting -> "Status: connecting..."
                    is ConnectionState.Connected -> "Status: connected"
                    is ConnectionState.Unavailable -> "Status: ${state.reason}"
                }
            }
        )
        if (summary != null && state is ConnectionState.Connected) {
            add(
                "Akonadi: " + summary.akonadiState.removePrefix("AKONADI_STATE_").lowercase().replace('_', ' ') +
                    (if (summary.brokenReason.isNotEmpty()) " (${summary.brokenReason})" else "") +
                    ", KDE ${summary.akonadiVersion}, bridge ${summary.bridgeVersion}"
            )
        }
    }

    fun calendarsButtonLabel(state: ConnectionState, summary: BridgeSummary?): String =
        if (summary != null && state is ConnectionState.Connected && summary.akonadiRunning) {
            "Calendars (${summary.calendars.size})..."
        } else {
            "Calendars..."
        }

    fun calendarLine(calendar: CalendarInfo): String = buildString {
        append(calendar.name)
        val tags = buildList {
            if (!calendar.hasEvents && calendar.hasTodos) add("Tasks")
            if (calendar.readOnly) add("read-only")
        }
        if (tags.isNotEmpty()) {
            append(" (").append(tags.joinToString(", ")).append(")")
        }
    }

    fun calendarDetails(calendar: CalendarInfo): List<String> = buildList {
        if (calendar.accountName.isNotBlank()) add("Account: ${calendar.accountName}")
        val kinds = buildList {
            if (calendar.hasEvents) add("Events")
            if (calendar.hasTodos) add("Tasks")
        }
        if (kinds.isNotEmpty()) add("Contains: ${kinds.joinToString(", ")}")
        add(if (calendar.readOnly) "Access: Read-only" else "Access: Writable")
    }
}
