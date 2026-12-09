package ca.stefanm.ibus.car.pico.picoToPiParsers

import ca.stefanm.ibus.lib.hardwareDrivers.ibus.IbusCommsDebugMessage
import ca.stefanm.e39.proto.PicoToPiOuterClass
import ca.stefanm.ibus.annotations.services.PlatformServiceInfo
import ca.stefanm.ibus.car.bordmonitor.input.IBusDevice
import ca.stefanm.ibus.car.di.ConfiguredCarModule
import ca.stefanm.ibus.car.platform.LongRunningService
import ca.stefanm.ibus.car.platform.PicoToPiParserGroup
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.messages.IBusMessage
import ca.stefanm.ibus.lib.system.SystemPowerController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import java.time.Instant
import javax.inject.Inject
import javax.inject.Named

@PlatformServiceInfo(
    name = "ShutdownPiParser",
    description = "Soft power request from Pico to do an Init 0"
)
@PicoToPiParserGroup
class ShutdownPiParser internal constructor(
    val incomingMessages: MutableSharedFlow<IBusMessage>,
    private val commsDebugChannel: MutableSharedFlow<IbusCommsDebugMessage>,
    private val logger: Logger,
    private val notificationHub: NotificationHub,
    private val systemPowerController: SystemPowerController,
    private val coroutineScope: CoroutineScope,
    parsingDispatcher: CoroutineDispatcher,
    private val shutdownDelayMs: Long,
) : LongRunningService(coroutineScope, parsingDispatcher) {

    @Inject
    constructor(
        @Named(ApplicationModule.IBUS_MESSAGE_INGRESS) incomingMessages: MutableSharedFlow<IBusMessage>,
        @Named(ApplicationModule.IBUS_COMMS_DEBUG_CHANNEL) commsDebugChannel: MutableSharedFlow<IbusCommsDebugMessage>,
        logger: Logger,
        notificationHub: NotificationHub,
        systemPowerController: SystemPowerController,
        @Named(ConfiguredCarModule.SERVICE_COROUTINE_SCOPE) coroutineScope: CoroutineScope,
        @Named(ConfiguredCarModule.SERVICE_COROUTINE_DISPATCHER) parsingDispatcher: CoroutineDispatcher,
    ) : this(
        incomingMessages = incomingMessages,
        commsDebugChannel = commsDebugChannel,
        logger = logger,
        notificationHub = notificationHub,
        systemPowerController = systemPowerController,
        coroutineScope = coroutineScope,
        parsingDispatcher = parsingDispatcher,
        shutdownDelayMs = 2_000L,
    )

    companion object {
        const val TAG = "ShutdownPiParser"
    }

    override suspend fun doWork() {
        incomingMessages.filter {
            it.sourceDevice == IBusDevice.PICO && it.destinationDevice == IBusDevice.PI
        }.collect {

            val message = try {
                PicoToPiOuterClass.PicoToPi.parser().parseFrom(it.data.toByteArray())
            } catch (e: Throwable) {
                logger.e(TAG, "Could not parse protobuf", e)
                return@collect
            }

            if (message.messageType == PicoToPiOuterClass.PicoToPi.MessageType.PiSoftPowerShutdown) {
                commsDebugChannel.emit(
                    IbusCommsDebugMessage.IncomingMessage.PicoToPiMessage(
                        Instant.now(),
                        it,
                        message
                    )
                )
                shutdownPi()
            }
        }
    }

    private suspend fun shutdownPi() {
        logger.w(TAG, "Pico asked to shut down")
        notificationHub.postNotificationBackground(
            Notification(
                Notification.NotificationImage.ALERT_TRIANGLE,
                "Shutting down",
                "The Pico asked to shut down the computer"
            )
        )
        if (shutdownDelayMs > 0L) {
            delay(shutdownDelayMs)
        }
        systemPowerController.poweroff().onFailure {
            notificationHub.postNotificationBackground(
                Notification(
                    Notification.NotificationImage.ALERT_OCTAGON,
                    "Can't shut down",
                    it.message ?: it.toString()
                )
            )
        }
    }
}
