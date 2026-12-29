package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.docs.explorer.ScreenDocPartitionExplorerScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import javax.inject.Named

/**
 * HMI Help menu providing access to interactive screen documentation and system info (#104).
 */
@ScreenDoc(
    screenName = "HelpScreen",
    description = "Help menu providing access to the interactive ScreenDoc Explorer and About screen (#104)",
    navigatesTo = [
        ScreenDoc.NavigateTo(ScreenDocPartitionExplorerScreen::class, linkDescription = "ScreenDoc Explorer"),
        ScreenDoc.NavigateTo(AboutScreen::class, linkDescription = "About"),
    ],
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class HelpScreen @Inject constructor(
    @param:Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "HelpScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = HelpScreen::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = {
        FullScreenMenu.OneColumnSmoothScreen(
            header = "Help",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = TAG,
            prependGoBackEntry = true,
            items = listOf(
                "ScreenDoc Explorer" to { navigateToNode(ScreenDocPartitionExplorerScreen::class.java) },
                "About" to { navigateToNode(AboutScreen::class.java) },
            ),
        )
    }
}
