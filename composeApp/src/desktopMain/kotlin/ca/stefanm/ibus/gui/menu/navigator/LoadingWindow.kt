package ca.stefanm.ibus.gui.menu.navigator

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.*
import java.io.File
import org.jetbrains.skia.Image as SkiaImage
import ca.stefanm.ibus.gui.apps.weather.debug.WeatherAppViewDebugWindow
import ca.stefanm.ibus.gui.pim.calendar.debug.CalendarDebugWindow
import ca.stefanm.ibus.gui.pim.email.debug.MailDebugWindow
import ca.stefanm.ibus.gui.pim.contacts.debug.ContactsDebugWindow
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaPartsDebugWindow
import ca.stefanm.ibus.gui.chat.screens.debug.MatrixServiceDebugWindow
import ca.stefanm.ibus.gui.debug.windows.DebugLaunchpad
import ca.stefanm.ibus.gui.debug.windows.DeviceConfigurationViewerWindow
import ca.stefanm.ibus.gui.debug.windows.HmiNavigatorDebugWindow
import ca.stefanm.ibus.gui.debug.windows.KeyEventSimulator
import ca.stefanm.ibus.gui.debug.windows.commsDebug.PicoCommsDebugWindow
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeSelectorDebugWindow
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeDesignerDebugWindow
import ca.stefanm.ibus.gui.platformConfig.PlatformConfigSetupWindow
import ca.stefanm.ibus.gui.platformConfig.WindowManagerConfigSetupWindow
import ca.stefanm.ibus.car.platform.ConfigurablePlatform
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.debug.windows.*
import ca.stefanm.ibus.gui.menu.MenuWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.Resource
import javax.inject.Inject
import javax.inject.Provider
import kotlin.time.ExperimentalTime
import ca.stefanm.ibus.resources.Res
import ca.stefanm.ibus.resources.bmw_navigation
import org.jetbrains.compose.resources.painterResource

