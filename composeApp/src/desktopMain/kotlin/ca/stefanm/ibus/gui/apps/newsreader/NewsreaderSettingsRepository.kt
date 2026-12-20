package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * Reactive settings store backed by [E39Config.NewsreaderConfig] (#202).
 */
@ApplicationScope
class NewsreaderSettingsRepository @Inject constructor(
    private val configurationStorage: ConfigurationStorage,
) {
    private val _settings = MutableStateFlow(readFromConfig())
    val settings: StateFlow<NewsreaderSettings> = _settings.asStateFlow()

    private fun readFromConfig(): NewsreaderSettings {
        val cfg = configurationStorage.config
        return NewsreaderSettings(
            matrixAccountId = cfg[E39Config.NewsreaderConfig.matrixAccountId],
            roomIds = cfg[E39Config.NewsreaderConfig.roomIds],
            pdfLayout = cfg[E39Config.NewsreaderConfig.pdfLayout],
            includeHnCommentsInPdf = cfg[E39Config.NewsreaderConfig.includeHnCommentsInPdf],
            prefetchPdfsOnWifi = cfg[E39Config.NewsreaderConfig.prefetchPdfsOnWifi],
            autoMarkDoneOnDetailsView = cfg[E39Config.NewsreaderConfig.autoMarkDoneOnDetailsView],
        )
    }

    fun setMatrixAccountId(accountId: String) {
        val trimmed = accountId.trim()
        configurationStorage.config[E39Config.NewsreaderConfig.matrixAccountId] = trimmed
        _settings.value = _settings.value.copy(matrixAccountId = trimmed)
    }

    fun setRoomIds(roomIds: List<String>) {
        val normalized = roomIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        configurationStorage.config[E39Config.NewsreaderConfig.roomIds] = normalized
        _settings.value = _settings.value.copy(roomIds = normalized)
    }

    fun toggleRoomId(roomId: String) {
        val current = _settings.value.roomIds
        val updated = if (roomId in current) current - roomId else current + roomId
        setRoomIds(updated)
    }

    fun setPdfLayout(layout: E39Config.NewsreaderConfig.PdfLayout) {
        configurationStorage.config[E39Config.NewsreaderConfig.pdfLayout] = layout
        _settings.value = _settings.value.copy(pdfLayout = layout)
    }

    fun setIncludeHnCommentsInPdf(include: Boolean) {
        configurationStorage.config[E39Config.NewsreaderConfig.includeHnCommentsInPdf] = include
        _settings.value = _settings.value.copy(includeHnCommentsInPdf = include)
    }

    fun setPrefetchPdfsOnWifi(enabled: Boolean) {
        configurationStorage.config[E39Config.NewsreaderConfig.prefetchPdfsOnWifi] = enabled
        _settings.value = _settings.value.copy(prefetchPdfsOnWifi = enabled)
    }

    fun setAutoMarkDoneOnDetailsView(enabled: Boolean) {
        configurationStorage.config[E39Config.NewsreaderConfig.autoMarkDoneOnDetailsView] = enabled
        _settings.value = _settings.value.copy(autoMarkDoneOnDetailsView = enabled)
    }
}
