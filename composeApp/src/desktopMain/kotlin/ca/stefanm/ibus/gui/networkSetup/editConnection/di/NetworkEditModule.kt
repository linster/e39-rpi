package ca.stefanm.ibus.gui.networkSetup.editConnection.di

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.DbusNetworkConnectionsRepository
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.FakeNetworkConnectionsRepository
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.NetworkConnectionsRepository
import dagger.Module
import dagger.Provides
import javax.inject.Provider

/**
 * Provides [NetworkConnectionsRepository]: live NetworkManager D-Bus in production,
 * or [FakeNetworkConnectionsRepository] when `networkConfig.useFakeData=true` (#166).
 */
@Module
class NetworkEditModule {

    @Provides
    @ApplicationScope
    fun provideNetworkConnectionsRepository(
        configurationStorage: ConfigurationStorage,
        dbusRepo: Provider<DbusNetworkConnectionsRepository>,
        fakeRepo: FakeNetworkConnectionsRepository,
    ): NetworkConnectionsRepository {
        val useFake = configurationStorage.config[E39Config.NetworkConfig.useFakeData]
        return if (useFake) fakeRepo else dbusRepo.get()
    }
}
