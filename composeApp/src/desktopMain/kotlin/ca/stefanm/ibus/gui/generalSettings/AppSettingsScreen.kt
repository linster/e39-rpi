package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerSettingsScreen
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowSettingsScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichSettingsScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicSettingsScreen
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderSettingsScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherAppSettingsScreen
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.map.settings.MapSettingsMainScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.pim.email.views.settings.MailSettingsScreen
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import javax.inject.Named

internal fun buildAppSettingsItems(
    machineType: MachineType,
): List<Pair<String, NavigationNodeTraverser.() -> Unit>> = buildList {
    add("File Manager Settings" to { navigateToNode(FileManagerSettingsScreen::class.java) })
    add("Immich Settings" to { navigateToNode(ImmichSettingsScreen::class.java) })
    if (machineType.hasPim) {
        add("Mail Settings" to { navigateToNode(MailSettingsScreen::class.java) })
    }
    add("Map Settings" to { navigateToNode(MapSettingsMainScreen::class.java) })
    add("Music Settings" to { navigateToNode(MusicSettingsScreen::class.java) })
    add("Newsreader Settings" to { navigateToNode(NewsreaderSettingsScreen::class.java) })
    add("Slideshow Settings" to { navigateToNode(AutoSlideshowSettingsScreen::class.java) })
    add("Weather App Settings" to { navigateToNode(WeatherAppSettingsScreen::class.java) })
}

/**
 * Grouped settings menu for standalone HMI applications (#271).
 */
@ScreenDoc(
    screenName = "AppSettingsScreen",
    description = "Grouped settings menu for standalone HMI applications",
    navigatesTo = [
        ScreenDoc.NavigateTo(FileManagerSettingsScreen::class, linkDescription = "File Manager Settings"),
        ScreenDoc.NavigateTo(ImmichSettingsScreen::class, linkDescription = "Immich Settings"),
        ScreenDoc.NavigateTo(MailSettingsScreen::class, linkDescription = "Mail Settings"),
        ScreenDoc.NavigateTo(MapSettingsMainScreen::class, linkDescription = "Map Settings"),
        ScreenDoc.NavigateTo(MusicSettingsScreen::class, linkDescription = "Music Settings"),
        ScreenDoc.NavigateTo(NewsreaderSettingsScreen::class, linkDescription = "Newsreader Settings"),
        ScreenDoc.NavigateTo(AutoSlideshowSettingsScreen::class, linkDescription = "Slideshow Settings"),
        ScreenDoc.NavigateTo(WeatherAppSettingsScreen::class, linkDescription = "Weather App Settings"),
    ],
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
class AppSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @param:Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val configurationStorage: ConfigurationStorage,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "AppSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = AppSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]

        FullScreenMenu.OneColumnSmoothScreen(
            header = "App Settings",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = TAG,
            prependGoBackEntry = true,
            items = buildAppSettingsItems(machineType),
        )
    }
}
