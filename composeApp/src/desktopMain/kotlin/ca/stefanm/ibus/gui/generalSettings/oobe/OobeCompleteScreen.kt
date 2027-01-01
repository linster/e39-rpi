package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderSettingsRepository
import ca.stefanm.ibus.gui.chat.service.MatrixService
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
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobeCompleteScreen",
    description = "Out-of-Box Experience (OOBE) Screen 4: Setup complete & fast subsequent PIM startup notice (#192)",
    navigatesTo = [
        ScreenDoc.NavigateTo(BMWMainMenu::class, linkDescription = "Finish (first boot)"),
        ScreenDoc.NavigateTo(SettingsRootMenu::class, linkDescription = "Finish (re-run from Settings)"),
    ]
)
@ScreenDoc.OptionalParameters(
    parameterType = OobeSession::class,
    reason = "Carries OOBE wizard completion outcomes to summarize; defaults to a fresh FIRST_BOOT session",
)
@SettingsScreenDocPartition
@OobeScreenDocPartition
@AutoDiscover
class OobeCompleteScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
    private val matrixService: MatrixService,
    private val newsreaderSettingsRepository: NewsreaderSettingsRepository,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobeCompleteScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobeCompleteScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)
        val matrixAccounts by matrixService.accounts.collectAsState()
        val newsreaderSettings by newsreaderSettingsRepository.settings.collectAsState()
        val matrixDripfeedSummary = OobeFlow.formatCompleteMatrixDripfeedSummary(matrixAccounts, newsreaderSettings)

        val summaryLines = when (session.pimOutcome) {
            OobePimOutcome.COMPLETED, OobePimOutcome.ALREADY_DONE -> listOf(
                "One-time PIM setup is complete!",
                "Future PIM startups won't take that long (~15 seconds instead of 7-10 min).",
            )
            OobePimOutcome.RUNNING_IN_BACKGROUND -> listOf(
                "PIM is finishing setup in the background and will notify you when ready.",
                "After this one-time setup, future PIM startups only take ~15 seconds.",
            )
            OobePimOutcome.SKIPPED -> listOf(
                "Setup is complete.",
                "The first time PIM starts it takes ~7-10 min once; future starts take ~15 s.",
            )
            OobePimOutcome.NOT_APPLICABLE -> listOf(
                "Setup is complete!",
            )
        }

        val items: List<MenuItem> = buildList {
            summaryLines.forEach { line ->
                add(TextMenuItem(title = line, isSelectable = false, onClicked = {}))
            }
            matrixDripfeedSummary?.let { line ->
                add(TextMenuItem(title = line, isSelectable = false, onClicked = {}))
            }
            add(
                TextMenuItem(
                    title = "You can re-run this anytime in Settings -> Setup Wizard (OOBE).",
                    isSelectable = false,
                    onClicked = {},
                )
            )
            add(
                TextMenuItem(
                    title = "Finish",
                    onClicked = {
                        configurationStorage.config[E39Config.OobeConfig.completed] = true
                        if (session.launchMode == OobeLaunchMode.RE_RUN) {
                            navigationNodeTraverser.navigateToNode(SettingsRootMenu::class.java)
                        } else {
                            navigationNodeTraverser.navigateToRoot()
                        }
                    }
                )
            )
        }

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "You're All Set!",
            prependGoBackEntry = false,
            items = items,
        )
    }
}
