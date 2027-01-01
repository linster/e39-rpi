package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import dagger.Module
import dagger.Provides
import javax.inject.Provider

@Module
class ImmichModule {

    @Provides
    @ApplicationScope
    fun provideImmichClient(
        configurationStorage: ConfigurationStorage,
        live: Provider<HttpImmichClient>,
        fake: Provider<FakeImmichClient>,
    ): ImmichClient =
        if (configurationStorage.config[E39Config.ImmichConfig.useFakeData]) {
            fake.get().apply { ensureDemoLibrarySeeded() }
        } else {
            live.get()
        }

    @Provides
    @ApplicationScope
    fun provideImmichVideoBufferProfile(
        configurationStorage: ConfigurationStorage,
    ): ImmichVideoBufferProfile {
        val cfg = configurationStorage.config
        return ImmichVideoBufferProfile.forMachineType(
            machineType = cfg[E39Config.CarPlatformConfigSpec._machineType],
            videoStreamBufferKbOverride = cfg[E39Config.ImmichConfig.videoStreamBufferKb],
            maxConcurrentStreamsOverride = cfg[E39Config.ImmichConfig.videoProxyMaxConcurrentStreams],
            maxCachedThumbnailsOverride = cfg[E39Config.ImmichConfig.maxCachedThumbnails],
            maxCachedPreviewsOverride = cfg[E39Config.ImmichConfig.maxCachedPreviews],
        )
    }
}
