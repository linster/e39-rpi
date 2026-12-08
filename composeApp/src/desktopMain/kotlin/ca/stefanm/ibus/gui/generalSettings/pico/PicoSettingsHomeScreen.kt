package ca.stefanm.ibus.gui.generalSettings.pico

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ca.stefanm.e39.proto.ConfigProtoKt
import ca.stefanm.e39.proto.ConfigProtoOuterClass.ConfigProto
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.PicoSettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.CheckBoxMenuItem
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
import kotlinx.coroutines.launch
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
    description = "The root screen for other screens that configure the Pi Pico's config block",
    navigatesTo = [
        ScreenDoc.NavigateTo(IBusLogOutputEnabledSettingsScreen::class, linkDescription = "IBUS Log Output"),
        ScreenDoc.NavigateTo(AlwaysTurnOnRpiOnStartupSettingsScreen::class, linkDescription = "Always turn on RPI"),
        ScreenDoc.NavigateTo(AlwaysTurnScreenOnIbusActivitySettingsScreen::class, linkDescription = "Screen on IBUS activity"),
        ScreenDoc.NavigateTo(VideoSourceOnBootSettingsScreen::class, linkDescription = "Video Source on Startup"),
        ScreenDoc.NavigateTo(IBusLogLevelSettingsScreen::class, linkDescription = "IBUS Log Level"),
        ScreenDoc.NavigateTo(PrintfLogLevelSettingsScreen::class, linkDescription = "Printf Log Level"),
        ScreenDoc.NavigateTo(ScanProgramOnBootSettingsScreen::class, linkDescription = "Bootsplash"),
        ScreenDoc.NavigateTo(SendBMBTEncodingPacketOnBootupSettingsScreen::class, linkDescription = "BMBT encoding packet"),
        ScreenDoc.NavigateTo(VideoEncodingSettingsScreen::class, linkDescription = "Video Encoding"),
        ScreenDoc.NavigateTo(AspectRatioSettingsScreen::class, linkDescription = "Aspect Ratio"),
    ]
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class PicoSettingsHomeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val logger : Logger,
    private val manager : ConfigProtoInstanceManager,
    ibusLogOutput : IBusLogOutputEnabledSettingsScreen,
    alwaysTurnOnRpi : AlwaysTurnOnRpiOnStartupSettingsScreen,
    screenOnIbusActivity : AlwaysTurnScreenOnIbusActivitySettingsScreen,
    videoSourceOnBoot : VideoSourceOnBootSettingsScreen,
    ibusLogLevel : IBusLogLevelSettingsScreen,
    printfLogLevel : PrintfLogLevelSettingsScreen,
    scanProgramOnBoot : ScanProgramOnBootSettingsScreen,
    sendBmbtEncodingOnBoot : SendBMBTEncodingPacketOnBootupSettingsScreen,
    videoEncoding : VideoEncodingSettingsScreen,
    aspectRatio : AspectRatioSettingsScreen,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "PicoSettingsHomeScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = PicoSettingsHomeScreen::class.java

    /** The settings links, in the order they're drawn. */
    private val subScreens : List<PicoSettingsSubScreen<*>> = listOf(
        ibusLogOutput,
        alwaysTurnOnRpi,
        screenOnIbusActivity,
        videoSourceOnBoot,
        ibusLogLevel,
        printfLogLevel,
        scanProgramOnBoot,
        sendBmbtEncodingOnBoot,
        videoEncoding,
        aspectRatio,
    )

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = {

        val deviceConfig by manager.deviceConfig.collectAsState()
        val dirtyConfig by manager.dirtyConfig.collectAsState()
        val scope = rememberCoroutineScope()
        var status by remember { mutableStateOf<String?>(null) }

        val hasChanges = dirtyConfig != null && dirtyConfig != deviceConfig

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreenCustomViews(
            header = "Pico Config",
            logTag = TAG,
            items = buildList<MenuItem> {
                add(
                    TextMenuItem(
                        title = status ?: when {
                            dirtyConfig == null -> "Config not read from the Pico yet"
                            hasChanges -> "Unsaved changes (*)"
                            else -> "Matches the Pico"
                        },
                        isSelectable = false,
                        onClicked = {}
                    )
                )
                add(
                    TextMenuItem(
                        title = "Fetch config from Pico",
                        onClicked = {
                            scope.launch {
                                status = "Reading config from the Pico..."
                                val ok = manager.readConfig()
                                status = if (ok) null else "Pico didn't answer"
                            }
                        }
                    )
                )

                if (dirtyConfig != null) {
                    subScreens.forEach {
                        add(it.provideMenuEntry(navigationNodeTraverser, deviceConfig, dirtyConfig))
                    }
                }

                if (hasChanges) {
                    add(
                        TextMenuItem(
                            title = "Send changes to Pico",
                            onClicked = {
                                scope.launch {
                                    status = "Sending config to the Pico..."
                                    val ok = manager.sendConfigToPico()
                                    status = if (ok) "Saved to the Pico" else "Pico didn't confirm the new config"
                                }
                            }
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Discard changes",
                            onClicked = {
                                manager.discardChanges()
                                status = null
                            }
                        )
                    )
                }
            }.toPicoDynamicLambdas()
        )
    }
}

