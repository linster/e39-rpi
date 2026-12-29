package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeSelectorScreen
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobeThemeScreen",
    description = "Out-of-Box Experience (OOBE): Optional HMI color theme selection step (#194)",
    navigatesTo = [
        ScreenDoc.NavigateTo(ThemeSelectorScreen::class, linkDescription = "Choose Theme"),
        ScreenDoc.NavigateTo(OobePimSetupScreen::class, linkDescription = "Continue / Skip (with PIM)"),
        ScreenDoc.NavigateTo(OobeCompleteScreen::class, linkDescription = "Continue / Skip (no PIM)"),
    ]
)
@ScreenDoc.OptionalParameters(
    parameterType = OobeSession::class,
    reason = "Carries active OOBE wizard session state across steps; defaults to a fresh FIRST_BOOT session",
)
@ScreenDoc.AllowsGoBack
@SettingsScreenDocPartition
@OobeScreenDocPartition
@AutoDiscover
class OobeThemeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobeThemeScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobeThemeScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]

        // Live active theme from ThemeWrapper (updates immediately when ThemeSelectorScreen writes
        // to ThemeConfigurationStorage and pops back here).
        val activeTheme = ThemeWrapper.ThemeHandle.current
        val statusLine = OobeFlow.formatThemeStatus(activeTheme)

        fun goNext() {
            val next = OobeFlow.nextAfterTheme(machineType)
            navigationNodeTraverser.navigateToNodeWithParameters(next, session)
        }

        val items: List<MenuItem> = listOf(
            TextMenuItem(title = statusLine, isSelectable = false, onClicked = {}),
            TextMenuItem(
                title = "Choose Theme...",
                onClicked = {
                    navigationNodeTraverser.navigateToNode(ThemeSelectorScreen::class.java)
                }
            ),
            TextMenuItem(title = "Continue", onClicked = { goNext() }),
            TextMenuItem(title = "Skip", onClicked = { goNext() }),
            TextMenuItem(title = "Back", onClicked = { navigationNodeTraverser.goBack() }),
        )

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Theme",
            prependGoBackEntry = false,
            items = items,
        )
    }
}
