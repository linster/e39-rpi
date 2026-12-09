package ca.stefanm.ibus.lib.hardwareDrivers.display

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipProvider
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoSet

@Module(includes = [ExternalDisplayModule.Bindings::class])
class ExternalDisplayModule {

    @Provides
    @ApplicationScope
    fun provideExternalDisplayRepository(
        configurationStorage: ConfigurationStorage,
        fake: FakeExternalDisplayRepository,
        logger: Logger,
    ): ExternalDisplayRepository {
        val useFake = configurationStorage.config[E39Config.WindowManagerConfig.useFakeExternalDisplay]
        return if (useFake) fake else SystemExternalDisplayRepository(logger)
    }

    @Module
    abstract class Bindings {
        @Binds
        @IntoSet
        abstract fun bindHdmiStatusChipProvider(
            provider: HdmiStatusChipProvider,
        ): BottomBarStatusChipProvider
    }
}
