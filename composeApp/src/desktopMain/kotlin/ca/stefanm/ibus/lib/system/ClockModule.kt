package ca.stefanm.ibus.lib.system

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import dagger.Module
import dagger.Provides

@Module
class ClockModule {

    @Provides
    @ApplicationScope
    fun provideClockSettingsRepository(
        configurationStorage: ConfigurationStorage,
        system: SystemClockSettingsRepository,
        fake: FakeClockSettingsRepository,
    ): ClockSettingsRepository {
        val useFake = configurationStorage.config[E39Config.WindowManagerConfig.useFakeClock]
        return if (useFake) fake else system
    }
}
