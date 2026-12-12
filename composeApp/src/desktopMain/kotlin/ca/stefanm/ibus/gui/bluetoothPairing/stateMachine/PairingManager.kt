package ca.stefanm.ibus.gui.bluetoothPairing.stateMachine

import ca.stefanm.ibus.gui.bluetoothPairing.ui.CurrentDeviceViewer
import ca.stefanm.ibus.gui.bluetoothPairing.ui.showCurrentDevice
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.bluetoothPairing.stateMachine.dbus.DBusConnectionOwner
import ca.stefanm.ibus.gui.bluetoothPairing.ui.MainBtMenu
import ca.stefanm.ibus.gui.bluetoothPairing.ui.UiResult
import ca.stefanm.ibus.gui.bluetoothPairing.stateMachine.dbus.DeviceListProvider
import ca.stefanm.ibus.gui.bluetoothPairing.ui.*
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import com.github.hypfvieh.bluetooth.wrapper.BluetoothDevice
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import org.bluez.Agent1
import org.bluez.AgentManager1
import org.bluez.Device1
import org.bluez.exceptions.BluezCanceledException
import org.bluez.exceptions.BluezDoesNotExistException
import org.bluez.exceptions.BluezRejectedException
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.exceptions.DBusException
import org.freedesktop.dbus.exceptions.DBusExecutionException
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.types.UInt16
import org.freedesktop.dbus.types.UInt32
import javax.inject.Inject


typealias Passkey = UInt32
typealias Entered = UInt16

