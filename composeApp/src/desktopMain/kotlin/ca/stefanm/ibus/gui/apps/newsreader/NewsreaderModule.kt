package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.di.ApplicationScope
import dagger.Binds
import dagger.Module

@Module
abstract class NewsreaderModule {

    @Binds
    @ApplicationScope
    abstract fun bindMatrixNewsreaderRepository(
        impl: TrixnityNewsreaderRepository,
    ): MatrixNewsreaderRepository
}
