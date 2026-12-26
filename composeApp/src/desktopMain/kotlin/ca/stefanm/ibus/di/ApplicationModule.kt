package ca.stefanm.ibus.di

import ca.stefanm.ibus.gui.map.guidance.GuidanceService
import ca.stefanm.ibus.gui.map.location.LocationRepository
import ca.stefanm.ibus.gui.chat.service.MatrixChatModule
import ca.stefanm.ibus.lib.hardwareDrivers.ibus.IbusCommsDebugMessage
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeConfigurationStorage
import ca.stefanm.ibus.CliMain
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.di.ConfiguredCarComponent
import ca.stefanm.ibus.car.di.ConfiguredCarModule
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.logging.Journald
import ca.stefanm.ibus.lib.logging.JournaldLogger
import ca.stefanm.ibus.lib.logging.StdOutLogger
import ca.stefanm.ibus.lib.messages.IBusMessage
import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.LaptopDeviceConfiguration
import ca.stefanm.ibus.gui.GuiMain
import ca.stefanm.ibus.gui.di.GuiModule
import ca.stefanm.ibus.gui.di.MapModule
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarChipsModule
import ca.stefanm.ibus.lib.audio.AudioModule
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightModule
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryModule
import ca.stefanm.ibus.lib.hardwareDrivers.display.ExternalDisplayModule
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardModule
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortsModule
import ca.stefanm.ibus.lib.hardwareDrivers.usb.UsbModeModule
import ca.stefanm.ibus.lib.system.ClockModule
import ca.stefanm.ibus.lib.system.SystemPowerModule
import ca.stefanm.ibus.lib.system.backends.OnDemandBackendsModule
import ca.stefanm.ibus.lib.system.radio.RadioPowerModule
import ca.stefanm.ibus.gui.map.widget.tile.TileFetcher
import ca.stefanm.ibus.gui.map.widget.tile.TileServerImageCacheClearer
import ca.stefanm.ibus.gui.menu.navigator.NavigationModule
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.DebugKnobService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.lib.logging.CompositeLogger
import ca.stefanm.ibus.lib.logging.LogDistributionHub
import dagger.Component
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouterModule
import ca.stefanm.ibus.gui.apps.music.repo.MpdModule
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderModule
import ca.stefanm.ibus.gui.apps.photoBooth.repo.PhotoBoothModule
import ca.stefanm.ibus.gui.apps.weather.impl.di.WeatherModule
import ca.stefanm.ibus.lib.immich.ImmichModule
import ca.stefanm.ibus.gui.networkSetup.editConnection.di.NetworkEditModule
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.AccountModule
import ca.stefanm.ibus.gui.pim.contacts.repo.ContactsModule
import ca.stefanm.ibus.gui.pim.email.repo.MailModule
import ca.stefanm.ibus.gui.map.repo.GeocodeModule
import dagger.Module
import dagger.Provides
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.overviewproject.mime_types.MimeTypeDetector
import java.util.*
import javax.inject.Named
import javax.inject.Scope

@Scope
annotation class ApplicationScope

@Component(modules = [
    ApplicationModule::class,
    GuiModule::class,
    BottomBarChipsModule::class,
    ExternalDisplayModule::class,
    SystemPowerModule::class,
    OnDemandBackendsModule::class,
    BatteryModule::class,
    HardwareKeyboardModule::class,
    AudioModule::class,
    BacklightModule::class,
    RadioPowerModule::class,
    ClockModule::class,
    UsbModeModule::class,
    ExpansionPortsModule::class,
    NavigationModule::class,
//    MapDatabaseModule::class,
//    NavigationBindsModule::class,
    MatrixChatModule::class,
    MapModule::class,
    MailModule::class,
    GeocodeModule::class,
    ContactsModule::class,
    AccountModule::class,
    MpdModule::class,
    PhotoBoothModule::class,
    ImmichModule::class,
    WeatherModule::class,
    NewsreaderModule::class,
    ActionRouterModule::class,
    NetworkEditModule::class,
])
@ApplicationScope
interface ApplicationComponent {

    fun configuredCarComponent(configuredCarModule: ConfiguredCarModule) : ConfiguredCarComponent

    @ApplicationScope
    fun logger() : Logger


    fun configurationStorage() : ConfigurationStorage
    fun themeConfigurationStorage() : ThemeConfigurationStorage

    fun tileFetcher() : TileFetcher
    fun tileCacheClearer() : TileServerImageCacheClearer

    @ApplicationScope
    fun debugKnobService() : DebugKnobService

    fun windowManager() : WindowManager

    fun navigationNodeTraverser() : NavigationNodeTraverser

    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    fun knobListenerServiceMain() : KnobListenerService

    @Named(ApplicationModule.KNOB_LISTENER_MODAL)
    fun knobListenerServiceModal() : KnobListenerService


    fun modalMenuService() : ModalMenuService
    fun notificationHub() : NotificationHub
    fun guidanceService() : GuidanceService
    fun locationRepository() : LocationRepository
    fun mpdRepository() : MpdRepository
    fun trackButtonArbiter() : TrackButtonArbiter
//    @Named(ApplicationModule.INPUT_EVENTS) fun inputEvents() : SharedFlow<InputEvent>


    fun inject(cliMain : CliMain)
    fun inject(guiMain: GuiMain)
}

