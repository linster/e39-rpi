package ca.stefanm.ibus.gui.menu.widgets.themes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeEditorSidePane
import javax.inject.Inject

@ScreenDoc(
    screenName = "ThemeSelectorScreen",
    description = "Selects the active HMI color theme from built-in and custom theme files, or creates/edits themes in a live side-pane designer",
    navigatesTo = []
)
@ScreenDoc.AllowsGoBack
@SettingsScreenDocPartition
@AutoDiscover
class ThemeSelectorScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val themeConfigurationStorage: ThemeConfigurationStorage,
    private val themeRepository: ThemeRepository,
    private val themeEditorSidePane: ThemeEditorSidePane,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ThemeSelectorScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ThemeSelectorScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {

        val context = SmoothScroll.MenuWindowSmoothScrollContext(tag = TAG)
        val themes by themeRepository.themes.collectAsState()

        with(context) {
            OneColumnSmoothScreen(
                header = "Theme Selector",
                prependGoBackEntry = true,
                items = buildList<MenuItem> {
                    add(
                        TextMenuItem(
                            title = "New Theme...",
                            onClicked = {
                                themeEditorSidePane.openNewTheme(themeConfigurationStorage.shownTheme())
                            },
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Edit Current Theme...",
                            onClicked = {
                                themeEditorSidePane.openEditTheme(themeConfigurationStorage.shownTheme())
                            },
                        )
                    )
                    themes.forEach { theme ->
                        add(
                            TextMenuItem(
                                title = theme.friendlyName,
                                onClicked = {
                                    themeConfigurationStorage.setTheme(theme)
                                },
                            )
                        )
                    }
                }
            )
        }
    }
}