/**
 * A screen that edits one field of the Pico's config.
 *
 * It reads the field from [ConfigProtoInstanceManager.dirtyConfig] with [accessor]
 * and writes the user's choice back with [mutator]. Nothing is passed back to the
 * home screen; the manager holds the edits.
 */
abstract class PicoSettingsSubScreen<T>(
    val shortLabel : String,
    val description : String? = null,
    val accessor : ConfigProto.() -> T,
    val mutator : ConfigProtoKt.Dsl.(new : T) -> Unit,
) : NavigationNode<Nothing> {

    abstract val manager : ConfigProtoInstanceManager

    /** The values the user can pick from, in display order. */
    abstract val choices : List<T>

    open fun labelFor(value : T) : String = value.toString()

    /**
     * The link drawn on [PicoSettingsHomeScreen]: the label, the edited value,
     * and a `*` if that differs from what the Pico has.
     */
    fun provideMenuEntry(
        navigationNodeTraverser: NavigationNodeTraverser,
        deviceConfig : ConfigProto?,
        dirtyConfig : ConfigProto?,
    ) : TextMenuItem {
        val edited = dirtyConfig?.accessor()
        val onDevice = deviceConfig?.accessor()
        val valueText = edited?.let { labelFor(it) } ?: "?"
        val changedMark = if (edited != onDevice) " *" else ""
        return TextMenuItem(
            title = "$shortLabel: $valueText$changedMark",
            onClicked = {
                navigationNodeTraverser.navigateToNode(thisClass)
            }
        )
    }

    override fun provideMainContent(): @Composable ((incomingResult: Navigator.IncomingResult?) -> Unit) = {
        val deviceConfig by manager.deviceConfig.collectAsState()
        val dirtyConfig by manager.dirtyConfig.collectAsState()

        val context = SmoothScroll.MenuWindowSmoothScrollContext()
        with (context) {
            OneColumnSmoothScreenCustomViews(
                header = shortLabel,
                logTag = thisClass.simpleName,
                prependGoBackEntry = false,
                items = buildList<MenuItem> {
                    add(
                        TextMenuItem(
                            title = "Go back without changes",
                            onClicked = { context.navigationNodeTraverser().goBack() }
                        )
                    )
                    description?.let {
                        add(TextMenuItem(title = it, isSelectable = false, onClicked = {}))
                    }

                    val config = dirtyConfig
                    if (config == null) {
                        add(
                            TextMenuItem(
                                title = "Config not read from the Pico yet",
                                isSelectable = false,
                                onClicked = {}
                            )
                        )
                        return@buildList
                    }

                    val current = config.accessor()
                    val onDevice = deviceConfig?.accessor()
                    add(
                        TextMenuItem(
                            title = "Current value: ${labelFor(current)}" +
                                    if (onDevice != null && onDevice != current) {
                                        " (Pico has ${labelFor(onDevice)})"
                                    } else "",
                            isSelectable = false,
                            onClicked = {}
                        )
                    )

                    choices.forEach { value ->
                        add(
                            CheckBoxMenuItem(
                                title = labelFor(value),
                                isChecked = value == current,
                                onCheckChanged = {
                                    manager.edit { mutator(value) }
                                    context.navigationNodeTraverser().goBack()
                                }
                            )
                        )
                    }
                }.toPicoDynamicLambdas()
            )
        }
    }
}

/**
 * Rows that aren't selectable (the status line, descriptions, the current value) get no
 * chip; the rest are drawn as usual.
 */
