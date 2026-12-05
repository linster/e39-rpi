package ca.stefanm.ca.stefanm.ibus.gui.generalSettings.pico

import androidx.compose.runtime.Composable
import ca.stefanm.e39.proto.ConfigProtoKt
import ca.stefanm.e39.proto.ConfigProtoOuterClass.ConfigProto
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.pim.accounts.views.AddMailAccountScreen
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.e39.proto.PicoToPiOuterClass.PicoToPi
import ca.stefanm.e39.proto.configMessageOrNull
import ca.stefanm.e39.proto.copy
import ca.stefanm.ibus.car.bordmonitor.input.IBusDevice
import ca.stefanm.ibus.car.pico.messageFactory.PiToPicoMessageFactory
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.messages.IBusMessage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Named
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import javax.inject.Inject

@ScreenDoc(
    screenName = "PicoSettingsHomeScreen",
    description = "The root screen for other screens that configure the Pi Pico's config block"
)
@ScreenDoc.AllowsGoBack
@AutoDiscover
class PicoSettingsHomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val logger : Logger
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "PicoSettingsHomeScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = PicoSettingsHomeScreen::class.java

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = {

        //TODO grab the result and keep track of which one has changed.

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Pico Config",
            logTag = TAG,
            items = listOf(
                "Fetch Pico Configs" to {},
                "Bootsplash" to {},
                "Video Source on Startup" to {},
            )
        )
    }
}

interface PicoConfigSettingsScreen {
    fun provideMenuEntry(navigationNodeTraverser: NavigationNodeTraverser) : TextMenuItem
}

/**
 * Holds the Pico's config while the Pico settings screens edit it.
 *
 *  - [deviceConfig] is the last config the Pico reported (via [readConfig]).
 *  - [dirtyConfig] is the edited copy. It starts as a copy of [deviceConfig] and
 *    changes through [edit] / [saveChangedDirtyConfigProto].
 *  - [sendConfigToPico] pushes [dirtyConfig], reads the config back and checks
 *    that the Pico now has it.
 *
 * Application scoped so every settings screen shares the same instance.
 */
