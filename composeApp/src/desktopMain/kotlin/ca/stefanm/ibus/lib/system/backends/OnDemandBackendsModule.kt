package ca.stefanm.ibus.lib.system.backends

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipProvider
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoSet

@Module(includes = [OnDemandBackendsModule.Bindings::class])
class OnDemandBackendsModule {

    @Provides
    @ApplicationScope
    fun provideOnDemandBackendsRepository(
        fake: FakeOnDemandBackendsRepository,
        logger: Logger,
    ): OnDemandBackendsRepository {
        val system = SystemOnDemandBackendsRepository(logger)
        return if (system.canControl()) system else fake
    }

    @Module
    abstract class Bindings {
        @Binds
        @IntoSet
        abstract fun bindPimBackendStatusChipProvider(
            provider: PimBackendStatusChipProvider,
        ): BottomBarStatusChipProvider

        @Binds
        @IntoSet
        abstract fun bindMapsBackendStatusChipProvider(
            provider: MapsBackendStatusChipProvider,
        ): BottomBarStatusChipProvider
    }
}
