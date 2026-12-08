package ca.stefanm.ibus.gui.apps.music.services

import ca.stefanm.ibus.annotations.services.PlatformServiceInfo
import ca.stefanm.ibus.car.audio.nowPlayingReader.NowPlayingTextFieldFlows
import ca.stefanm.ibus.car.bluetooth.blueZdbus.TrackInfoPrinter
import ca.stefanm.ibus.car.di.ConfiguredCarScope
import ca.stefanm.ibus.car.platform.MpdServiceGroup
import ca.stefanm.ibus.car.platform.Service
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject

/**
 * [TrackInfoPrinter] member in `@MpdServiceGroup` wired into `CompositeTrackInfoPrinter`.
 *
 * Updates `NowPlayingTextFieldFlows.radioTextFieldsFlow` (`t5 = track, t6 = artist`) and logs
 * track transitions so `NowPlayingMenu` receives MPD track info even when `@BluetoothServiceGroup`
 * is not enabled (e.g. QEMU with `E39_QEMU_BT=off`).
 */
@PlatformServiceInfo(
    name = "MpdTrackInfoPrinter",
    description = "Writes MPD track info into NowPlayingTextFieldFlows for NowPlayingMenu."
)
@MpdServiceGroup
@ConfiguredCarScope
class MpdTrackInfoPrinter @Inject constructor(
    private val logger: Logger,
) : Service, TrackInfoPrinter {

    @Volatile
    private var isRunning = false

    override fun onCreate() {
        isRunning = true
    }

    override fun onShutdown() {
        isRunning = false
    }

    override suspend fun onNewTrackInfo(track: String, artist: String, album: String) {
        if (!isRunning) return
        logger.i("MpdTrackInfoPrinter", "New track: $track, $artist, $album")
        NowPlayingTextFieldFlows.radioTextFieldsFlow.emit(
            NowPlayingTextFieldFlows.radioTextFieldsFlow.value.copy(
                t5 = track,
                t6 = artist,
            )
        )
    }
}
