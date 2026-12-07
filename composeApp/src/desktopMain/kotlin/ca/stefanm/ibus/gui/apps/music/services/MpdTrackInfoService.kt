package ca.stefanm.ibus.gui.apps.music.services

import ca.stefanm.ibus.annotations.services.PlatformServiceInfo
import ca.stefanm.ibus.car.bluetooth.blueZdbus.TrackInfoPrinter
import ca.stefanm.ibus.car.di.ConfiguredCarModule
import ca.stefanm.ibus.car.di.ConfiguredCarScope
import ca.stefanm.ibus.car.platform.LongRunningService
import ca.stefanm.ibus.car.platform.MpdServiceGroup
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdPlayState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject
import javax.inject.Named

/**
 * Watches [MpdRepository.playbackState] and publishes the currently playing track's
 * `(title, artist, album)` to [TrackInfoPrinter] (feeding both the BMBT/cluster IBus display
 * and `NowPlayingTextFieldFlows` for `NowPlayingMenu`).
 *
 * Only publishes when MPD is actively playing and metadata changes (so 1s elapsed ticks never
 * spam IBus, and paused/stopped MPD never overwrites car radio or Bluetooth-sink track info).
 */
@PlatformServiceInfo(
    name = "MpdTrackInfoService",
    description = "Publishes currently playing MPD track metadata to TrackInfoPrinter (BMBT and NowPlayingMenu)."
)
@MpdServiceGroup
@ConfiguredCarScope
class MpdTrackInfoService @Inject constructor(
    private val mpdRepository: MpdRepository,
    private val trackInfoPrinter: TrackInfoPrinter,
    private val logger: Logger,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_SCOPE) coroutineScope: CoroutineScope,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_DISPATCHER) dispatcher: CoroutineDispatcher,
) : LongRunningService(coroutineScope, dispatcher) {

    companion object {
        const val TAG = "MpdTrackInfoService"
    }

    private data class PublishedTrack(
        val title: String,
        val artist: String,
        val album: String,
    )

    override suspend fun doWork() {
        var lastPublished: PublishedTrack? = null
        mpdRepository.playbackState.collect { state ->
            val song = state.currentSong
            if (state.playState != MpdPlayState.PLAY || song == null) {
                if (state.playState == MpdPlayState.STOP) {
                    lastPublished = null
                }
                return@collect
            }

            val next = PublishedTrack(
                title = song.displayTitle,
                artist = song.artist.orEmpty(),
                album = song.album.orEmpty(),
            )
            if (next == lastPublished) return@collect

            lastPublished = next
            logger.d(TAG, "Publishing MPD track info: '${next.title}' — '${next.artist}' (${next.album})")
            trackInfoPrinter.onNewTrackInfo(next.title, next.artist, next.album)
        }
    }
}
