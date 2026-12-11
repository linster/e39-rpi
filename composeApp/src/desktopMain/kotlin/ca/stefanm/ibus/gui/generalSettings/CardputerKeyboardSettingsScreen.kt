package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyAction
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyBindings
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyboardSettingsRepository
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "CardputerKeyboardSettingsScreen",
    description = "Configure CardputerZero physical keyboard navigation & thumb-key bindings when no keyboard is open (#147)"
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class CardputerKeyboardSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val settingsRepository: CardputerKeyboardSettingsRepository,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = CardputerKeyboardSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val bindings by settingsRepository.bindings.collectAsState()

        val actionItems: List<Pair<String, NavigationNodeTraverser.() -> Unit>> =
            CardputerKeyAction.entries.map { action ->
                val display = CardputerKeyBindings.displayName(bindings.keyFor(action))
                "${action.label}: [$display]" to { openKeyPicker(action) }
            }

        val items: List<Pair<String, NavigationNodeTraverser.() -> Unit>> = actionItems + listOf(
            "Arrow & Enter Nav: ${if (bindings.arrowNavigationEnabled) "On" else "Off"}" to {
                settingsRepository.setArrowNavigationEnabled(!bindings.arrowNavigationEnabled)
            },
            "Reset to Defaults" to {
                confirmReset()
            },
        )

        FullScreenMenu.OneColumnSmoothScreen(
            header = "Cardputer Keyboard",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = "CardputerKeyboardSettings",
            prependGoBackEntry = true,
            items = items,
        )
    }

    private fun openKeyPicker(action: CardputerKeyAction) {
        val current = settingsRepository.bindings.value.keyFor(action)
        modalMenuService.showSidePaneOverlay(true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = action.label,
                tag = "CardputerKeyPicker_${action.name}",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    SidePanelMenu.InfoLabel(
                        "${action.description}\nCurrent: ${CardputerKeyBindings.displayName(current)}",
                        FontWeight.Normal,
                    )
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Type Custom Key...",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(false)
                            modalMenuService.showKeyboard(
                                Keyboard.KeyboardType.FULL,
                                prefilled = if (current == CardputerKeyBindings.NONE) "" else current,
                                onTextEntered = { entered ->
                                    if (entered.isNotBlank()) {
                                        settingsRepository.setKey(action, entered)
                                    }
                                },
                            )
                        },
                    ),
                ) + CardputerKeyBindings.PRESET_KEYS.map { preset ->
                    val label = CardputerKeyBindings.displayName(preset)
                    val mark = if (preset == current) "★ $label" else label
                    TextMenuItem(
                        title = mark,
                        onClicked = {
                            settingsRepository.setKey(action, preset)
                            modalMenuService.closeSidePaneOverlay(true)
                        },
                    )
                },
            )
        }
    }

    private fun confirmReset() {
        modalMenuService.showSidePaneOverlay(true) {
            SidePanelMenu.SidePanelMenu(
                title = "Reset Key Bindings",
                text = {
                    SidePanelMenu.InfoLabel(
                        "Restore defaults?\n1: Left, 2: Prev, 3: Next, 9: Click, 0: Right, Esc: Menu",
                        FontWeight.Normal,
                    )
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Cancel",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    ),
                    TextMenuItem(
                        title = "Reset Defaults",
                        onClicked = {
                            settingsRepository.resetToDefaults()
                            modalMenuService.closeSidePaneOverlay(true)
                        },
                    ),
                ),
            )
        }
    }
}
