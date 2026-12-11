package ca.stefanm.ibus.lib.audio

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoSet

@Module(includes = [AudioModule.Bindings::class])
class AudioModule {

    @Provides
    @ApplicationScope
    fun provideAudioOutputsRepository(
        configurationStorage: ConfigurationStorage,
        pipeWire: PipeWireAudioOutputsRepository,
        fake: FakeAudioOutputsRepository,
    ): AudioOutputsRepository {
        val useFake = configurationStorage.config[E39Config.AudioConfig.useFakeData]
        return if (useFake) fake else pipeWire
    }

    @Module
    abstract class Bindings {
        @Binds
        @IntoSet
        abstract fun bindAudioMuteStatusChipProvider(
            provider: AudioMuteStatusChipProvider,
        ): BottomBarStatusChipProvider
    }
}
