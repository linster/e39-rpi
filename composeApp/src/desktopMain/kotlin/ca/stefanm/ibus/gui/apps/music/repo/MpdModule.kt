package ca.stefanm.ibus.gui.apps.music.repo

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import dagger.Module
import dagger.Provides
import javax.inject.Provider

/**
 * [MpdRepository]: talks to the real MPD daemon ([RemoteMpdRepository]), or uses
 * sample data ([FakeMpdRepository]) when `E39Config.MpdConfig.useFakeData` is enabled.
 */
@Module
class MpdModule {

    @Provides
    @ApplicationScope
    fun provideMpdRepository(
        configurationStorage: ConfigurationStorage,
        remote: Provider<RemoteMpdRepository>,
        fake: Provider<FakeMpdRepository>,
    ): MpdRepository =
        if (configurationStorage.config[E39Config.MpdConfig.useFakeData]) fake.get() else remote.get()
}
