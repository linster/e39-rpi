package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.system.backends.OnDemandBackendsRepository
import ca.stefanm.ibus.lib.system.backends.OnDemandBackendsSettingsRepository
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "OnDemandBackendsSettingsScreen",
    description = "Configure CardputerZero on-demand PIM/Maps backend pausing and BottomBar status chips (e39-rpi-yocto#59)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class OnDemandBackendsSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val repository: OnDemandBackendsRepository,
    private val settingsRepository: OnDemandBackendsSettingsRepository,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OnDemandBackendsSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val status by repository.status.collectAsState()
        val settings by settingsRepository.settings.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            repository.refresh()
        }

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            val suffix = if (repository.isFake) " (sim)" else ""
            add("PIM backend: ${status.pim.label}$suffix" to {})
            add("Maps backend: ${status.maps.label}$suffix" to {})
            status.lastError?.let { err ->
                add("Last error: $err" to {})
            }
            add("Auto pause/resume backends: ${if (settings.enabled) "On" else "Off"}" to {
                settingsRepository.setEnabled(!settings.enabled)
            })
            add("Show PIM chip in status bar: ${if (settings.showPimStatusChip) "On" else "Off"}" to {
                settingsRepository.setShowPimStatusChip(!settings.showPimStatusChip)
            })
            add("Show Maps chip in status bar: ${if (settings.showMapsStatusChip) "On" else "Off"}" to {
                settingsRepository.setShowMapsStatusChip(!settings.showMapsStatusChip)
            })
            if (repository.canControl()) {
                add("Pause both backends now" to {
                    scope.launch { repository.stopAll() }
                })
                add("Start PIM (pause Maps)" to {
                    scope.launch { repository.switchToPim() }
                })
                add("Start Maps (pause PIM)" to {
                    scope.launch { repository.switchToMaps() }
                })
            }
        }

        FullScreenMenu.OneColumnSmoothScreen(
            header = "PIM & Maps Backends",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = "OnDemandBackendsSettings",
            prependGoBackEntry = true,
            items = items,
        )
    }
}
