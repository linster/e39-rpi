package ca.stefanm.ibus.gui.apps.gallery.impl

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject

enum class SlideshowSortMode(val label: String, val description: String) {
    SHUFFLE("Shuffle", "Randomize slide order on each cycle."),
    ALPHABETIC("Name (A–Z)", "Sort files alphabetically by name."),
    ALPHABETIC_INV("Name (Z–A)", "Sort files in reverse alphabetical order."),
    MODIFIED_DATE("Modified (Old–New)", "Sort files by last modified timestamp."),
    MODIFIED_DATE_INV("Modified (New–Old)", "Sort files newest modified first."),
    DATE_TAKEN("Date Taken (Old–New)", "Sort by EXIF capture date, falling back to modified time."),
    DATE_TAKEN_INV("Date Taken (New–Old)", "Sort newest EXIF capture date first."),
    NO_SORT("Filesystem Order", "Leave filesystem directory order untouched.");

    companion object {
        fun fromConfig(raw: String?): SlideshowSortMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SHUFFLE
    }
}

enum class SlideshowMediaFilter(val label: String) {
    IMAGES_ONLY("Images only"),
    IMAGES_AND_VIDEO("Images + Video");

    companion object {
        fun fromConfig(raw: String?): SlideshowMediaFilter =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: IMAGES_ONLY
    }
}

enum class SlideshowTriggerMode(val label: String) {
    MANUAL("Manual only"),
    AUTO_START_ON_LAUNCH("Auto-start on launch"),
    IDLE_SCREENSAVER("Idle screensaver"),
    AUTO_START_AND_IDLE("Auto-start + Idle");

    val autoStartOnLaunch: Boolean
        get() = this == AUTO_START_ON_LAUNCH || this == AUTO_START_AND_IDLE

    val idleScreensaverEnabled: Boolean
        get() = this == IDLE_SCREENSAVER || this == AUTO_START_AND_IDLE

    companion object {
        fun fromConfig(raw: String?): SlideshowTriggerMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: MANUAL
    }
}

enum class AutoSlideshowLaunchReason {
    MANUAL,
    AUTO_START,
    IDLE_SCREENSAVER,
}

data class SlideshowMediaItem(
    val file: File,
    val type: FileType,
)

data class AutoSlideshowSettings(
    val rootFolders: List<String> = listOf(DEFAULT_MEDIA_FOLDER),
    val recursive: Boolean = true,
    val slideDurationSeconds: Int = 10,
    val sortMode: SlideshowSortMode = SlideshowSortMode.SHUFFLE,
    val mediaFilter: SlideshowMediaFilter = SlideshowMediaFilter.IMAGES_ONLY,
    val triggerMode: SlideshowTriggerMode = SlideshowTriggerMode.MANUAL,
    val idleTimeoutMinutes: Int = 5,
    val rescanIntervalSeconds: Int = 60,
    val showClockOverlay: Boolean = true,
    val showWeatherOverlay: Boolean = true,
    val showFilenameOverlay: Boolean = false,
    val keepScreenAwake: Boolean = true,
) {
    companion object {
        const val DEFAULT_MEDIA_FOLDER = "/home/hmi/media"
        const val MIN_SLIDE_SECONDS = 2
        const val MAX_SLIDE_SECONDS = 3600
        const val MIN_IDLE_MINUTES = 1
        const val MAX_IDLE_MINUTES = 240
        const val MIN_RESCAN_SECONDS = 10
        const val MAX_RESCAN_SECONDS = 3600
    }

    fun sanitized(): AutoSlideshowSettings = copy(
        rootFolders = rootFolders.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        slideDurationSeconds = slideDurationSeconds.coerceIn(MIN_SLIDE_SECONDS, MAX_SLIDE_SECONDS),
        idleTimeoutMinutes = idleTimeoutMinutes.coerceIn(MIN_IDLE_MINUTES, MAX_IDLE_MINUTES),
        rescanIntervalSeconds = rescanIntervalSeconds.coerceIn(MIN_RESCAN_SECONDS, MAX_RESCAN_SECONDS),
    )
}