@ApplicationScope
class ConfigProtoInstanceManager @Inject constructor(
    @Named(ApplicationModule.IBUS_MESSAGE_INGRESS) private val incomingMessages : MutableSharedFlow<IBusMessage>,
    @Named(ApplicationModule.IBUS_MESSAGE_OUTPUT_CHANNEL) private val outgoingMessages : Channel<IBusMessage>,
    private val piToPicoMessageFactory: PiToPicoMessageFactory,
    private val logger : Logger,
) {

    companion object {
        const val TAG = "ConfigProtoInstanceManager"
        val READ_TIMEOUT = 3.seconds
        val PUSH_SETTLE_DELAY = 500.milliseconds
    }

    // Serializes reads and pushes so two responses can't get crossed.
    private val mutex = Mutex()

    private val _deviceConfig = MutableStateFlow<ConfigProto?>(null)
    val deviceConfig : StateFlow<ConfigProto?> = _deviceConfig.asStateFlow()

    private val _dirtyConfig = MutableStateFlow<ConfigProto?>(null)
    val dirtyConfig : StateFlow<ConfigProto?> = _dirtyConfig.asStateFlow()

    /** True once the Pico has confirmed it holds [dirtyConfig]. Any edit resets it. */
    var isDirtyPersisted = false
        private set

    val hasUnsavedChanges : Boolean
        get() = _dirtyConfig.value != null && _dirtyConfig.value != _deviceConfig.value

    /**
     * Asks the Pico for its config and stores it in [deviceConfig]. If nothing
     * has been edited yet, [dirtyConfig] starts as a copy of it.
     * Returns false if the Pico didn't answer within [READ_TIMEOUT].
     */
    suspend fun readConfig() : Boolean = mutex.withLock {
        val received = requestConfigFromPico() ?: return@withLock false
        _deviceConfig.value = received
        if (_dirtyConfig.value == null) {
            _dirtyConfig.value = received
        }
        true
    }

    /**
     * Reads one field of the edited config using the same Dsl accessors the
     * settings screens use, e.g. `read { videoSourceOnBoot }`.
     * Returns null if no config has been read yet.
     */
    fun <T> read(accessor : ConfigProtoKt.Dsl.() -> T) : T? {
        val config = _dirtyConfig.value ?: return null
        var result : T? = null
        config.copy { result = accessor() }
        return result
    }

    /**
     * Applies [mutator] to the edited config, e.g. `edit { videoSourceOnBoot = it }`.
     * Returns false if no config has been read yet.
     */
    fun edit(mutator : ConfigProtoKt.Dsl.() -> Unit) : Boolean {
        val base = _dirtyConfig.value ?: run {
            logger.w(TAG, "edit() called before a config was read from the Pico")
            return false
        }
        saveChangedDirtyConfigProto(base.copy(mutator))
        return true
    }

    fun saveChangedDirtyConfigProto(configProto: ConfigProto) {
        _dirtyConfig.value = configProto
        isDirtyPersisted = false
    }

    /** Throws away the edits and goes back to what the Pico last reported. */
    fun discardChanges() {
        _dirtyConfig.value = _deviceConfig.value
        isDirtyPersisted = false
    }

    /**
     * Pushes [dirtyConfig] to the Pico, reads the config back, and returns true
     * if the Pico now reports the same config.
     */
    suspend fun sendConfigToPico() : Boolean = mutex.withLock {
        val toSend = _dirtyConfig.value ?: run {
            logger.w(TAG, "sendConfigToPico() called with no config to send")
            return@withLock false
        }

        outgoingMessages.send(piToPicoMessageFactory.configPush(toSend))
        delay(PUSH_SETTLE_DELAY)

        val readBack = requestConfigFromPico() ?: run {
            logger.w(TAG, "Pico didn't answer the read-back after a config push")
            return@withLock false
        }
        _deviceConfig.value = readBack

        isDirtyPersisted = readBack == toSend
        if (!isDirtyPersisted) {
            logger.w(TAG, "Pico config after push doesn't match what was sent. Sent: $toSend Got: $readBack")
        }
        isDirtyPersisted
    }

    /**
     * Sends a ConfigStatusRequest and waits for the ConfigStatusResponse.
     * It starts listening before it sends the request, so a fast reply isn't missed.
     * Returns null on timeout. Call only with [mutex] held.
     */
    private suspend fun requestConfigFromPico() : ConfigProto? {
        return withTimeoutOrNull(READ_TIMEOUT) {
            incomingMessages
                .onSubscription {
                    outgoingMessages.send(piToPicoMessageFactory.configStatusRequest())
                }
                .filter { it.sourceDevice == IBusDevice.PICO && it.destinationDevice == IBusDevice.PI }
                .mapNotNull { message ->
                    val parsed = try {
                        PicoToPi.parser().parseFrom(message.data.toByteArray())
                    } catch (e : Throwable) {
                        return@mapNotNull null
                    }
                    if (parsed.messageType == PicoToPi.MessageType.ConfigStatusResponse) {
                        parsed.configMessageOrNull
                    } else {
                        null
                    }
                }
                .first()
        }.also {
            if (it == null) {
                logger.w(TAG, "Timed out after $READ_TIMEOUT waiting for ConfigStatusResponse")
            }
        }
    }
}

abstract class PicoEnumSettingsScreen<E : Enum<E>> constructor(
    open val shortLabel : String,
    open val description : String? = null,
    open val values : List<E>,
    open val accessor : ConfigProtoKt.Dsl.() -> E,
    open val mutator : ConfigProtoKt.Dsl.(new : E) -> Unit,
) : NavigationNode<PicoEnumSettingsScreen.Result>, PicoConfigSettingsScreen {

    sealed interface Result {
        object NoChange : Result
        data class NewValueSelected<R>(
            val value : R
        ) : Result
    }

    override fun provideMenuEntry(
        navigationNodeTraverser: NavigationNodeTraverser
    ) : TextMenuItem {
        return TextMenuItem(
            title = shortLabel,
            onClicked = {
                navigationNodeTraverser.navigateToNode(thisClass)
            }
        )
    }

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = {
        val context = SmoothScroll.MenuWindowSmoothScrollContext()
        with (context) {
            OneColumnSmoothScreen(
                header = shortLabel,
                logTag = thisClass.simpleName,
                prependGoBackEntry = false,
                items = buildList<MenuItem> {
                    add(
                        TextMenuItem(
                            title = "Go back without changes",
                            onClicked = {
                                context.navigationNodeTraverser().setResultAndGoBack(
                                    thisClass,
                                    Result.NoChange
                                )
                            }
                        )
                    )
                    description?.let {
                        add(
                            TextMenuItem(
                                title = it,
                                isSelectable = false,
                                onClicked = {}
                            )
                        )
                    }

                    add(
                        TextMenuItem(
                            title = "Current value: $accessor",
                            isSelectable = false,
                            onClicked = {}
                        )
                    )
                    values
                        .filter { it.name != "UNRECOGNIZED" }
                        .forEach { value ->
                            add(
                                TextMenuItem(
                                    title = value.name,
                                    onClicked = {
                                        context.navigationNodeTraverser().setResultAndGoBack(
                                            thisClass,
                                            Result.NewValueSelected(value)
                                        )
                                    }
                                )
                            )
                        }
                }
            )
        }
    }

}


