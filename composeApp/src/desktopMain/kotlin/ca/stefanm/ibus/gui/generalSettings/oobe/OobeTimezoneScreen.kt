package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.generalSettings.TimeZoneScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.system.TimeZoneSettings
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobeTimezoneScreen",
    description = "Out-of-Box Experience (OOBE): Optional timezone confirmation & selection step (#194)",
    navigatesTo = [
        ScreenDoc.NavigateTo(TimeZoneScreen::class, linkDescription = "Change Timezone"),
        ScreenDoc.NavigateTo(OobeThemeScreen::class, linkDescription = "Continue / Skip"),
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
class OobeTimezoneScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val timeZoneSettings: TimeZoneSettings,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobeTimezoneScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobeTimezoneScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)

        // Read live timezone state each time this screen enters composition (e.g. after returning
        // from TimeZoneScreen via Go Back).
        val currentZone = timeZoneSettings.current()
        val currentMode = timeZoneSettings.mode()
        val statusLines = OobeFlow.formatTimezoneStatusLines(currentZone, currentMode)

        fun goNext() {
            navigationNodeTraverser.navigateToNodeWithParameters(OobeFlow.nextAfterTimezone(), session)
        }

        val items: List<MenuItem> = buildList {
            statusLines.forEach { line ->
                add(TextMenuItem(title = line, isSelectable = false, onClicked = {}))
            }
            add(
                TextMenuItem(
                    title = "Change Timezone...",
                    onClicked = {
                        navigationNodeTraverser.navigateToNode(TimeZoneScreen::class.java)
                    }
                )
            )
            add(TextMenuItem(title = "Continue", onClicked = { goNext() }))
            add(TextMenuItem(title = "Skip", onClicked = { goNext() }))
            add(TextMenuItem(title = "Back", onClicked = { navigationNodeTraverser.goBack() }))
        }

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Timezone",
            prependGoBackEntry = false,
            items = items,
        )
    }
}
