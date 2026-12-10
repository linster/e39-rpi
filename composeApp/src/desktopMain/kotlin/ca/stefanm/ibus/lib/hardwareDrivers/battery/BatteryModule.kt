package ca.stefanm.ibus.lib.hardwareDrivers.battery

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipProvider
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoSet

@Module(includes = [BatteryModule.Bindings::class])
class BatteryModule {

    @Provides
    @ApplicationScope
    fun provideBatteryRepository(
        configurationStorage: ConfigurationStorage,
        fake: FakeBatteryRepository,
        logger: Logger,
    ): BatteryRepository {
        val useFake = configurationStorage.config[E39Config.WindowManagerConfig.useFakeBattery]
        return if (useFake) fake else SysfsBatteryRepository(logger)
    }

    @Provides
    @ApplicationScope
    fun provideBatteryCalibrationDriver(
        configurationStorage: ConfigurationStorage,
        fake: FakeBatteryCalibrationDriver,
        logger: Logger,
    ): BatteryCalibrationDriver {
        val useFake = configurationStorage.config[E39Config.WindowManagerConfig.useFakeBattery]
        return if (useFake) fake else I2cBq27220CalibrationDriver(logger)
    }

    @Module
    abstract class Bindings {
        @Binds
        @IntoSet
        abstract fun bindBatteryStatusChipProvider(
            provider: BatteryStatusChipProvider,
        ): BottomBarStatusChipProvider
    }
}
