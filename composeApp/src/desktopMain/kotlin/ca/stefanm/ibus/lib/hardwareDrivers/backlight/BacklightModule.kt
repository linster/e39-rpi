package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Module
import dagger.Provides

@Module
class BacklightModule {

    @Provides
    @ApplicationScope
    fun provideBacklightRepository(
        configurationStorage: ConfigurationStorage,
        fake: FakeBacklightRepository,
        logger: Logger,
    ): BacklightRepository {
        val useFake = configurationStorage.config[E39Config.BacklightConfig.useFakeData]
        return if (useFake) fake else SysfsBacklightRepository(logger, configurationStorage)
    }
}
