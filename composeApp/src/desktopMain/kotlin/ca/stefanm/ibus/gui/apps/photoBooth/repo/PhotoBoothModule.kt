package ca.stefanm.ibus.gui.apps.photoBooth.repo

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import dagger.Module
import dagger.Provides
import javax.inject.Provider

@Module
class PhotoBoothModule {

    @Provides
    @ApplicationScope
    fun provideCameraRepository(
        configurationStorage: ConfigurationStorage,
        live: Provider<KameraCameraRepository>,
        fake: Provider<FakeCameraRepository>,
    ): CameraRepository =
        if (configurationStorage.config[E39Config.PhotoBoothConfig.useFakeData]) {
            fake.get()
        } else {
            live.get()
        }
}
