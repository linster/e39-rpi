package ca.stefanm.ibus.gui.debug.windows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.Button
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowSize
import ca.stefanm.ibus.gui.apps.music.debug.MpdDebugWindow
import ca.stefanm.ibus.gui.apps.weather.debug.WeatherAppViewDebugWindow
import ca.stefanm.ibus.gui.networkSetup.debug.ui.NetworkConnectionsDebugWindow
import ca.stefanm.ibus.gui.chat.screens.debug.MatrixServiceDebugWindow
import ca.stefanm.ibus.gui.debug.windows.commsDebug.PicoCommsDebugWindow
import ca.stefanm.ibus.gui.map.guidance.GuidanceDebugWindow
import ca.stefanm.ibus.gui.map.MapDebug
import ca.stefanm.ibus.gui.pim.calendar.debug.CalendarDebugWindow
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaPartsDebugWindow
import ca.stefanm.ibus.gui.pim.email.debug.MailDebugWindow
import ca.stefanm.ibus.gui.pim.contacts.debug.ContactsDebugWindow
import ca.stefanm.ibus.gui.menu.display.DisplayDebugWindow
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarDebugWindow
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeDesignerDebugWindow
import javax.inject.Inject


class DebugLaunchpad @Inject constructor(

    private val windowManager: WindowManager,

    private val mapDebug: MapDebug,
    private val menuDebug: MenuDebug,
    private val keyEventSimulator: KeyEventSimulator,
    private val paneManagerDebug: PaneManagerDebug,
    private val serviceStatusViewer: ServiceStatusViewer,
    private val notificationSpammerDebug: NotificationSpammerDebug,
    private val hmiNavigatorDebugWindow: HmiNavigatorDebugWindow,

    private val guidanceDebugWindow: GuidanceDebugWindow,

    private val logViewerWindow: LogViewerWindow,

    private val picoCommsDebugWindow: PicoCommsDebugWindow,

    private val matrixServiceDebugWindow: MatrixServiceDebugWindow,

    private val calendarDebugWindow: CalendarDebugWindow,
    private val mailDebugWindow: MailDebugWindow,
    private val contactsDebugWindow: ContactsDebugWindow,

    private val themeDesignerDebugWindow: ThemeDesignerDebugWindow,
    private val displayDebugWindow: DisplayDebugWindow,
    private val bottomBarDebugWindow: BottomBarDebugWindow,
    private val powerDebugWindow: PowerDebugWindow,
    private val batteryDebugWindow: BatteryDebugWindow,
    private val hardwareKeyboardDebugWindow: HardwareKeyboardDebugWindow,
    private val audioDebugWindow: AudioDebugWindow,
    private val backlightDebugWindow: BacklightDebugWindow,
    private val radioPowerDebugWindow: RadioPowerDebugWindow,
    private val clockDebugWindow: ClockDebugWindow,
    private val usbModeDebugWindow: UsbModeDebugWindow,
    private val expansionPortsDebugWindow: ExpansionPortsDebugWindow,
    private val agendaPartsDebugWindow: AgendaPartsDebugWindow,
    private val mpdDebugWindow: MpdDebugWindow,
    private val weatherAppViewDebugWindow: WeatherAppViewDebugWindow,
    private val networkConnectionsDebugWindow: NetworkConnectionsDebugWindow,
) : WindowManager.E39Window {

    override val tag: Any
        get() = this

    /** The windows it opens, and itself (e.g. for the test probe to open them by title). */
    val windows: List<WindowManager.E39Window>
        get() = listOf(
            this, keyEventSimulator, mapDebug, menuDebug, paneManagerDebug, serviceStatusViewer,
            notificationSpammerDebug, hmiNavigatorDebugWindow, logViewerWindow, guidanceDebugWindow,
            picoCommsDebugWindow, matrixServiceDebugWindow, calendarDebugWindow, mailDebugWindow,
            contactsDebugWindow, themeDesignerDebugWindow, displayDebugWindow, bottomBarDebugWindow,
            powerDebugWindow, batteryDebugWindow, hardwareKeyboardDebugWindow, audioDebugWindow, backlightDebugWindow, radioPowerDebugWindow, clockDebugWindow, usbModeDebugWindow, expansionPortsDebugWindow, agendaPartsDebugWindow, mpdDebugWindow, weatherAppViewDebugWindow, networkConnectionsDebugWindow,
        )

    override val title = "Debug Launchpad"
    override val size = DpSize(300.dp, 800.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(5.dp)) {
            Button(
                onClick = {
                    windowManager.openDebugWindow(keyEventSimulator)
                }
            ) {
                Text("Key Event Simulator")
            }
            Button(onClick = { windowManager.openDebugWindow(mapDebug) }) {
                Text("Map Debug")
            }
            Button(onClick = { windowManager.openDebugWindow(menuDebug)}) {
                Text("Menu Debug")
            }
            Button(onClick = { windowManager.openDebugWindow(paneManagerDebug) }) {
                Text("Pane Manager Debug")
            }
            Button(onClick = {windowManager.openDebugWindow(serviceStatusViewer) }) {
                Text("Service Status Viewer")
            }
            Button(onClick = { windowManager.openDebugWindow(notificationSpammerDebug)}) {
                Text("Notification Spammer Debug")
            }
            Button(onClick = { windowManager.openDebugWindow(hmiNavigatorDebugWindow) }) {
                Text("HMI Navigator Debug")
            }
            Button(onClick = { windowManager.openDebugWindow(logViewerWindow) }) {
                Text("Live Log Viewer")
            }
            Button(onClick = { windowManager.openDebugWindow(guidanceDebugWindow)}) {
                Text("Guidance Debug Window")
            }

            Button(onClick = { windowManager.openDebugWindow(picoCommsDebugWindow)}) {
                Text("Pico Comms Debug")
            }

            Button(onClick = { windowManager.openDebugWindow(matrixServiceDebugWindow)}) {
                Text("Matrix Chat Debug")
            }

            Button(onClick = { windowManager.openDebugWindow(calendarDebugWindow)}) {
                Text("Calendar (PIM Bridge) Debug")
            }

            Button(onClick = { windowManager.openDebugWindow(mailDebugWindow)}) {
                Text("Mail (PIM Bridge) Debug")
            }

            Button(onClick = { windowManager.openDebugWindow(contactsDebugWindow)}) {
                Text("Contacts (PIM Bridge) Debug")
            }

            Button(onClick = { windowManager.openDebugWindow(themeDesignerDebugWindow)}) {
                Text("Theme Designer")
            }

            Button(onClick = { windowManager.openDebugWindow(displayDebugWindow)}) {
                Text("Display & Screen")
            }

            Button(onClick = { windowManager.openDebugWindow(bottomBarDebugWindow)}) {
                Text("Bottom Bar & Chips")
            }

            Button(onClick = { windowManager.openDebugWindow(powerDebugWindow)}) {
                Text("Power Control")
            }

            Button(onClick = { windowManager.openDebugWindow(batteryDebugWindow)}) {
                Text("Battery Simulator")
            }

            Button(onClick = { windowManager.openDebugWindow(hardwareKeyboardDebugWindow)}) {
                Text("Cardputer Keyboard")
            }

            Button(onClick = { windowManager.openDebugWindow(audioDebugWindow)}) {
                Text("Audio & Volume")
            }

            Button(onClick = { windowManager.openDebugWindow(backlightDebugWindow)}) {
                Text("Backlight & Timeout")
            }

            Button(onClick = { windowManager.openDebugWindow(radioPowerDebugWindow)}) {
                Text("Radio Power")
            }

            Button(onClick = { windowManager.openDebugWindow(clockDebugWindow)}) {
                Text("Clock & RTC")
            }

            Button(onClick = { windowManager.openDebugWindow(usbModeDebugWindow)}) {
                Text("USB Mode")
            }

            Button(onClick = { windowManager.openDebugWindow(expansionPortsDebugWindow)}) {
                Text("Expansion Ports")
            }

            Button(onClick = { windowManager.openDebugWindow(agendaPartsDebugWindow)}) {
                Text("Agenda Parts Debug")
            }

            Button(onClick = { windowManager.openDebugWindow(mpdDebugWindow)}) {
                Text("Music (MPD) Debug")
            }

            Button(onClick = { windowManager.openDebugWindow(weatherAppViewDebugWindow)}) {
                Text("Weather Debug")
            }

            Button(onClick = { windowManager.openDebugWindow(networkConnectionsDebugWindow)}) {
                Text("Network Connections Debug")
            }
        }
    }
}