@ApplicationScope
class PairingManager @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val dBusConnectionOwningComponent: DBusConnectionOwner,
    private val deviceListProvider: DeviceListProvider,
    private val logger: Logger,
    private val configurationStorage: ConfigurationStorage,
    private val notificationHub: NotificationHub
) {

    private companion object {
        const val TAG = "PairingManager"
        const val agentPath = "/pairing/agent"

        //BlueZ gives up on an agent request after 60 seconds.
        const val PIN_CONFIRMATION_TIMEOUT_MS = 55_000L
    }

    private val pairingManagerScope = CoroutineScope(
        CoroutineName("PairingManagerScope") + Dispatchers.IO
    )

    private var isDBusSetup = false
    private fun setupDBus() {
        if (!isDBusSetup) {
            listOf(
                dBusConnectionOwningComponent,
                deviceListProvider
            ).forEach { it.onSetup() }
            setupAgent()
            isDBusSetup = true
        }
    }

    private fun cleanupDBus() {
        if (isDBusSetup) {
            deviceListProvider.onCleanup()

            try {
                cleanupAgent()
            } catch (e : Exception) {
                logger.e(TAG, "Cleanup agent", e)
                throw e
            }

            dBusConnectionOwningComponent.onCleanup()
            isDBusSetup = false
        }
    }

    private lateinit var agentManager: AgentManager1

    private fun setupAgent() {
        try {
            dBusConnectionOwningComponent.getSystemBusConnection().exportObject(agentPath, agent)
        } catch (e : DBusException) {
            logger.e(TAG, "Export object exception", e)
        }

        //dBusConnectionOwningComponent.getSystemBusConnection().e
        //dBusConnectionOwningComponent.getSessionBusConnection()

        agentManager = dBusConnectionOwningComponent.getSystemBusConnection().getAgentManager() ?: error("Couldn't get the AgentManager")

        agentManager.RegisterAgent(
            DBusPath("" + agent.objectPath),
            "DisplayYesNo"
        )
        agentManager.RequestDefaultAgent(DBusPath(agent.objectPath))
    }

    private fun cleanupAgent() {
        logger.d(TAG, "Cleaning up agent() : $agentPath")
        try {
            agentManager.UnregisterAgent(DBusPath(agentPath))
        } catch (e : BluezDoesNotExistException) {
            logger.d(TAG, "Tried to unregister agent that didn't exist at $agentPath")
        }
        runCatching {
            dBusConnectionOwningComponent.getSystemBusConnection().unExportObject(agentPath)
        }
    }

    private fun DBusSystemConnection.getAgentManager() : AgentManager1? {
        val bluezUniqueBusId : String? = this.getRemoteObject(
            "org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java
        )?.GetNameOwner("org.bluez")

        return this.getRemoteObject(
            bluezUniqueBusId, //"org.bluez",
            "/org/bluez",
            AgentManager1::class.java
        )
    }

    //Keep track of which passkeys are okay to show, validate for connecting devices.
    private val passKeyMutex = Mutex()
    private val passKeyMap : MutableMap<DBusPath, Pair<Passkey, Entered>> = mutableMapOf()

    private val agent = object : Agent1 {

        override fun isRemote(): Boolean = false
        override fun getObjectPath(): String = agentPath

        override fun Release() {
            cleanupAgent()
        }

        override fun RequestPinCode(p0: DBusPath?): String {
            TODO("Not yet implemented")
        }

        override fun DisplayPinCode(p0: DBusPath?, p1: String?) {
            TODO("Not yet implemented")
        }

        override fun RequestPasskey(p0: DBusPath?): UInt32 {
            TODO("Not yet implemented")
        }

        override fun DisplayPasskey(_device: DBusPath?, _passkey: UInt32?, _entered: UInt16?) {
            logger.d(TAG, "Display PassKey: ${_passkey}, $_entered")
        }

        override fun RequestConfirmation(_device: DBusPath, p1: UInt32?) {
            logger.d("Agent1", "Request Confirmation: _device: $_device, passCode: ${p1?.toString()}")
            val device = dBusConnectionOwningComponent.getSystemBusConnection().getRemoteObject("org.bluez", _device.path) as Device1
            val btDevice = BluetoothDevice(device, dBusConnectionOwningComponent.getDeviceManager().adapter, _device.path, dBusConnectionOwningComponent.getSystemBusConnection())

            val pin = p1?.toInt()?.toString(10)?.padStart(6, '0') ?: "null"

            //BlueZ treats returning from this method as the user confirming the pin, so we have to
            //block here until the user has answered the pin screen. Returning straight away
            //let the pairing finish before the pin was ever shown.
            val decision = CompletableDeferred<Boolean>()
            pendingConfirmation?.cancel()
            pendingConfirmation = decision

            notificationHub.postNotificationBackground(Notification(
                image = Notification.NotificationImage.BLUETOOTH,
                topText = "Pairing Request",
                contentText = "Pin: ${pin}, Phone: ${btDevice.alias} \n Check the pin matches, then select yes on the phone and on the screen.",
                duration = Notification.NotificationDuration.LONG
            ))

            navigationNodeTraverser.navigateToNodeWithParameters(
                BluetoothPinConfirmationScreen::class.java,
                BluetoothPinConfirmationScreen.PinConfirmationParameters(
                    phoneName = btDevice.alias,
                    pin = pin
                )
            )

            val isApproved = try {
                runBlocking {
                    withTimeoutOrNull(PIN_CONFIRMATION_TIMEOUT_MS) { decision.await() }
                }
            } catch (e : CancellationException) {
                //BlueZ called Cancel(), or a newer request replaced this one.
                null
            } finally {
                if (pendingConfirmation === decision) {
                    pendingConfirmation = null
                }
            }

            when (isApproved) {
                true -> {
                    logger.i("Agent1", "Pin approved for ${btDevice.alias}")
                    btDevice.isTrusted = true
                }
                false -> {
                    val exception = BluezRejectedException("Rejected $_device with code $pin")
                    logger.e("Pairing Manager", "Rejected pairing", exception)
                    notificationHub.postNotificationBackground(
                        Notification(
                            image = Notification.NotificationImage.BLUETOOTH,
                            topText = "Error, Pairing Rejected",
                            contentText = "Phone: ${btDevice.alias}",
                            duration = Notification.NotificationDuration.SHORT
                        ))
                    throw exception
                }
                null -> {
                    leavePinConfirmationScreen()
                    throw BluezCanceledException("Pin confirmation for $_device was cancelled or timed out")
                }
            }
        }

        override fun RequestAuthorization(p0: DBusPath?) {
            //Do nothing to allow authorization to everything.
        }

        override fun AuthorizeService(p0: DBusPath?, p1: String?) {
            //Do nothing to allow authorization to everything.
        }

        override fun Cancel() {
            logger.i(TAG, "Agent Cancel() called")
            pendingConfirmation?.cancel()
        }
    }

    @Volatile
    private var pendingConfirmation : CompletableDeferred<Boolean>? = null

    private fun leavePinConfirmationScreen() {
        if (navigationNodeTraverser.isNodeVisible(BluetoothPinConfirmationScreen::class.java)) {
            navigationNodeTraverser.goBack()
        }
    }

    @Volatile
    private var pairingInProgressFor : String? = null

    private fun pairOrConnect(deviceMac : String) {
        if (pairingInProgressFor == deviceMac) {
            logger.w(TAG, "Already pairing with $deviceMac, ignoring request.")
            return
        }
        pairingInProgressFor = deviceMac

        //Pair() blocks until the pairing is finished, which includes waiting for the user
        //on the pin screen, so it must not run on the UI thread.
        pairingManagerScope.launch {
            try {
                val device = deviceListProvider.getDeviceForMac(deviceMac)
                pairAndConnectBluetoothDevice(device.asOps(), logger, TAG)
            } catch (e : Throwable) {
                logger.e(TAG, "Pair or connect failed for $deviceMac", e)
            } finally {
                pairingInProgressFor = null
            }
        }
    }

    private fun BluetoothDevice.asOps(): BluetoothDeviceOps = object : BluetoothDeviceOps {
        override val isPaired: Boolean get() = this@asOps.isPaired
        override var isTrusted: Boolean
            get() = this@asOps.isTrusted
            set(value) { this@asOps.isTrusted = value }
        override val isConnected: Boolean get() = this@asOps.isConnected
        override fun pair() { this@asOps.pair() }
        override fun connect() { this@asOps.connect() }
        override fun disconnect() { this@asOps.disconnect() }
    }

    private fun BluetoothDevice.toPairableDeviceOrNull(): PairableDeviceChooser.PairableDevice? =
        runCatching {
            val mac = address ?: return null
            PairableDeviceChooser.PairableDevice(
                address = mac,
                alias = alias ?: mac,
                isPaired = isPaired,
                isConnected = isConnected,
            )
        }.getOrNull()

    private fun BluetoothDevice.toCurrentDeviceOrNull(): CurrentDeviceViewer.CurrentDevice? =
        runCatching {
            val mac = address ?: return null
            CurrentDeviceViewer.CurrentDevice(
                address = mac,
                alias = alias ?: mac,
                isPaired = isPaired,
                isConnected = isConnected,
            )
        }.getOrNull()

    //Called straight from the pin screen, because the screen underneath it might not be
    //a bluetooth screen when the phone starts the pairing.
    fun onPinConfirmationAnswered(isApproved : Boolean) {
        pendingConfirmation?.complete(isApproved)
    }

    fun onLoadEmptyBtMenu() {
        //Setup all the things
        setupDBus()
        navigationNodeTraverser.navigateToNode(MainBtMenu::class.java)
    }
    fun onRequestNavigatorRoot() {
        //Shut down all the things
        cleanupDBus()
        navigationNodeTraverser.navigateToRoot()
    }
    fun onGoToBtMainMenu() {
        //Need to clean up everything
        navigationNodeTraverser.cleanupBackStackDescendentsOf(BtEmptyMenu::class.java)
        navigationNodeTraverser.navigateToNode(MainBtMenu::class.java)
    }

    fun requestCurrentConnectedDevicesViewer() {
        //This is where we need to navigate to the current device screen with
        //info.
        navigationNodeTraverser.showCurrentDeviceList(
            deviceListProvider.getDevices()
                .map { list ->
                    list.mapNotNull { it.toPairableDeviceOrNull() }
                        .filter { it.isConnected || it.isPaired }
                }
                .shareIn(GlobalScope, SharingStarted.WhileSubscribed())
        )
    }

    fun requestPairNewDevice() {
        navigationNodeTraverser.showPairableDevices(
            deviceListProvider.getDevices()
                .map { list ->
                    list.mapNotNull { it.toPairableDeviceOrNull() }
                }
                .shareIn(GlobalScope, SharingStarted.WhileSubscribed())
        )
    }

    fun onUiResult(uiResult: UiResult) {
        when (uiResult) {
            CurrentDeviceChooser.CurrentDeviceChooserResult.Cancelled -> navigationNodeTraverser.goBack()
            is CurrentDeviceChooser.CurrentDeviceChooserResult.RequestViewDevice -> {
                navigationNodeTraverser.showCurrentDevice(
                    deviceListProvider.getLiveDevice(uiResult.device.address)
                        .mapNotNull { it.toCurrentDeviceOrNull() }
                )
            }
            PairableDeviceChooser.PairableDeviceChooserResult.Cancelled -> {
                // PairableDeviceChooser already navigated back via setResultAndGoBack().
            }
            is PairableDeviceChooser.PairableDeviceChooserResult.RequestPairToDevice -> {
                pairOrConnect(uiResult.device.address)
            }

            CurrentDeviceViewer.ViewResult.Cancelled -> {
                navigationNodeTraverser.goBack()
            }
            is CurrentDeviceViewer.ViewResult.DisconnectDevice -> {
                pairingManagerScope.launch {
                    runCatching {
                        deviceListProvider.getDeviceForMac(uiResult.device.address).disconnect()
                    }.onFailure { logger.e(TAG, "Disconnect Device Exception", it) }
                }
            }
            is CurrentDeviceViewer.ViewResult.ForgetDevice -> {
                pairingManagerScope.launch {
                    runCatching {
                        deviceListProvider.getDeviceForMac(uiResult.device.address).isTrusted = false
                    }.onFailure { logger.e(TAG, "Forget Device Exception", it) }
                }
            }
            is CurrentDeviceViewer.ViewResult.ConnectDevice -> {
                pairingManagerScope.launch {
                    try {
                        val device = deviceListProvider.getDeviceForMac(uiResult.device.address)
                        connectBluetoothDevice(device.asOps(), logger, TAG)
                    } catch (e: Throwable) {
                        logger.e(TAG, "Connect Device Exception", e)
                    }
                }
            }
            is CurrentDeviceViewer.ViewResult.SetDeviceForCarPlatform -> {
                configurationStorage.setBMBTPairedPhone(uiResult.device)
            }
            else -> {}
        }
    }

    fun clearCarPlatformBtDevice() {
        configurationStorage.clearBMBTPairedPhone()
    }
}

