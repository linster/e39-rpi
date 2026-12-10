package ca.stefanm.ibus.lib.hardwareDrivers.ports

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Module
import dagger.Provides

@Module
class ExpansionPortsModule {

    @Provides
    @ApplicationScope
    fun provideExpansionPortsRepository(
        configurationStorage: ConfigurationStorage,
        fake: FakeExpansionPortsRepository,
        logger: Logger,
    ): ExpansionPortsRepository {
        val useFake = configurationStorage.config[E39Config.WindowManagerConfig.useFakeExpansionPorts]
        return if (useFake) fake else SysfsExpansionPortsRepository(logger)
    }
}
