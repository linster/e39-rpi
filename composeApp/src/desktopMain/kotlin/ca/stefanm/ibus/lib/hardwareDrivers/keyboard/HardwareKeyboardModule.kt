package ca.stefanm.ibus.lib.hardwareDrivers.keyboard

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipProvider
import dagger.Binds
import dagger.Module
import dagger.multibindings.IntoSet

@Module
abstract class HardwareKeyboardModule {

    @Binds
    @ApplicationScope
    abstract fun bindHardwareKeyboardRepository(
        impl: DefaultHardwareKeyboardRepository,
    ): HardwareKeyboardRepository

    @Binds
    @IntoSet
    abstract fun bindKeyboardModifierStatusChipProvider(
        provider: KeyboardModifierStatusChipProvider,
    ): BottomBarStatusChipProvider
}