/**
 * Persistent settings store for automatic photo-frame / screensaver slideshow mode (#200).
 */
@ApplicationScope
class SlideshowSettingsRepository internal constructor(
    initial: AutoSlideshowSettings,
    private val persist: (AutoSlideshowSettings) -> Unit,
) {
    @Inject
    constructor(configurationStorage: ConfigurationStorage) : this(
        initial = AutoSlideshowSettings(
            rootFolders = configurationStorage.config[E39Config.SlideshowConfig.rootFolders],
            recursive = configurationStorage.config[E39Config.SlideshowConfig.recursive],
            slideDurationSeconds = configurationStorage.config[E39Config.SlideshowConfig.slideDurationSeconds],
            sortMode = SlideshowSortMode.fromConfig(configurationStorage.config[E39Config.SlideshowConfig.sortMode]),
            mediaFilter = SlideshowMediaFilter.fromConfig(configurationStorage.config[E39Config.SlideshowConfig.mediaFilter]),
            triggerMode = SlideshowTriggerMode.fromConfig(configurationStorage.config[E39Config.SlideshowConfig.triggerMode]),
            idleTimeoutMinutes = configurationStorage.config[E39Config.SlideshowConfig.idleTimeoutMinutes],
            rescanIntervalSeconds = configurationStorage.config[E39Config.SlideshowConfig.rescanIntervalSeconds],
            showClockOverlay = configurationStorage.config[E39Config.SlideshowConfig.showClockOverlay],
            showWeatherOverlay = configurationStorage.config[E39Config.SlideshowConfig.showWeatherOverlay],
            showFilenameOverlay = configurationStorage.config[E39Config.SlideshowConfig.showFilenameOverlay],
            keepScreenAwake = configurationStorage.config[E39Config.SlideshowConfig.keepScreenAwake],
        ),
        persist = { s ->
            configurationStorage.config[E39Config.SlideshowConfig.rootFolders] = s.rootFolders
            configurationStorage.config[E39Config.SlideshowConfig.recursive] = s.recursive
            configurationStorage.config[E39Config.SlideshowConfig.slideDurationSeconds] = s.slideDurationSeconds
            configurationStorage.config[E39Config.SlideshowConfig.sortMode] = s.sortMode.name
            configurationStorage.config[E39Config.SlideshowConfig.mediaFilter] = s.mediaFilter.name
            configurationStorage.config[E39Config.SlideshowConfig.triggerMode] = s.triggerMode.name
            configurationStorage.config[E39Config.SlideshowConfig.idleTimeoutMinutes] = s.idleTimeoutMinutes
            configurationStorage.config[E39Config.SlideshowConfig.rescanIntervalSeconds] = s.rescanIntervalSeconds
            configurationStorage.config[E39Config.SlideshowConfig.showClockOverlay] = s.showClockOverlay
            configurationStorage.config[E39Config.SlideshowConfig.showWeatherOverlay] = s.showWeatherOverlay
            configurationStorage.config[E39Config.SlideshowConfig.showFilenameOverlay] = s.showFilenameOverlay
            configurationStorage.config[E39Config.SlideshowConfig.keepScreenAwake] = s.keepScreenAwake
        },
    )

    private val _settings = MutableStateFlow(initial.sanitized())
    val settings: StateFlow<AutoSlideshowSettings> = _settings.asStateFlow()

    fun update(transform: (AutoSlideshowSettings) -> AutoSlideshowSettings) {
        val next = transform(_settings.value).sanitized()
        _settings.value = next
        runCatching { persist(next) }
    }

    fun addFolder(path: String): Boolean {
        val trimmed = path.trim()
        if (trimmed.isEmpty() || trimmed in _settings.value.rootFolders) return false
        update { it.copy(rootFolders = it.rootFolders + trimmed) }
        return true
    }

    fun removeFolder(path: String): Boolean {
        if (path !in _settings.value.rootFolders) return false
        update { it.copy(rootFolders = it.rootFolders.filterNot { f -> f == path }) }
        return true
    }

    fun setSingleFolder(path: String) {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return
        update { it.copy(rootFolders = listOf(trimmed)) }
    }
}