abstract class PicoBooleanSettingsScreen constructor(
    open val shortLabel : String,
    open val description : String? = null,
    open val accessor : ConfigProtoKt.Dsl.() -> Boolean,
    open val mutator : ConfigProtoKt.Dsl.(new : Boolean) -> Unit,
) : NavigationNode<PicoBooleanSettingsScreen.Result>, PicoConfigSettingsScreen {

    sealed interface Result {
        object NoChange : Result
        data class Changed(val new : Boolean) : Result
    }

    override fun provideMenuEntry(
        navigationNodeTraverser: NavigationNodeTraverser
    ) : TextMenuItem {
        return TextMenuItem(
            title = shortLabel,
            onClicked = {
                navigationNodeTraverser.navigateToNode(thisClass)
            }
        )
    }

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = {

        val context = SmoothScroll.MenuWindowSmoothScrollContext()
        with (context) {
            OneColumnSmoothScreen(
                header = shortLabel,
                logTag = thisClass.simpleName,
                prependGoBackEntry = false,
                items = buildList<MenuItem> {
                    add(
                        TextMenuItem(
                            title = "Go back without changes",
                            onClicked = {
                                context.navigationNodeTraverser().setResultAndGoBack(
                                    thisClass,
                                    Result.NoChange
                                )
                            }
                        )
                    )
                    description?.let {
                        add(
                            TextMenuItem(
                                title = it,
                                isSelectable = false,
                                onClicked = {}
                            )
                        )
                    }
                    add(
                        TextMenuItem(
                            title = "Current value: $accessor",
                            isSelectable = false,
                            onClicked = {}
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Change to true",
                            onClicked = {
                                context.navigationNodeTraverser().setResultAndGoBack(
                                    thisClass,
                                    Result.Changed(true)
                                )
                            }
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Change to false",
                            onClicked = {
                                context.navigationNodeTraverser().setResultAndGoBack(
                                    thisClass,
                                    Result.Changed(false)
                                )
                            }
                        )
                    )
                }
            )
        }
    }
}

/**
 *
 *   If enabled, always turn on the Pi4 power supply when PICO starts up.
 *   bool alwaysTurnOnRpiOnStatup = 5;
 */
@AutoDiscover
class AlwaysTurnOnRpiOnStartupSettingsScreen @Inject constructor(

) : PicoBooleanSettingsScreen(
    shortLabel = "Always turn on RPI power supply when Pico Starts up",
    accessor = { alwaysTurnOnRpiOnStatup },
    mutator = { alwaysTurnOnRpiOnStatup = it }
) {
    override val thisClass: Class<out NavigationNode<Result>> =
        AlwaysTurnOnRpiOnStartupSettingsScreen::class.java
}

/**
 *
 *   //If enabled, send a packet to turn on BMBT screen
 *   bool alwaysTurnOnScreenOnIbusActivity = 6;
 */
@AutoDiscover
class AlwaysTurnScreenOnIbusActivitySettingsScreen @Inject constructor(

) : PicoBooleanSettingsScreen(
    shortLabel = "Always turn on screen when IBUS Activity",
    description = "When enabled, the pico sends a packet to turn the screen " +
            "on when there's IBUS activity in the car",
    accessor = { alwaysTurnOnScreenOnIbusActivity },
    mutator = { alwaysTurnOnScreenOnIbusActivity = it }
) {
    override val thisClass: Class<out NavigationNode<Result>> =
        AlwaysTurnScreenOnIbusActivitySettingsScreen::class.java
}


/**
 *  //If enabled, don't write log messages to USB UART, instead encode them as IBUS messages
 *             //for the USB UART, and print them to another UART as well.
 *   bool isIbusLogOutputEnabled = 2;
 */
@AutoDiscover
class IBusLogOutputEnabledSettingsScreen @Inject constructor(
) : PicoBooleanSettingsScreen(
    shortLabel = "IBUS Log Output Enabled",
    description = "When enabled, the PICO sends its logs to the PI as IBUS messages",
    accessor = { isIbusLogOutputEnabled },
    mutator = { isIbusLogOutputEnabled = it }
) {
    override val thisClass: Class<out NavigationNode<Result>> =
        IBusLogOutputEnabledSettingsScreen::class.java
}

@AutoDiscover
class VideoSourceOnBootSettingsScreen @Inject constructor(
) : PicoEnumSettingsScreen<ConfigProto.VideoSource>(
    shortLabel = "Video Source on Startup",
    values = ConfigProto.VideoSource.entries,
    accessor = { videoSourceOnBoot },
    mutator = { videoSourceOnBoot = it }
) {
    override val thisClass: Class<out NavigationNode<Result>> =
        VideoSourceOnBootSettingsScreen::class.java

}
