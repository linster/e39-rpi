package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.bluetoothPairing.BluetoothPairingMenu
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeLaunchMode
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeSession
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeWelcomeScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeSelectorScreen
import ca.stefanm.ibus.gui.networkInfo.NetworkInfoScreen
import ca.stefanm.ibus.gui.security.SecuritySettingsScreen
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import javax.inject.Named

internal fun buildSettingsRootMenuItems(
    machineType: MachineType,
): List<Pair<String, NavigationNodeTraverser.() -> Unit>> = buildList {
    // Connectivity
    add("Bluetooth" to { navigateToNode(BluetoothPairingMenu::class.java) })
    add("Network Info" to { navigateToNode(NetworkInfoScreen::class.java) })

    // Audio & Display
    add("Audio" to { navigateToNode(AudioSettingsScreen::class.java) })
    add("Theme" to { navigateToNode(ThemeSelectorScreen::class.java) })
    if (machineType.hasHardwareBacklight) {
        add("Backlight & Timeout" to { navigateToNode(BacklightSettingsScreen::class.java) })
    } else {
        add("Brightness" to { navigateToNode(BrightnessCompensationScreen::class.java) })
    }
    if (machineType.hasScreenBlankingPolicy) {
        add("Screen Blanking Policy" to { navigateToNode(SurfaceRtBlankingPolicyScreen::class.java) })
    }
    if (machineType.hasExternalHdmiOutput) {
        add("HDMI / Display Output" to { navigateToNode(ExternalDisplaySettingsScreen::class.java) })
    }
    add("Display Color Test" to { navigateToNode(DisplayColorTestScreen::class.java) })

    // Hardware & Input
    add("Car Platform Config" to { navigateToNode(CarPlatformConfigScreen::class.java) })
    if (machineType.hasPhysicalKeyboard) {
        add("Cardputer Keyboard" to { navigateToNode(CardputerKeyboardSettingsScreen::class.java) })
    }
    add("Griffin Powermate Sensitivity" to { navigateToNode(GriffinPowermateConfigScreen::class.java) })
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

    // Security, Storage & Backends
    add("Security" to { navigateToNode(SecuritySettingsScreen::class.java) })
    add("Storage & Caches" to { navigateToNode(CacheSettingsScreen::class.java) })
    if (machineType.hasOnDemandBackends) {
        add("PIM & Maps Backends" to { navigateToNode(OnDemandBackendsSettingsScreen::class.java) })
    }

    // Date & Time
    add("Date & Time" to { navigateToNode(DateTimeScreen::class.java) })
    add("Time Zone" to { navigateToNode(TimeZoneScreen::class.java) })

    // App Settings, Setup Wizard & Help / About
    add("App Settings" to { navigateToNode(AppSettingsScreen::class.java) })
    add("Setup Wizard (OOBE)" to { OobeWelcomeScreen.open(this, OobeSession(OobeLaunchMode.RE_RUN)) })
    add("Help & About" to { navigateToNode(HelpScreen::class.java) })
}

@ScreenDoc(
    screenName = "SettingsRootMenu",
    description = "The Root menu for visible settings",
    navigatesTo = [
        ScreenDoc.NavigateTo(BluetoothPairingMenu::class, linkDescription = "Bluetooth"),
        ScreenDoc.NavigateTo(NetworkInfoScreen::class, linkDescription = "Network Info"),
        ScreenDoc.NavigateTo(AudioSettingsScreen::class, linkDescription = "Audio"),
        ScreenDoc.NavigateTo(ThemeSelectorScreen::class, linkDescription = "Theme"),
        ScreenDoc.NavigateTo(BacklightSettingsScreen::class, linkDescription = "Backlight & Timeout"),
        ScreenDoc.NavigateTo(BrightnessCompensationScreen::class, linkDescription = "Brightness"),
        ScreenDoc.NavigateTo(SurfaceRtBlankingPolicyScreen::class, linkDescription = "Screen Blanking Policy"),
        ScreenDoc.NavigateTo(ExternalDisplaySettingsScreen::class, linkDescription = "HDMI / Display Output"),
        ScreenDoc.NavigateTo(DisplayColorTestScreen::class, linkDescription = "Display Color Test"),
        ScreenDoc.NavigateTo(CarPlatformConfigScreen::class, linkDescription = "Car Platform Config"),
        ScreenDoc.NavigateTo(CardputerKeyboardSettingsScreen::class, linkDescription = "Cardputer Keyboard"),
        ScreenDoc.NavigateTo(GriffinPowermateConfigScreen::class, linkDescription = "Griffin Powermate Sensitivity"),
        ScreenDoc.NavigateTo(BatteryDiagnosticsScreen::class, linkDescription = "Battery"),
        ScreenDoc.NavigateTo(UsbModeSettingsScreen::class, linkDescription = "USB Mode"),
        ScreenDoc.NavigateTo(ExpansionPortsSettingsScreen::class, linkDescription = "Expansion Ports"),
        ScreenDoc.NavigateTo(PowerMenuScreen::class, linkDescription = "Power"),
        ScreenDoc.NavigateTo(SecuritySettingsScreen::class, linkDescription = "Security"),
        ScreenDoc.NavigateTo(CacheSettingsScreen::class, linkDescription = "Storage & Caches"),
        ScreenDoc.NavigateTo(OnDemandBackendsSettingsScreen::class, linkDescription = "PIM & Maps Backends"),
        ScreenDoc.NavigateTo(DateTimeScreen::class, linkDescription = "Date & Time"),
        ScreenDoc.NavigateTo(TimeZoneScreen::class, linkDescription = "Time Zone"),
        ScreenDoc.NavigateTo(AppSettingsScreen::class, linkDescription = "App Settings"),
        ScreenDoc.NavigateTo(OobeWelcomeScreen::class, linkDescription = "Setup Wizard (OOBE)"),
        ScreenDoc.NavigateTo(HelpScreen::class, linkDescription = "Help & About"),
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

        FullScreenMenu.OneColumnSmoothScreen(
            header = "Settings",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = "SettingsRootMenu",
            prependGoBackEntry = true,
            items = buildSettingsRootMenuItems(machineType),
        )
    }
}