@OptIn(ExperimentalComposeUiApi::class)
@ExperimentalTime
class LoadingWindow @Inject constructor(
    private val configurationStorage: ConfigurationStorage,
    private val deviceConfigurationViewerWindow: DeviceConfigurationViewerWindow,
    private val configurablePlatform: ConfigurablePlatform,
    private val keyEventSimulator: KeyEventSimulator,
    private val debugLaunchpad: DebugLaunchpad,
    private val paneManagerDebug: PaneManagerDebug,
    private val hmiNavigatorDebugWindow: HmiNavigatorDebugWindow,
    private val platformConfigSetupWindow: PlatformConfigSetupWindow,
    private val windowManagerConfigSetupWindow: WindowManagerConfigSetupWindow,
    private val themeSelectorDebugWindow: ThemeSelectorDebugWindow,
    private val themeDesignerDebugWindow: ThemeDesignerDebugWindow,
    private val picoCommsDebugWindow: PicoCommsDebugWindow,
    private val matrixServiceDebugWindow: MatrixServiceDebugWindow,
    private val agendaPartsDebugWindow: AgendaPartsDebugWindow,
    private val calendarDebugWindow: CalendarDebugWindow,
    private val mailDebugWindow: MailDebugWindow,
    private val contactsDebugWindow: ContactsDebugWindow,
    private val weatherAppViewDebugWindow: WeatherAppViewDebugWindow,
    private val windowManager : Provider<WindowManager>
) {

    private fun startPlatform() {
        configurablePlatform.run()
    }

    private fun restartPlatform() {
        configurablePlatform.stop()
        startPlatform()
    }

    fun contents() : @Composable FrameWindowScope.() -> Unit = {

        MenuBar {

            val isHidden = remember {
                mutableStateOf(configurationStorage.config[E39Config.LoadingWindowConfig.hideMenuBehindLoading])
            }

            if (isHidden.value) {
                Menu(
                    configurationStorage.config[E39Config.LoadingWindowConfig.hiddenMenuString]
                ) {
                    Item(
                        "Enable Debug Menu and Quit",
                        onClick = {
                            configurationStorage.config[E39Config.LoadingWindowConfig.hideMenuBehindLoading] = false
                            windowManager.get().exitApplication()
                        }
                    )
                    Item(
                        "Quit",
                        onClick = { windowManager.get().exitApplication()}
                    )
                }
            } else {
                Menu("Quit") {
                    Item(
                        "Quit",
                        onClick = { windowManager.get().exitApplication() },
                        //shortcut = KeyStroke(Key.Q)
                    )
                }

                Menu("Platform") {
                    Item(
                        "Start Platform",
                        onClick = { startPlatform() },
                        //shortcut = KeyStroke(Key.S)
                    )
                    Item(
                        "Stop Platform",
                        onClick = { configurablePlatform.stop() },
                        //shortcut = KeyStroke(Key.E)
                    )
                    Item(
                        "Restart Platform",
                        onClick = { restartPlatform() },
                        //shortcut = KeyStroke(Key.R)
                    )
                    Item(
                        "Configure Platform",
                        onClick = { windowManager.get().openDebugWindow(platformConfigSetupWindow) }
                    )
                }
                Menu("Debug") {
                    Item(
                        "Key Event Simulator",
                        onClick = { windowManager.get().openDebugWindow(keyEventSimulator) },
                        //shortcut = KeyStroke(Key.K)
                    )
                    Item(
                        "Debug Launchpad",
                        onClick = { windowManager.get().openDebugWindow(debugLaunchpad) },
                        //shortcut = KeyStroke(Key.D)
                    )
                    Item(
                        "Pane Manager Debugger",
                        onClick = { windowManager.get().openDebugWindow(paneManagerDebug) },
                        //shortcut = KeyStroke(Key.P)
                    )
                    Item(
                        "Navigation Hmi Debugger",
                        onClick = { windowManager.get().openDebugWindow(hmiNavigatorDebugWindow) },
                    )
                    Item(
                        "Theme Selector",
                        onClick = { windowManager.get().openDebugWindow(themeSelectorDebugWindow)}
                    )
                    Item(
                        "Theme Designer",
                        onClick = { windowManager.get().openDebugWindow(themeDesignerDebugWindow)}
                    )
                    Item(
                        "Pico Comms Debug",
                        onClick = { windowManager.get().openDebugWindow(picoCommsDebugWindow)}
                    )
                    Item(
                        "Matrix Chat Debug",
                        onClick = { windowManager.get().openDebugWindow(matrixServiceDebugWindow) }
                    )
                    Item(
                        "Agenda Parts Debug",
                        onClick = { windowManager.get().openDebugWindow(agendaPartsDebugWindow) }
                    )
                    Item(
                        "Calendar (PIM Bridge) Debug",
                        onClick = { windowManager.get().openDebugWindow(calendarDebugWindow) }
                    )
                    Item(
                        "Mail (PIM Bridge) Debug",
                        onClick = { windowManager.get().openDebugWindow(mailDebugWindow) }
                    )
                    Item(
                        "Contacts (PIM Bridge) Debug",
                        onClick = { windowManager.get().openDebugWindow(contactsDebugWindow) }
                    )
                    Item(
                        "Weather GUI Debug",
                        onClick = { windowManager.get().openDebugWindow(weatherAppViewDebugWindow) }
                    )
                }
                Menu("Configuration") {
                    Item(
                        "Disable Debug Menu and Quit",
                        onClick = {
                            configurationStorage.config[E39Config.LoadingWindowConfig.hideMenuBehindLoading] = true
                            windowManager.get().exitApplication()
                        }
                    )
                    Item("View Device Configuration",
                        onClick = { windowManager.get().openDebugWindow(deviceConfigurationViewerWindow) }
                    )
                    Item(
                        "Configure Window Manager",
                        onClick = { windowManager.get().openDebugWindow(windowManagerConfigSetupWindow) }
                    )
                }
            }
        }

        val kiosk = E39Config.WindowManagerConfig.isKiosk(configurationStorage.config)
        val useDesktopBg = configurationStorage.config[E39Config.LoadingWindowConfig.useDesktopBackground]
        val desktopBgPath = configurationStorage.config[E39Config.LoadingWindowConfig.desktopBackgroundPath]
        val desktopBitmap = remember(kiosk, useDesktopBg, desktopBgPath) {
            loadKioskDesktopBackground(
                isKiosk = kiosk,
                useDesktopBackground = useDesktopBg,
                path = desktopBgPath,
            )
        }

        if (desktopBitmap != null) {
            Image(
                bitmap = desktopBitmap,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.None,
                modifier = Modifier.fillMaxSize()
                    .background(Color.Black)
                    .clickable {
                        openMenuWindow()
                    }
            )
        } else {
            Image(
                painter = painterResource(Res.drawable.bmw_navigation),
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
                    .background(Color.Black)
                    .clickable {
                        openMenuWindow()
                    }
            )
        }

        if (configurationStorage.config[E39Config.LoadingWindowConfig.autoLaunchHmi]) {
            LaunchedEffect(true) {
                delay(configurationStorage.config[E39Config.LoadingWindowConfig.autoLaunchHmiDelay].toLong())
                openMenuWindow()
            }
        }

        if (configurationStorage.config[E39Config.LoadingWindowConfig.autoLaunchPlatformOnOpen]) {
            LaunchedEffect(true) {
                delay(100)
                withContext(Dispatchers.Default) {
                    runCatching { startPlatform() }
                        .onFailure { it.printStackTrace() }
                }
            }
        }
    }

    private fun openMenuWindow() {
        windowManager.get().openHmiMainWindow()
    }
}

internal fun loadKioskDesktopBackground(
    isKiosk: Boolean,
    useDesktopBackground: Boolean,
    path: String,
): ImageBitmap? {
    if (!isKiosk || !useDesktopBackground) return null
    val trimmed = path.trim()
    if (trimmed.isEmpty()) return null
    val file = File(trimmed)
    if (!file.isFile || !file.canRead()) return null
    return runCatching {
        SkiaImage.makeFromEncoded(file.readBytes()).toComposeImageBitmap()
    }.getOrNull()
}