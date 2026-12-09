package ca.stefanm.ibus.lib.system

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import dagger.Module
import dagger.Provides

@Module
class SystemPowerModule {

    @Provides
    @ApplicationScope
    fun provideSystemPowerController(
        configurationStorage: ConfigurationStorage,
        piLifecycle: PiLifecycle,
        fake: FakeSystemPowerController,
    ): SystemPowerController {
        val useFake = configurationStorage.config[E39Config.WindowManagerConfig.useFakePower]
        return if (useFake) fake else piLifecycle
    }
}
