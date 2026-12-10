package ca.stefanm.ibus.gui.apps.weather.impl.di

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.weather.impl.api.HttpEnvCanadaApiClient
import ca.stefanm.ibus.gui.apps.weather.impl.repo.EnvironmentCanadaWeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.FakeWeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Module
import dagger.Provides

@Module
class WeatherModule {

    @Provides
    @ApplicationScope
    fun provideWeatherRepository(
        configurationStorage: ConfigurationStorage,
        httpClient: HttpEnvCanadaApiClient,
        fake: FakeWeatherRepository,
        logger: Logger,
    ): WeatherRepository {
        val useFake = configurationStorage.config[E39Config.WeatherConfig.useFakeData]
        if (useFake) return fake
        val refreshMin = configurationStorage.config[E39Config.WeatherConfig.refreshIntervalMinutes].coerceAtLeast(1)
        return EnvironmentCanadaWeatherRepository(
            apiClient = httpClient,
            logger = logger,
            cacheDir = EnvironmentCanadaWeatherRepository.defaultCacheDir(),
            minRefreshAgeMs = refreshMin * 60_000L,
        )
    }
}
