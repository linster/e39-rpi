package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.gui.apps.immich.ImmichSettingsScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicSettingsScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherAppSettingsScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.GriffinPowermateConfigScreen
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.generalSettings.BrightnessCompensationScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeLaunchMode
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeSession
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeWelcomeScreen
import ca.stefanm.ibus.gui.map.settings.MapSettingsMainScreen
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeSelectorScreen
import ca.stefanm.ibus.gui.networkInfo.NetworkInfoScreen
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.bluetoothPairing.BluetoothPairingMenu
import ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiRoot
import ca.stefanm.ibus.gui.map.settings.MapTileDownloaderScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.security.SecuritySettingsScreen
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "SettingsRootMenu",
    description = "The Root menu for visible settings",
    navigatesTo = [
        ScreenDoc.NavigateTo(BluetoothPairingMenu::class, linkDescription = "Bluetooth"),
        ScreenDoc.NavigateTo(AudioSettingsScreen::class, linkDescription = "Audio"),
        ScreenDoc.NavigateTo(MusicSettingsScreen::class, linkDescription = "Music Settings"),
        ScreenDoc.NavigateTo(MapSettingsMainScreen::class, linkDescription = "Map Settings"),
        ScreenDoc.NavigateTo(CarPlatformConfigScreen::class, linkDescription = "Car Platform Config"),
        ScreenDoc.NavigateTo(ThemeSelectorScreen::class, linkDescription = "Theme"),
        ScreenDoc.NavigateTo(NetworkInfoScreen::class, linkDescription = "Network Info"),
        ScreenDoc.NavigateTo(BrightnessCompensationScreen::class, linkDescription = "Brightness"),
        ScreenDoc.NavigateTo(BacklightSettingsScreen::class, linkDescription = "Backlight & Timeout"),
        ScreenDoc.NavigateTo(DisplayColorTestScreen::class, linkDescription = "Display Color Test"),
        ScreenDoc.NavigateTo(ExternalDisplaySettingsScreen::class, linkDescription = "HDMI / Display Output"),
        ScreenDoc.NavigateTo(BatteryDiagnosticsScreen::class, linkDescription = "Battery"),
        ScreenDoc.NavigateTo(UsbModeSettingsScreen::class, linkDescription = "USB Mode"),
        ScreenDoc.NavigateTo(ExpansionPortsSettingsScreen::class, linkDescription = "Expansion Ports"),
        ScreenDoc.NavigateTo(PowerMenuScreen::class, linkDescription = "Power"),
        ScreenDoc.NavigateTo(SecuritySettingsScreen::class, linkDescription = "Security"),
        ScreenDoc.NavigateTo(CardputerKeyboardSettingsScreen::class, linkDescription = "Cardputer Keyboard"),
        ScreenDoc.NavigateTo(OnDemandBackendsSettingsScreen::class, linkDescription = "PIM & Maps Backends"),
        ScreenDoc.NavigateTo(GriffinPowermateConfigScreen::class, linkDescription = "Griffin Powermate Sensitivity"),
        ScreenDoc.NavigateTo(FileManagerSettingsScreen::class, linkDescription = "File Manager Settings"),
        ScreenDoc.NavigateTo(WeatherAppSettingsScreen::class, linkDescription = "Weather App Settings"),
        ScreenDoc.NavigateTo(ImmichSettingsScreen::class, linkDescription = "Immich Settings"),
        ScreenDoc.NavigateTo(CacheSettingsScreen::class, linkDescription = "Storage & Caches"),
        ScreenDoc.NavigateTo(DateTimeScreen::class, linkDescription = "Date & Time"),
        ScreenDoc.NavigateTo(TimeZoneScreen::class, linkDescription = "Time Zone"),
        ScreenDoc.NavigateTo(OobeWelcomeScreen::class, linkDescription = "Setup Wizard (OOBE)"),
        ScreenDoc.NavigateTo(HelpScreen::class, linkDescription = "Help"),
        ScreenDoc.NavigateTo(AboutScreen::class, linkDescription = "About"),
    ]
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class SettingsRootMenu @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val configurationStorage: ConfigurationStorage,
    private val logger: Logger

) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = SettingsRootMenu::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            add("Bluetooth" to { navigateToNode(BluetoothPairingMenu::class.java) })
            add("Audio" to { navigateToNode(AudioSettingsScreen::class.java) })
            add("Music Settings" to { navigateToNode(MusicSettingsScreen::class.java) })
            add("Map Settings" to { navigateToNode(MapSettingsMainScreen::class.java) })
            add("Car Platform Config" to { navigateToNode(CarPlatformConfigScreen::class.java) })
            add("Theme" to { navigateToNode(ThemeSelectorScreen::class.java) })
            add("Network Info" to { navigateToNode(NetworkInfoScreen::class.java) })
            if (machineType.hasHardwareBacklight) {
                add("Backlight & Timeout" to { navigateToNode(BacklightSettingsScreen::class.java) })
            } else {
                add("Brightness" to { navigateToNode(BrightnessCompensationScreen::class.java) })
            }
            add("Display Color Test" to { navigateToNode(DisplayColorTestScreen::class.java) })
            if (machineType.hasExternalHdmiOutput) {
                add("HDMI / Display Output" to { navigateToNode(ExternalDisplaySettingsScreen::class.java) })
            }
            if (machineType.hasBattery) {
                add("Battery" to { navigateToNode(BatteryDiagnosticsScreen::class.java) })
            }
            if (machineType.hasUsbModeSwitch) {
                add("USB Mode" to { navigateToNode(UsbModeSettingsScreen::class.java) })
            }
            if (machineType.hasExpansionPortPower) {
                add("Expansion Ports" to { navigateToNode(ExpansionPortsSettingsScreen::class.java) })
            }
            if (machineType.hasPowerMenu) {
                add("Power" to { navigateToNode(PowerMenuScreen::class.java) })
            }
            add("Security" to { navigateToNode(SecuritySettingsScreen::class.java) })
            if (machineType.hasPhysicalKeyboard) {
                add("Cardputer Keyboard" to { navigateToNode(CardputerKeyboardSettingsScreen::class.java) })
            }
            if (machineType.hasOnDemandBackends) {
                add("PIM & Maps Backends" to { navigateToNode(OnDemandBackendsSettingsScreen::class.java) })
            }
            add("Griffin Powermate Sensitivity" to { navigateToNode(GriffinPowermateConfigScreen::class.java) })
            add("File Manager Settings" to { navigateToNode(FileManagerSettingsScreen::class.java) })
            add("Weather App Settings" to { navigateToNode(WeatherAppSettingsScreen::class.java) })
            add("Immich Settings" to { navigateToNode(ImmichSettingsScreen::class.java) })
            add("Storage & Caches" to { navigateToNode(CacheSettingsScreen::class.java) })
            add("Date & Time" to { navigateToNode(DateTimeScreen::class.java) })
            add("Time Zone" to { navigateToNode(TimeZoneScreen::class.java) })
            add("Setup Wizard (OOBE)" to { OobeWelcomeScreen.open(this, OobeSession(OobeLaunchMode.RE_RUN)) })
            add("Help" to { navigateToNode(HelpScreen::class.java) })
            add("About" to { navigateToNode(AboutScreen::class.java) })
        }

        FullScreenMenu.OneColumnSmoothScreen(
            header = "Settings",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = "SettingsRootMenu",
            prependGoBackEntry = true,
            items = items,
        )
    }
}