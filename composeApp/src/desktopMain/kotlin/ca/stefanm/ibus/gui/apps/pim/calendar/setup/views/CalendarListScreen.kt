package ca.stefanm.ibus.gui.pim.calendar.setup.views

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.CalendarScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Scrollable list of all calendars reported by the PIM bridge, reached from
 * [CalendarSetupRootScreen] so users with many calendars (e.g. 20+ Google
 * calendars) can browse them without pushing setup buttons off screen.
 */
@ScreenDoc(
    screenName = "CalendarListScreen",
    description = "Scrollable list of calendars synced by the PIM bridge"
)
@ScreenDoc.AllowsGoBack
@CalendarScreenDocPartition
@AutoDiscover
class CalendarListScreen @Inject constructor(
    private val modalMenuService: ModalMenuService,
    private val remoteCalendarRepository: RemoteCalendarRepository,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = CalendarListScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { params ->
        val scope = rememberCoroutineScope()
        var loading by remember(params) { mutableStateOf(true) }
        var calendars by remember(params) { mutableStateOf<List<CalendarInfo>>(emptyList()) }
        var error by remember(params) { mutableStateOf<String?>(null) }

        fun load() {
            loading = true
            error = null
            scope.launch {
                remoteCalendarRepository.calendars().fold(
                    onSuccess = { list ->
                        calendars = list
                        error = null
                    },
                    onFailure = { e ->
                        calendars = emptyList()
                        error = e.message ?: e.toString()
                    },
                )
                loading = false
            }
        }

        LaunchedEffect(params) { load() }

        val items: List<MenuItem> = buildList {
            when {
                loading -> add(TextMenuItem("Loading calendars...", isSelectable = false, onClicked = {}))
                error != null -> {
                    add(TextMenuItem("Couldn't load: $error", isSelectable = false, onClicked = {}))
                    add(TextMenuItem("Retry", onClicked = { load() }))
                }
                calendars.isEmpty() -> {
                    add(TextMenuItem("No calendars yet", isSelectable = false, onClicked = {}))
                    add(TextMenuItem("Refresh", onClicked = { load() }))
                }
                else -> {
                    calendars.forEach { cal ->
                        add(TextMenuItem(CalendarSetupLabels.calendarLine(cal), onClicked = { showCalendarDetails(cal) }))
                    }
                    add(TextMenuItem("Refresh", onClicked = { load() }))
                }
            }
        }

        val header = if (!loading && error == null && calendars.isNotEmpty()) {
            "Calendars (${calendars.size})"
        } else {
            "Calendars"
        }

        key(loading, error, calendars) {
            SmoothScroll.MenuWindowSmoothScrollContext("CalendarListScreen").OneColumnSmoothScreen(
                header = header,
                prependGoBackEntry = true,
                items = items,
            )
        }
    }

    private fun showCalendarDetails(calendar: CalendarInfo) {
        modalMenuService.showSidePaneOverlay(true) {
            SidePanelMenu.SidePanelMenu(
                title = calendar.name,
                text = {
                    CalendarSetupLabels.calendarDetails(calendar).forEach { line ->
                        SidePanelMenu.InfoLabel(line)
                    }
                },
                buttons = listOf(
                    TextMenuItem("Go Back", onClicked = { modalMenuService.closeSidePaneOverlay(true) }),
                ),
            )
        }
    }
}