internal interface BluetoothDeviceOps {
    val isPaired: Boolean
    var isTrusted: Boolean
    val isConnected: Boolean
    fun pair()
    fun connect()
    fun disconnect()
}

internal fun pairAndConnectBluetoothDevice(
    device: BluetoothDeviceOps,
    logger: Logger,
    tag: String = "PairingManager",
) {
    var didPair = false
    if (!device.isPaired) {
        try {
            device.pair()
            didPair = true
        } catch (e: DBusExecutionException) {
            logger.e(tag, "RequestPairToDevice exception: $e", e)
            if (!device.isPaired) {
                runCatching { device.disconnect() }
            }
            return
        }
    }

    // Just Works speakers (e.g. JBL Charge) never invoke Agent1.RequestConfirmation,
    // so trust must be set here after pairing succeeds; otherwise BlueZ treats the
    // device as untrusted/temporary on subsequent errors and won't auto-reconnect.
    if (!device.isTrusted) {
        runCatching { device.isTrusted = true }
            .onFailure { logger.w(tag, "Failed to mark device trusted: ${it.message}") }
    }

    // Right after Pair() returns, BlueZ often still holds the temporary pairing ACL
    // open (isConnected == true) without any audio profiles connected yet; if we skip
    // connect(), BlueZ drops the idle ACL ~4 seconds later. Always call connect()
    // after a fresh pair so A2DP/AVRCP profiles come up immediately.
    if (didPair || !device.isConnected) {
        try {
            device.connect()
        } catch (e: DBusExecutionException) {
            logger.e(tag, "Connect after pairing failed", e)
        }
    }
}

internal fun connectBluetoothDevice(
    device: BluetoothDeviceOps,
    logger: Logger,
    tag: String = "PairingManager",
) {
    if (device.isPaired && !device.isTrusted) {
        runCatching { device.isTrusted = true }
            .onFailure { logger.w(tag, "Failed to mark device trusted: ${it.message}") }
    }
    if (!device.isConnected) {
        try {
            device.connect()
        } catch (e: DBusExecutionException) {
            logger.e(tag, "Connect Device Exception", e)
        }
    }
}