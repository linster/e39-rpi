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

//TODO the accessors need a base config
//TODO need an interface to provide the dirty config to each subscreen

class ConfigProtoInstanceManager @Inject constructor(

) {

    private val deviceProto : ConfigProto? = null
    private val dirtyProto : ConfigProto? = null
    private var isDirtyPersisted  = false

    suspend fun readConfig() : Boolean {
        //TODO send a ConfigStatusRequest and get a ConfigStatusResponse
        //TODO save the received config from the ConfigStatusResponse to deviceProto

        //TODO return true if success
        //TODO return false if timed out.
    }

    suspend fun getConfigForEditing() : ConfigProtoKt.Dsl? {
        //TODO

    }

    suspend fun saveChangedDirtyConfigProto(configProto: ConfigProto) {
        //TODO save to dirty proto
    }

    suspend fun sendConfigToPico() : Boolean {
        //TODO send a config push
        //TODO wait a bit
        //TODO do a readConfig
        //TODO save the read config to deviceProto
        //TODO if deviceProto == dirtyProto, then the write was successful
        //TODO return true if success.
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
    override val thisClass: Class<out NavigationNode<Result>> =
        AlwaysTurnOnRpiOnStartupSettingsScreen::class.java
) : PicoBooleanSettingsScreen(
    shortLabel = "Always turn on RPI power supply when Pico Starts up",
    accessor = { alwaysTurnOnRpiOnStatup },
    mutator = { alwaysTurnOnRpiOnStatup = it }
)

/**
 *
 *   //If enabled, send a packet to turn on BMBT screen
 *   bool alwaysTurnOnScreenOnIbusActivity = 6;
 */
@AutoDiscover
class AlwaysTurnScreenOnIbusActivitySettingsScreen @Inject constructor(
    override val thisClass: Class<out NavigationNode<Result>> =
        AlwaysTurnScreenOnIbusActivitySettingsScreen::class.java
) : PicoBooleanSettingsScreen(
    shortLabel = "Always turn on screen when IBUS Activity",
    description = "When enabled, the pico sends a packet to turn the screen " +
            "on when there's IBUS activity in the car",
    accessor = { alwaysTurnOnScreenOnIbusActivity },
    mutator = { alwaysTurnOnScreenOnIbusActivity = it }
)


/**
 *  //If enabled, don't write log messages to USB UART, instead encode them as IBUS messages
 *             //for the USB UART, and print them to another UART as well.
 *   bool isIbusLogOutputEnabled = 2;
 */
@AutoDiscover
class IBusLogOutputEnabledSettingsScreen @Inject constructor(
    override val thisClass: Class<out NavigationNode<Result>> =
        IBusLogOutputEnabledSettingsScreen::class.java
) : PicoBooleanSettingsScreen(
    shortLabel = "IBUS Log Output Enabled",
    description = "When enabled, the PICO sends its logs to the PI as IBUS messages",
    accessor = { isIbusLogOutputEnabled },
    mutator = { isIbusLogOutputEnabled = it }
)

@AutoDiscover
class VideoSourceOnBootSettingsScreen @Inject constructor(
    override val thisClass: Class<out NavigationNode<Result>> =
        VideoSourceOnBootSettingsScreen::class.java
) : PicoEnumSettingsScreen<ConfigProto.VideoSource>(
    shortLabel = "Video Source on Startup",
    values = ConfigProto.VideoSource.entries,
    accessor = { videoSourceOnBoot },
    mutator = { videoSourceOnBoot = it }
)