@ExperimentalCoroutinesApi
@Module
class ApplicationModule {


    @Named(INITIAL_CONFIGURATION)
    @Provides
    @ApplicationScope
    fun provideInitialConfiguration() : CarPlatformConfiguration = LaptopDeviceConfiguration()


    companion object {
        const val INITIAL_CONFIGURATION = "initial_configuration"
        const val INPUT_EVENTS = "input_events"
        const val INPUT_EVENTS_WRITER = "input_events_writer"
        //Messages sent to rest of car
        const val IBUS_MESSAGE_INGRESS = "IbusInput"
        const val IBUS_MESSAGE_OUTPUT_CHANNEL = "IbusOutput"

        const val KNOB_LISTENER_MAIN = "KnobListenerMain"

        /** Use this if you have scrollable states (like on Map, or PDF viewer)
         *  and want to disable the menu select knob listener while in a scroll state.
         */
        const val KNOB_LISTENER_MAIN_AUX = "KnobListenerMainAux"
        const val KNOB_LISTENER_MODAL = "KnobListenerModal"

        private val ibusOutputChannel = Channel<IBusMessage>(capacity = Channel.UNLIMITED)

        private val inputEventsWriter = MutableSharedFlow<InputEvent>()

        const val IBUS_COMMS_DEBUG_CHANNEL = "IbusCommsDebug"
        private val ibusCommsDebugChannel = MutableSharedFlow<IbusCommsDebugMessage>()


        private val ibusIngress = MutableSharedFlow<IBusMessage>()

        private val notificationHub : NotificationHub = NotificationHub()
    }

    @Provides
    @Named(INPUT_EVENTS_WRITER)
    @ApplicationScope
    @JvmSuppressWildcards(suppress = false) //Magic.
    fun provideInputEventWriteStateFlow() : MutableSharedFlow<InputEvent> = inputEventsWriter // MutableSharedFlow()

    @Provides
    @Named(INPUT_EVENTS)
    @ApplicationScope
    @JvmSuppressWildcards(suppress = false) //Magic.
    fun provideInputEventsStateFlow(
        @Named(INPUT_EVENTS_WRITER) hotFlow : MutableSharedFlow<InputEvent>
    ) : SharedFlow<InputEvent> {
        return hotFlow.asSharedFlow()
    }

    @Provides
    @Named(IBUS_MESSAGE_INGRESS)
    @ApplicationScope
    fun provideIbusIngressChannel() : MutableSharedFlow<IBusMessage> = ibusIngress

    @Provides
    @Named(IBUS_MESSAGE_OUTPUT_CHANNEL)
    @ApplicationScope
    fun provideIbusOuptutChannel() : Channel<IBusMessage> = ibusOutputChannel



    @Provides
    @Named(IBUS_COMMS_DEBUG_CHANNEL)
    @ApplicationScope
    @JvmSuppressWildcards(suppress = false)
    fun provideIbusCommsDebugChannel() : MutableSharedFlow<IbusCommsDebugMessage> = ibusCommsDebugChannel

    //TODO
    //TODO https://arunkumar.dev/introducing-scabbard-a-tool-to-visualize-dagger-2-dependency-graphs/


    @Provides
    @ApplicationScope
    fun provideCoroutineScope() : CoroutineScope = GlobalScope

    @Provides
    @ApplicationScope
    fun provideCoroutineDispatcher() : CoroutineDispatcher = Dispatchers.IO

    @Provides
    @ApplicationScope
    fun provideLogger(
        stdOutLogger: StdOutLogger,
        journaldLogger: JournaldLogger,
        logDistributionHub: LogDistributionHub
    ) : Logger {
        // Journal when running as the systemd service (see Journald), else stdout.
        return CompositeLogger(
            if (Journald.isEnabled) journaldLogger else stdOutLogger,
            logDistributionHub
        )
    }

    @Provides
    @ApplicationScope
    fun provideNotificationHub() : NotificationHub = notificationHub

    @Provides
    @ApplicationScope
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    fun provideKnobListenerServiceMain(
        @Named(ApplicationModule.INPUT_EVENTS) inputEvents : SharedFlow<InputEvent>,
        identifier: KnobListenerServiceIdentifier,
        logger: Logger
    ) : KnobListenerService {
        return KnobListenerService(inputEvents, identifier, logger)
    }

    @Provides
    @ApplicationScope
    @Named(ApplicationModule.KNOB_LISTENER_MAIN_AUX)
    fun provideKnobListenerServiceMainAux(
        @Named(ApplicationModule.INPUT_EVENTS) inputEvents : SharedFlow<InputEvent>,
        identifier: KnobListenerServiceIdentifier,
        logger: Logger
    ) : KnobListenerService {
        return KnobListenerService(inputEvents, identifier, logger)
    }

    @Provides
    @ApplicationScope
    @Named(ApplicationModule.KNOB_LISTENER_MODAL)
    fun provideKnobListenerServiceModal(
        @Named(ApplicationModule.INPUT_EVENTS) inputEvents : SharedFlow<InputEvent>,
        identifier: KnobListenerServiceIdentifier,
        logger: Logger
    ) : KnobListenerService {
        return KnobListenerService(inputEvents, identifier, logger)
    }

    @Provides
    @ApplicationScope
    fun provideMimeTypeDetector() : MimeTypeDetector {
        return MimeTypeDetector()
    }
}