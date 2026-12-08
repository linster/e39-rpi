package ca.stefanm.ibus.gui.apps.music.repo

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdConnectionConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/** Where MPD listens: host, port, and optional password. */
data class MpdSettings(
    val host: String,
    val port: Int,
    val password: String = "",
) {
    val target: String get() = "$host:$port"

    fun toConnectionConfig(): MpdConnectionConfig = MpdConnectionConfig(
        host = host,
        port = port,
        password = password,
    )

    companion object {
        val DEFAULT = MpdSettings(
            host = E39Config.MpdConfig.host.default,
            port = E39Config.MpdConfig.port.default,
            password = E39Config.MpdConfig.password.default,
        )
    }
}

/**
 * MPD connection settings persisted in `config.conf` ([E39Config.MpdConfig]).
 * [RemoteMpdRepository] observes [settings] and reconnects automatically when they change.
 */
@ApplicationScope
class MpdSettingsRepository @Inject constructor(
    private val configurationStorage: ConfigurationStorage,
    private val logger: Logger,
) {
    companion object {
        const val TAG = "MpdSettings"
    }

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<MpdSettings> = _settings.asStateFlow()

    private fun read() = MpdSettings(
        host = configurationStorage.config[E39Config.MpdConfig.host],
        port = configurationStorage.config[E39Config.MpdConfig.port],
        password = configurationStorage.config[E39Config.MpdConfig.password],
    )

    /** @throws IllegalArgumentException for an empty/whitespace host or port outside 1..65535. */
    fun update(newSettings: MpdSettings) {
        val cleaned = newSettings.copy(host = newSettings.host.trim())
        require(cleaned.host.isNotEmpty() && cleaned.host.none { it.isWhitespace() }) {
            "Invalid MPD host '${newSettings.host}'"
        }
        require(cleaned.port in 1..65535) { "Invalid MPD port ${newSettings.port}" }
        if (cleaned == _settings.value) return

        logger.i(TAG, "MPD settings: ${_settings.value.target} -> ${cleaned.target}")
        configurationStorage.config[E39Config.MpdConfig.host] = cleaned.host
        configurationStorage.config[E39Config.MpdConfig.port] = cleaned.port
        configurationStorage.config[E39Config.MpdConfig.password] = cleaned.password
        _settings.value = cleaned
    }

    fun setHost(host: String) = update(_settings.value.copy(host = host))
    fun setPort(port: Int) = update(_settings.value.copy(port = port))
    fun setPassword(password: String) = update(_settings.value.copy(password = password))
    fun resetToDefaults() = update(MpdSettings.DEFAULT)
}
