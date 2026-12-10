package ca.stefanm.ibus.lib.hardwareDrivers.battery

import ca.stefanm.ibus.annotations.services.PlatformServiceInfo
import ca.stefanm.ibus.car.di.ConfiguredCarModule
import ca.stefanm.ibus.car.platform.BatteryServiceGroup
import ca.stefanm.ibus.car.platform.LongRunningService
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@PlatformServiceInfo(
    name = "BatteryMonitorService",
    description = "Polls /sys/class/power_supply and posts low-battery warnings on battery-powered handhelds (#128)."
)
@BatteryServiceGroup
class BatteryMonitorService @Inject constructor(
    private val batteryRepository: BatteryRepository,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_SCOPE) coroutineScope: CoroutineScope,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_DISPATCHER) parsingDispatcher: CoroutineDispatcher,
) : LongRunningService(coroutineScope, parsingDispatcher) {

    companion object {
        const val TAG = "BatteryMonitorService"
        const val POLL_INTERVAL_MS = 4_000L
    }

    private val warningTracker = BatteryWarningTracker()

    override suspend fun doWork() = coroutineScope {
        warningTracker.reset()

        val pollJob = if (!batteryRepository.isFake) {
            launch {
                while (isActive) {
                    batteryRepository.refresh()
                    delay(POLL_INTERVAL_MS)
                }
            }
        } else {
            null
        }

        try {
            batteryRepository.status.collect { status ->
                val event = warningTracker.evaluate(status) ?: return@collect
                if (status != null) {
                    postWarning(event, status)
                }
            }
        } finally {
            pollJob?.cancel()
        }
    }

    private fun postWarning(event: BatteryWarningEvent, status: BatteryStatus) {
        val pct = status.capacityPercent
        val notification = when (event) {
            BatteryWarningEvent.REMINDER_20 -> Notification(
                image = Notification.NotificationImage.ALERT_TRIANGLE,
                topText = "Battery Low ($pct%)",
                contentText = "Connect a charger soon",
            )
            BatteryWarningEvent.LOW_5 -> Notification(
                image = Notification.NotificationImage.ALERT_OCTAGON,
                topText = "Battery Very Low ($pct%)",
                contentText = "Plug in charger immediately",
            )
            BatteryWarningEvent.CRITICAL_3 -> Notification(
                image = Notification.NotificationImage.ALERT_OCTAGON,
                topText = "Battery Critical ($pct%)",
                contentText = "Shutting down soon unless charged",
            )
        }
        logger.w(TAG, "Posting $event notification ($pct%, ${status.chargeState})")
        notificationHub.postNotificationBackground(notification)
    }
}
