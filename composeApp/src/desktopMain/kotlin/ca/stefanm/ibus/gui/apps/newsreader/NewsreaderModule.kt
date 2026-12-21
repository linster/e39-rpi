package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import dagger.Module
import dagger.Provides

@Module
class NewsreaderModule {

    @Provides
    @ApplicationScope
    fun provideMatrixNewsreaderRepository(
        configurationStorage: ConfigurationStorage,
        live: TrixnityNewsreaderRepository,
        fake: FakeMatrixNewsreaderRepository,
    ): MatrixNewsreaderRepository {
        return if (configurationStorage.config[E39Config.NewsreaderConfig.useFakeData]) {
            fake
        } else {
            live
        }
    }
}
