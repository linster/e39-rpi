package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * Reactive settings store for [E39Config.ImmichConfig], shared between Photo Booth (#232) and
 * File Manager Immich sync (#233).
 */
@ApplicationScope
class ImmichSettingsRepository internal constructor(
    initial: ImmichSettings,
    private val persist: (ImmichSettings) -> Unit,
) {
    @Inject
    constructor(configurationStorage: ConfigurationStorage) : this(
        initial = ImmichSettings(
            serverUrl = configurationStorage.config[E39Config.ImmichConfig.serverUrl],
            apiKey = configurationStorage.config[E39Config.ImmichConfig.apiKey],
            deviceId = configurationStorage.config[E39Config.ImmichConfig.deviceId].ifBlank { "e39-rpi-photobooth" },
            autoUploadPhotoBooth = configurationStorage.config[E39Config.ImmichConfig.autoUploadPhotoBooth],
            defaultAlbumName = configurationStorage.config[E39Config.ImmichConfig.defaultAlbumName],
        ),
        persist = { next ->
            configurationStorage.config[E39Config.ImmichConfig.serverUrl] = next.serverUrl
            configurationStorage.config[E39Config.ImmichConfig.apiKey] = next.apiKey
            configurationStorage.config[E39Config.ImmichConfig.deviceId] = next.deviceId
            configurationStorage.config[E39Config.ImmichConfig.autoUploadPhotoBooth] = next.autoUploadPhotoBooth
            configurationStorage.config[E39Config.ImmichConfig.defaultAlbumName] = next.defaultAlbumName
        },
    )

    private val _settings = MutableStateFlow(initial)
    val settings: StateFlow<ImmichSettings> = _settings.asStateFlow()

    fun update(transform: (ImmichSettings) -> ImmichSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        persist(next)
    }

    fun setServerUrl(url: String) = update { it.copy(serverUrl = url.trim().trimEnd('/')) }
    fun setApiKey(key: String) = update { it.copy(apiKey = key.trim()) }
    fun setDeviceId(deviceId: String) = update {
        it.copy(deviceId = deviceId.trim().ifEmpty { "e39-rpi-photobooth" })
    }
    fun setAutoUploadPhotoBooth(enabled: Boolean) = update { it.copy(autoUploadPhotoBooth = enabled) }
    fun setDefaultAlbumName(albumName: String) = update { it.copy(defaultAlbumName = albumName.trim()) }
}
