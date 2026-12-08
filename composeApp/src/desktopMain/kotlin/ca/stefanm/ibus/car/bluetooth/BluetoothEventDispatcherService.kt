package ca.stefanm.ibus.car.bluetooth

import ca.stefanm.ibus.car.bluetooth.blueZdbus.FlowDbusConnector
import ca.stefanm.ibus.annotations.services.PlatformServiceInfo
import ca.stefanm.ibus.car.bordmonitor.input.TrackButton
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonPriority
import ca.stefanm.ibus.car.di.ConfiguredCarModule
import ca.stefanm.ibus.car.di.ConfiguredCarScope
import ca.stefanm.ibus.car.platform.BluetoothServiceGroup
import ca.stefanm.ibus.car.platform.LongRunningService
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import org.bluez.MediaPlayer1
import org.freedesktop.dbus.errors.UnknownObject
import javax.inject.Inject
import javax.inject.Named

@PlatformServiceInfo(
    name = "BluetoothEventDispatcherService",
    description = "Takes input events from IBUS and yeets them at DBus to change the track"
)
@BluetoothServiceGroup
@ConfiguredCarScope
class BluetoothEventDispatcherService @Inject constructor(
    private val trackButtonArbiter: TrackButtonArbiter,
    private val flowDbusConnector: FlowDbusConnector,

    private val logger: Logger,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_SCOPE) private val coroutineScope: CoroutineScope,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_DISPATCHER) parsingDispatcher: CoroutineDispatcher
) : LongRunningService(coroutineScope, parsingDispatcher) {

    @Volatile
    private var currentPlayer: MediaPlayer1? = null

    override suspend fun doWork() {
        val registration = trackButtonArbiter.register(
            name = "BluetoothEventDispatcherService",
            priority = TrackButtonPriority.BACKGROUND_FALLBACK,
            isActive = { currentPlayer != null },
        ) { button ->
            dispatchTrackButton(currentPlayer, button)
        }
        try {
            flowDbusConnector.getPlayer().collect { player ->
                currentPlayer = player
            }
        } finally {
            registration.unregister()
            currentPlayer = null
        }
    }

    private fun dispatchTrackButton(mediaPlayer1: MediaPlayer1?, button: TrackButton) {
        if (mediaPlayer1 == null) {
            logger.w("BT Dispatcher", "Attempting to dispatch to MediaPlayer where it doesn't exist.")
            return
        }
        try {
            when (button) {
                TrackButton.PREV -> mediaPlayer1.Previous()
                TrackButton.NEXT -> mediaPlayer1.Next()
            }
        } catch (e : UnknownObject) {
            logger.e("BT Dispatcher", "Unknown object?", e)
        }
    }
}