private fun List<MenuItem>.toPicoDynamicLambdas() = map {
    if (it is TextMenuItem) it.toDynamicLambda(noChipWhenNotSelectable = true) else it.toDynamicLambda()
}

abstract class PicoEnumSettingsScreen<E : Enum<E>>(
    shortLabel : String,
    description : String? = null,
    values : List<E>,
    accessor : ConfigProto.() -> E,
    mutator : ConfigProtoKt.Dsl.(new : E) -> Unit,
) : PicoSettingsSubScreen<E>(shortLabel, description, accessor, mutator) {

    // protobuf-java adds UNRECOGNIZED to proto3 enums; setting it throws.
    override val choices : List<E> = values.filter { it.name != "UNRECOGNIZED" }

    override fun labelFor(value: E): String = value.name
}

abstract class PicoBooleanSettingsScreen(
    shortLabel : String,
    description : String? = null,
    accessor : ConfigProto.() -> Boolean,
    mutator : ConfigProtoKt.Dsl.(new : Boolean) -> Unit,
) : PicoSettingsSubScreen<Boolean>(shortLabel, description, accessor, mutator) {

    override val choices : List<Boolean> = listOf(true, false)

    override fun labelFor(value: Boolean): String = if (value) "On" else "Off"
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
     * Applies [mutator] to the edited config, e.g. `edit { videoSourceOnBoot = ConfigProto.VideoSource.PI }`.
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

/**
 *
 *   If enabled, always turn on the Pi4 power supply when PICO starts up.
 *   bool alwaysTurnOnRpiOnStatup = 5;
 */
@ScreenDoc(
    screenName = "AlwaysTurnOnRpiOnStartupSettingsScreen",
    description = "Configures whether the Pico always powers on the Raspberry Pi on startup"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class AlwaysTurnOnRpiOnStartupSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoBooleanSettingsScreen(
    shortLabel = "Always turn on RPI power supply when Pico Starts up",
    accessor = { alwaysTurnOnRpiOnStatup },
    mutator = { alwaysTurnOnRpiOnStatup = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        AlwaysTurnOnRpiOnStartupSettingsScreen::class.java
}

/**
 *
 *   //If enabled, send a packet to turn on BMBT screen
 *   bool alwaysTurnOnScreenOnIbusActivity = 6;
 */
@ScreenDoc(
    screenName = "AlwaysTurnScreenOnIbusActivitySettingsScreen",
    description = "Configures whether the Pico turns on the BMBT screen whenever IBUS activity occurs"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class AlwaysTurnScreenOnIbusActivitySettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoBooleanSettingsScreen(
    shortLabel = "Always turn on screen when IBUS Activity",
    description = "When enabled, the pico sends a packet to turn the screen " +
            "on when there's IBUS activity in the car",
    accessor = { alwaysTurnOnScreenOnIbusActivity },
    mutator = { alwaysTurnOnScreenOnIbusActivity = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        AlwaysTurnScreenOnIbusActivitySettingsScreen::class.java
}


/**
 *  //If enabled, don't write log messages to USB UART, instead encode them as IBUS messages
 *             //for the USB UART, and print them to another UART as well.
 *   bool isIbusLogOutputEnabled = 2;
 */
@ScreenDoc(
    screenName = "IBusLogOutputEnabledSettingsScreen",
    description = "Configures whether the Pico forwards its log messages to the Pi over IBUS"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class IBusLogOutputEnabledSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoBooleanSettingsScreen(
    shortLabel = "IBUS Log Output Enabled",
    description = "When enabled, the PICO sends its logs to the PI as IBUS messages",
    accessor = { isIbusLogOutputEnabled },
    mutator = { isIbusLogOutputEnabled = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        IBusLogOutputEnabledSettingsScreen::class.java
}

@ScreenDoc(
    screenName = "VideoSourceOnBootSettingsScreen",
    description = "Selects the default video source (BMW or Pi) the Pico outputs on startup"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class VideoSourceOnBootSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoEnumSettingsScreen<ConfigProto.VideoSource>(
    shortLabel = "Video Source on Startup",
    values = ConfigProto.VideoSource.entries,
    accessor = { videoSourceOnBoot },
    mutator = { videoSourceOnBoot = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        VideoSourceOnBootSettingsScreen::class.java
}

/**
 *   LoggingLevels enabledMaxLogLevelForIbusLog = 3;
 */
@ScreenDoc(
    screenName = "IBusLogLevelSettingsScreen",
    description = "Sets the maximum verbosity level for Pico logs sent over IBUS"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class IBusLogLevelSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoEnumSettingsScreen<ConfigProto.LoggingLevels>(
    shortLabel = "IBUS Log Level",
    description = "The most verbose log level the Pico sends to the Pi as IBUS messages",
    values = ConfigProto.LoggingLevels.entries,
    accessor = { enabledMaxLogLevelForIbusLog },
    mutator = { enabledMaxLogLevelForIbusLog = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        IBusLogLevelSettingsScreen::class.java
}

/**
 *   LoggingLevels enabledMaxLogLevelForPrintfLog = 4;
 */
@ScreenDoc(
    screenName = "PrintfLogLevelSettingsScreen",
    description = "Sets the maximum verbosity level for Pico logs printed to UART"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class PrintfLogLevelSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoEnumSettingsScreen<ConfigProto.LoggingLevels>(
    shortLabel = "Printf Log Level",
    description = "The most verbose log level the Pico prints to its UART",
    values = ConfigProto.LoggingLevels.entries,
    accessor = { enabledMaxLogLevelForPrintfLog },
    mutator = { enabledMaxLogLevelForPrintfLog = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        PrintfLogLevelSettingsScreen::class.java
}

/**
 *   ScanProgram scanProgramOnBoot = 7;
 */
@ScreenDoc(
    screenName = "ScanProgramOnBootSettingsScreen",
    description = "Selects the bootsplash scan program drawn by the Pico on startup"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class ScanProgramOnBootSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoEnumSettingsScreen<ConfigProto.ScanProgram>(
    shortLabel = "Bootsplash",
    description = "What the Pico draws on the screen when it starts up",
    values = ConfigProto.ScanProgram.entries,
    accessor = { scanProgramOnBoot },
    mutator = { scanProgramOnBoot = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        ScanProgramOnBootSettingsScreen::class.java
}

/**
 *   //    https://github.com/piersholt/wilhelm-docs/blob/master/bmbt/4f.md
 *   bool sendBMBTEncodingPacketOnBootup = 9;
 */
@ScreenDoc(
    screenName = "SendBMBTEncodingPacketOnBootupSettingsScreen",
    description = "Configures whether the Pico sends the BMBT video encoding/aspect-ratio packet on bootup"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class SendBMBTEncodingPacketOnBootupSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoBooleanSettingsScreen(
    shortLabel = "Send BMBT encoding packet on startup",
    description = "When enabled, the Pico tells the BMBT which video encoding " +
            "and aspect ratio to use when it starts up",
    accessor = { sendBMBTEncodingPacketOnBootup },
    mutator = { sendBMBTEncodingPacketOnBootup = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        SendBMBTEncodingPacketOnBootupSettingsScreen::class.java
}

/**
 *   VideoEncoding videoEncoding = 10;
 */
@ScreenDoc(
    screenName = "VideoEncodingSettingsScreen",
    description = "Selects NTSC or PAL video encoding sent by the Pico to the BMBT"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class VideoEncodingSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoEnumSettingsScreen<ConfigProto.VideoEncoding>(
    shortLabel = "Video Encoding",
    values = ConfigProto.VideoEncoding.entries,
    accessor = { videoEncoding },
    mutator = { videoEncoding = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        VideoEncodingSettingsScreen::class.java
}

/**
 *   AspectRatio aspectRatio = 11;
 */
@ScreenDoc(
    screenName = "AspectRatioSettingsScreen",
    description = "Selects 4:3 or 16:9 aspect ratio sent by the Pico to the BMBT"
)
@ScreenDoc.AllowsGoBack
@PicoSettingsScreenDocPartition
@AutoDiscover
class AspectRatioSettingsScreen @Inject constructor(
    override val manager : ConfigProtoInstanceManager
) : PicoEnumSettingsScreen<ConfigProto.AspectRatio>(
    shortLabel = "Aspect Ratio",
    values = ConfigProto.AspectRatio.entries,
    accessor = { aspectRatio },
    mutator = { aspectRatio = it }
) {
    override val thisClass: Class<out NavigationNode<Nothing>> =
        AspectRatioSettingsScreen::class.java
}
