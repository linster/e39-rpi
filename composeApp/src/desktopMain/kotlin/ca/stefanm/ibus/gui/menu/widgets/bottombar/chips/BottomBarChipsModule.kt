package ca.stefanm.ibus.gui.menu.widgets.bottombar.chips

import dagger.Module
import dagger.multibindings.Multibinds

/**
 * Declares the multibinding set for pluggable [BottomBarStatusChipProvider]s (#142).
 *
 * Feature modules (battery, keyboard modifiers, HDMI, radio, mute, USB, ...) contribute
 * providers with `@Binds @IntoSet` without touching `BottomBarController` or `BottomBarview.kt`.
 */
@Module
abstract class BottomBarChipsModule {
    @Multibinds
    abstract fun bindStatusChipProviders(): Set<BottomBarStatusChipProvider>
}
