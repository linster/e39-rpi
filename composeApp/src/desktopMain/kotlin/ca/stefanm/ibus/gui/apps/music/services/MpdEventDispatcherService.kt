package ca.stefanm.ibus.gui.apps.music.services

import ca.stefanm.ibus.annotations.services.PlatformServiceInfo
import ca.stefanm.ibus.car.bordmonitor.input.TrackButton
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonPriority
import ca.stefanm.ibus.car.di.ConfiguredCarModule
import ca.stefanm.ibus.car.di.ConfiguredCarScope
import ca.stefanm.ibus.car.platform.LongRunningService
import ca.stefanm.ibus.car.platform.MpdServiceGroup
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import javax.inject.Inject
import javax.inject.Named

/**
 * Registers MPD as a [TrackButtonPriority.BACKGROUND_MEDIA] consumer with [TrackButtonArbiter],
 * dispatching `NextTrack`/`PrevTrack` to [MpdRepository] while MPD is actively playing.
 *
 * Automatically yields to foreground apps (e.g. `PdfViewerScreen`, `MessageReaderScreen`) and
 * falls back to Bluetooth AVRCP (`BACKGROUND_FALLBACK`) whenever MPD is paused or stopped.
 */
@PlatformServiceInfo(
    name = "MpdEventDispatcherService",
    description = "Dispatches steering-wheel and radio NextTrack/PrevTrack buttons to MPD via TrackButtonArbiter while playing."
)
@MpdServiceGroup
@ConfiguredCarScope
class MpdEventDispatcherService @Inject constructor(
    private val mpdRepository: MpdRepository,
    private val trackButtonArbiter: TrackButtonArbiter,
    private val logger: Logger,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_SCOPE) coroutineScope: CoroutineScope,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_DISPATCHER) dispatcher: CoroutineDispatcher,
) : LongRunningService(coroutineScope, dispatcher) {

    companion object {
        const val TAG = "MpdEventDispatcher"
    }

    override suspend fun doWork() {
        val registration = trackButtonArbiter.register(
            name = "MpdEventDispatcherService",
            priority = TrackButtonPriority.BACKGROUND_MEDIA,
            isActive = { mpdRepository.playbackState.value.isPlaying },
        ) { button ->
            val result = when (button) {
                TrackButton.NEXT -> mpdRepository.next()
                TrackButton.PREV -> mpdRepository.previous()
            }
            result.onFailure { e ->
                logger.w(TAG, "MPD $button failed: ${e.message}")
            }
        }
        try {
            awaitCancellation()
        } finally {
            registration.unregister()
        }
    }
}
