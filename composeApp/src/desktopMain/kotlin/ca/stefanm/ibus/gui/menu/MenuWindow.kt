package ca.stefanm.ibus.gui.menu

import ca.stefanm.ibus.gui.map.widget.tile.LocalMapTileServices
import ca.stefanm.ibus.gui.map.widget.tile.MapTileServices
import ca.stefanm.ibus.gui.map.widget.tile.TileFetcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowSize
import ca.stefanm.ibus.gui.menu.display.DisplayMetricsRepository
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeConfigurationStorage
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.di.DaggerApplicationComponent
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.notifications.toView
import ca.stefanm.ibus.gui.menu.osd.OsdBanner
import ca.stefanm.ibus.gui.menu.osd.OsdHub
import ca.stefanm.ibus.gui.menu.widgets.backlight.ScreenBlankOverlay
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BmwFullScreenBottomBar
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarClock
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.*
import ca.stefanm.ibus.gui.apps.gallery.impl.AutoSlideshowController
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightRepository
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.system.backends.OnDemandBackendsCoordinator
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.awt.Window
import java.awt.event.*
import java.awt.event.KeyEvent.*
import javax.inject.Inject
import javax.inject.Named


@ApplicationScope
@Stable
class MenuWindow @Inject constructor(
    private val navigator: Navigator,
    private val logger: Logger,
    private val notificationHub: NotificationHub,
    private val modalMenuService: ModalMenuService,

    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,

    @Named(ApplicationModule.KNOB_LISTENER_MODAL)
    private val knobListenerServiceModal: KnobListenerService,

    private val configurationStorage: ConfigurationStorage,
    private val themeConfigurationStorage: ThemeConfigurationStorage,
    @Named(ApplicationModule.INPUT_EVENTS_WRITER) val inputEventsWriter : MutableSharedFlow<ca.stefanm.ibus.car.bordmonitor.input.InputEvent>,

    private val bottomBarController: BottomBarController,

    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val tileFetcher: TileFetcher,
    private val displayMetricsRepository: DisplayMetricsRepository,
    private val osdHub: OsdHub,
    private val backlightRepository: BacklightRepository,
    private val screenTimeoutController: ScreenTimeoutController,
    private val onDemandBackendsCoordinator: OnDemandBackendsCoordinator,
    private val autoSlideshowController: AutoSlideshowController,
) : WindowManager.E39Window {

    companion object {
        val MenuWindowKnobListener = compositionLocalOf { DaggerApplicationComponent.create().knobListenerServiceMain() }
        val MenuWindowLogger = compositionLocalOf { DaggerApplicationComponent.create().logger() }
        val MenuWindowNavigationNodeTraverser = compositionLocalOf { DaggerApplicationComponent.create().navigationNodeTraverser() }
    }

    override val title: String
        get() = "BMW E39 Nav Menu"

    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.OVER_MAIN

    override val size get() = displayMetricsRepository.metrics.value.windowSize

    override fun content(): @Composable WindowScope.() -> Unit = {
        LaunchedEffect(Unit) {
            onDemandBackendsCoordinator.run()
        }
        LaunchedEffect(Unit) {
            autoSlideshowController.run(navigator, navigationNodeTraverser, modalMenuService)
        }
        val displayMetrics by displayMetricsRepository.metrics.collectAsState()
        val osDensity = LocalDensity.current
        // Scale the entire canonical 1x (400x234 dp) HMI via LocalDensity, locking fontScale = 1f
        // so desktop text-scaling-factor (e.g. X11 125%/175%) never inflates sp relative to dp (#133).
        val hmiDensity = remember(osDensity.density, displayMetrics.effectiveDensityScale) {
            Density(
                density = osDensity.density * displayMetrics.effectiveDensityScale,
                fontScale = 1f,
            )
        }
        CompositionLocalProvider(
            LocalDensity provides hmiDensity,
            KeyboardWindowProvider.Window provides window,
            MenuWindowKnobListener provides knobListenerServiceMain,
            MenuWindowNavigationNodeTraverser provides navigationNodeTraverser,
            LocalDisplayMetrics provides displayMetrics,
            // The map's tiles: the app's fetcher and settings, once
            // for the window (not a Dagger component per tile).
            LocalMapTileServices provides remember { MapTileServices(tileFetcher, configurationStorage, logger) },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { size ->
                        if (size.width > 0 && size.height > 0) {
                            displayMetricsRepository.updateActualScreenPx(
                                (size.width / osDensity.density).toInt(),
                                (size.height / osDensity.density).toInt(),
                            )
                        }
                    }
            ) {
                rootContent()
            }
        }
    }

    override val tag: Any
        get() = this

    @Composable
    private fun rootContent() {

        ThemeWrapper.ThemedUiWrapper(
            themeConfigurationStorage.getTheme().collectAsState(themeConfigurationStorage.getStoredTheme()).value
        ) {
            PaneManager(
                banner = null,
                sideSplit = @Composable {
                    modalMenuService.sidePaneOverlay.collectAsState().value.let {
                        CompositionLocalProvider(
                            MenuWindowKnobListener provides knobListenerServiceModal
                        ) {
                            it.ui?.invoke()
                        }
                    }
                },
                darkenBackgroundOnSideSplitDisplay = modalMenuService.sidePaneOverlay.collectAsState().value.darkenBackground,
                sideSplitVisible = modalMenuService.sidePaneOverlay.collectAsState().value.ui != null,
                bottomPanel = {
                    bottomBarController.BottomPanelView()
                },
                topPopIn = {
                    notificationHub.currentNotification.collectAsState().value?.toView()
                },
                topPopInVisible = notificationHub.currentNotificationIsVisible.collectAsState(false).value,
                mainContent = {
                    Box(
                        Modifier.fillMaxSize()
                    ) {
                        val currentNode = navigator.mainContentScreen.collectAsState()

                        logger.d("MenuWindow", currentNode.value.node.thisClass.canonicalName)
                        logger.d("MenuWindow", currentNode.value.incomingResult.toString())


                        CompositionLocalProvider(
                            MenuWindowKnobListener provides knobListenerServiceMain
                        ) {
                            with(currentNode.value) {
                                node.provideMainContent().invoke(incomingResult)
                            }
                        }

                    }
                },
                mainContentOverlay = {
                    modalMenuService.modalMenuOverlay.collectAsState().value.let {
                        it?.invoke()
                    }
                },
                osdOverlay = {
                    osdHub.currentOsd.collectAsState().value?.let { message ->
                        OsdBanner(message = message)
                    }
                },
                osdOverlayVisible = osdHub.isOsdVisible.collectAsState(false).value,
                fullScreenCover = {
                    ScreenBlankOverlay(
                        backlightRepository = backlightRepository,
                        screenTimeoutController = screenTimeoutController,
                    )
                },
            )
        }
    }
}