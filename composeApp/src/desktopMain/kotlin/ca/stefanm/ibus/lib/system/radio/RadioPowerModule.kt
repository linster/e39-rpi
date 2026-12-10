package ca.stefanm.ibus.lib.system.radio

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipProvider
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoSet

@Module(includes = [RadioPowerModule.Bindings::class])
class RadioPowerModule {

    @Provides
    @ApplicationScope
    fun provideRadioPowerRepository(
        configurationStorage: ConfigurationStorage,
        fake: FakeRadioPowerRepository,
        logger: Logger,
    ): RadioPowerRepository {
        val useFake = configurationStorage.config[E39Config.WindowManagerConfig.useFakeRadioPower]
        return if (useFake) fake else DbusRadioPowerRepository(logger)
    }

    @Module
    abstract class Bindings {
        @Binds
        @IntoSet
        abstract fun bindRadioStatusChipProvider(
            provider: RadioStatusChipProvider,
        ): BottomBarStatusChipProvider
    }
}
