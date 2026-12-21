package ca.stefanm.ibus.gui.apps.gallery.impl

import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

/**
 * Coordinates automatic slideshow triggers (#200):
 * 1. **Auto-start on HMI launch**: when [SlideshowTriggerMode.autoStartOnLaunch] is enabled,
 *    opens [AutoSlideshowScreen] once on HMI window startup.
 * 2. **Idle / screensaver trigger**: when [SlideshowTriggerMode.idleScreensaverEnabled] is enabled,
 *    monitors [ApplicationModule.INPUT_EVENTS] and launches [AutoSlideshowScreen] in
 *    [AutoSlideshowLaunchReason.IDLE_SCREENSAVER] mode after [AutoSlideshowSettings.idleTimeoutMinutes]
 *    of inactivity (returning cleanly to the previous screen on any input).
 */
@ApplicationScope
class AutoSlideshowController internal constructor(
    private val settingsRepository: SlideshowSettingsRepository,
    private val inputEvents: SharedFlow<InputEvent>,
    private val logger: Logger,
    private val idleTimeoutMsProvider: (AutoSlideshowSettings) -> Long,
) {
    @Inject
    constructor(
        settingsRepository: SlideshowSettingsRepository,
        @Named(ApplicationModule.INPUT_EVENTS) inputEvents: SharedFlow<InputEvent>,
        logger: Logger,
    ) : this(
        settingsRepository = settingsRepository,
        inputEvents = inputEvents,
        logger = logger,
        idleTimeoutMsProvider = { s -> s.idleTimeoutMinutes.toLong() * 60_000L },
    )

    companion object {
        const val TAG = "AutoSlideshowController"
    }

    @Volatile
    private var autoStartHandled = false

    suspend fun run(
        navigator: Navigator,
        navigationNodeTraverser: NavigationNodeTraverser,
        modalMenuService: ModalMenuService,
    ) {
        val currentSettings = settingsRepository.settings.value
        if (!autoStartHandled && currentSettings.triggerMode.autoStartOnLaunch) {
            autoStartHandled = true
            logger.i(TAG, "Auto-starting photo-frame slideshow on HMI launch")
            AutoSlideshowScreen.open(navigationNodeTraverser, AutoSlideshowLaunchReason.AUTO_START)
        } else {
            autoStartHandled = true
        }

        runIdleLoop(
            canLaunchScreensaver = {
                val screenClass = navigator.mainContentScreen.value.node.thisClass
                val blockedByScreen = screenClass == AutoSlideshowScreen::class.java ||
                    screenClass == VideoPlayerScreen::class.java
                val blockedByOverlay = modalMenuService.isKeyboardShowing.value ||
                    modalMenuService.modalMenuOverlay.value != null
                !blockedByScreen && !blockedByOverlay
            },
            onTriggerScreensaver = {
                logger.i(TAG, "Idle screensaver timeout reached; launching AutoSlideshowScreen")
                modalMenuService.closeSidePaneOverlay(true)
                AutoSlideshowScreen.open(navigationNodeTraverser, AutoSlideshowLaunchReason.IDLE_SCREENSAVER)
            },
        )
    }

    /** Pure, testable idle monitor loop driven by [inputEvents] and [settingsRepository]. */
    internal suspend fun runIdleLoop(
        canLaunchScreensaver: () -> Boolean,
        onTriggerScreensaver: () -> Unit,
    ) = coroutineScope {
        var timerJob: Job? = null

        fun reschedule() {
            timerJob?.cancel()
            val s = settingsRepository.settings.value
            if (!s.triggerMode.idleScreensaverEnabled) {
                timerJob = null
                return
            }
            val waitMs = idleTimeoutMsProvider(s).coerceAtLeast(50L)
            timerJob = launch {
                delay(waitMs)
                if (settingsRepository.settings.value.triggerMode.idleScreensaverEnabled && canLaunchScreensaver()) {
                    onTriggerScreensaver()
                }
            }
        }

        reschedule()

        val settingsJob = launch {
            settingsRepository.settings.collect {
                reschedule()
            }
        }
        val inputJob = launch {
            inputEvents.collect {
                reschedule()
            }
        }

        try {
            inputJob.join()
        } finally {
            timerJob?.cancel()
            settingsJob.cancel()
            inputJob.cancel()
        }
    }
}
