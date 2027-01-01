package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.generalSettings.SettingsRootMenu
import ca.stefanm.ibus.gui.menu.BMWMainMenu
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyboardSettingsRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobeWelcomeScreen",
    description = "Out-of-Box Experience (OOBE) Screen 1: Welcome & controls overview (#192)",
    navigatesTo = [
        ScreenDoc.NavigateTo(OobeBackendsScreen::class, linkDescription = "Continue (CardputerZero)"),
        ScreenDoc.NavigateTo(OobeWifiScreen::class, linkDescription = "Continue (Wi-Fi setup)"),
        ScreenDoc.NavigateTo(OobeTimezoneScreen::class, linkDescription = "Continue (Surface RT, skips Wi-Fi)"),
        ScreenDoc.NavigateTo(BMWMainMenu::class, linkDescription = "Skip setup (first boot)"),
        ScreenDoc.NavigateTo(SettingsRootMenu::class, linkDescription = "Skip setup (re-run)"),
    ]
)
@ScreenDoc.OptionalParameters(
    parameterType = OobeSession::class,
    reason = "Carries launch mode (first-boot vs manual rerun); defaults to a fresh FIRST_BOOT session",
)
@SettingsScreenDocPartition
@OobeScreenDocPartition
@AutoDiscover
class OobeWelcomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
    private val cardputerKeyboardSettingsRepository: CardputerKeyboardSettingsRepository,
    private val hardwareKeyboardRepository: HardwareKeyboardRepository,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobeWelcomeScreen"

        fun open(
            traverser: NavigationNodeTraverser,
            session: OobeSession = OobeSession(OobeLaunchMode.FIRST_BOOT),
        ) {
            traverser.navigateToNodeWithParameters(OobeWelcomeScreen::class.java, session)
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobeWelcomeScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val bindings by cardputerKeyboardSettingsRepository.bindings.collectAsState()
        val isPhysicalKeyboardConnected by hardwareKeyboardRepository.isPhysicalKeyboardConnected.collectAsState()

        val controlHint = OobeFlow.formatControlHint(machineType, bindings, isPhysicalKeyboardConnected)

        val items: List<MenuItem> = listOf(
            TextMenuItem(title = "Welcome to e39-rpi!", isSelectable = false, onClicked = {}),
            TextMenuItem(title = controlHint, isSelectable = false, onClicked = {}),
            TextMenuItem(
                title = "Continue",
                onClicked = {
                    val next = OobeFlow.nextAfterWelcome(machineType)
                    navigationNodeTraverser.navigateToNodeWithParameters(next, session)
                }
            ),
            TextMenuItem(
                title = "Skip setup",
                onClicked = {
                    configurationStorage.config[E39Config.OobeConfig.completed] = true
                    if (session.launchMode == OobeLaunchMode.RE_RUN) {
                        navigationNodeTraverser.goBack()
                    } else {
                        navigationNodeTraverser.navigateToRoot()
                    }
                }
            ),
        )

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Welcome",
            prependGoBackEntry = false,
            items = items,
        )
    }
}
