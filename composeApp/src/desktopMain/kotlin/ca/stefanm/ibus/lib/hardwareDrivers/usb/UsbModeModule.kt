package ca.stefanm.ibus.lib.hardwareDrivers.usb

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipProvider
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoSet

@Module(includes = [UsbModeModule.Bindings::class])
class UsbModeModule {

    @Provides
    @ApplicationScope
    fun provideUsbModeRepository(
        configurationStorage: ConfigurationStorage,
        fake: FakeUsbModeRepository,
        logger: Logger,
    ): UsbModeRepository {
        val useFake = configurationStorage.config[E39Config.WindowManagerConfig.useFakeUsbMode]
        return if (useFake) fake else SystemUsbModeRepository(logger)
    }

    @Module
    abstract class Bindings {
        @Binds
        @IntoSet
        abstract fun bindUsbModeStatusChipProvider(
            provider: UsbModeStatusChipProvider,
        ): BottomBarStatusChipProvider
    }
}
