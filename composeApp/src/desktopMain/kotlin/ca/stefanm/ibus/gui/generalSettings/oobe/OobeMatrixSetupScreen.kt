package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.screens.setup.LoginScreen
import ca.stefanm.ibus.gui.chat.screens.setup.MatrixAccountsScreen
import ca.stefanm.ibus.gui.chat.screens.setup.VerificationSetupScreen
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobeMatrixSetupScreen",
    description = "Out-of-Box Experience (OOBE): Optional Matrix account sign-in & device verification step (#275)",
    navigatesTo = [
        ScreenDoc.NavigateTo(LoginScreen::class, linkDescription = "Sign In / Add Matrix Account"),
        ScreenDoc.NavigateTo(MatrixAccountsScreen::class, linkDescription = "Manage Matrix Accounts"),
        ScreenDoc.NavigateTo(VerificationSetupScreen::class, linkDescription = "Verify Device"),
        ScreenDoc.NavigateTo(OobeDripfeedSetupScreen::class, linkDescription = "Continue / Skip"),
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
class OobeMatrixSetupScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val matrixService: MatrixService,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobeMatrixSetupScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobeMatrixSetupScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)

        LaunchedEffect(incoming) {
            if (incoming?.resultFrom == LoginScreen::class.java) {
                navigationNodeTraverser.consumeIncomingResult()
            }
        }

        val accounts by matrixService.accounts.collectAsState()
        val statusLine = OobeFlow.formatMatrixStatus(accounts)

        fun goNext() {
            navigationNodeTraverser.navigateToNodeWithParameters(OobeFlow.nextAfterMatrix(), session)
        }

        val items: List<MenuItem> = listOf(
            TextMenuItem(title = statusLine, isSelectable = false, onClicked = {}),
            TextMenuItem(
                title = if (accounts.isEmpty()) "Sign In to Matrix..." else "Add Matrix Account...",
                onClicked = {
                    LoginScreen.openAddAccount(
                        navigationNodeTraverser = navigationNodeTraverser,
                        returnToCallerOnFailure = true,
                    )
                },
            ),
            TextMenuItem(
                title = "Manage Matrix Accounts...",
                onClicked = {
                    navigationNodeTraverser.navigateToNode(MatrixAccountsScreen::class.java)
                },
            ),
            TextMenuItem(
                title = "Verify Device...",
                onClicked = {
                    if (accounts.size > 1) {
                        navigationNodeTraverser.navigateToNode(MatrixAccountsScreen::class.java)
                    } else {
                        val primary = matrixService.primaryAccountId()
                        if (primary != null) {
                            VerificationSetupScreen.openForAccount(navigationNodeTraverser, primary)
                        } else {
                            navigationNodeTraverser.navigateToNode(VerificationSetupScreen::class.java)
                        }
                    }
                },
            ),
            TextMenuItem(title = "Continue", onClicked = { goNext() }),
            TextMenuItem(title = "Skip", onClicked = { goNext() }),
            TextMenuItem(title = "Back", onClicked = { navigationNodeTraverser.goBack() }),
        )

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Matrix Setup",
            prependGoBackEntry = false,
            items = items,
        )
    }
}
