package ca.stefanm.ibus.gui.menu.display

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import com.uchuhimo.konf.Config
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject

/** Saved display settings stored in `config.conf`. */
data class SavedDisplaySettings(
    val profile: DisplayProfile,
    val customSize: Pair<Int, Int>,
    val devZoom: Float,
)

/**
 * Owns the HMI's resolved [DisplayMetrics] (#88, #130): reads saved settings
 * (`DisplayProfile`, `HmiWindowSize`, `DevZoom`) from `config.conf`, supports
 * live developer preview overrides without modifying disk, tracks the actual
 * measured screen size in kiosk mode (for HDMI hotplug), and persists explicit
 * "Save to config" updates back to `config.conf`.
 */
@ApplicationScope
class DisplayMetricsRepository internal constructor(
    private val config: Config,
    val configFile: File?,
    private val isKioskProvider: () -> Boolean,
) {
    @Inject
    constructor(configurationStorage: ConfigurationStorage) : this(
        config = configurationStorage.config,
        configFile = configurationStorage.configFile,
        isKioskProvider = { configurationStorage.config[E39Config.CarPlatformConfigSpec._isPi] },
    )

    private fun readSaved(): SavedDisplaySettings = SavedDisplaySettings(
        profile = DisplayProfile.fromConfig(config[E39Config.WindowManagerConfig.displayProfile]),
        customSize = config[E39Config.WindowManagerConfig.hmiWindowSize],
        devZoom = config[E39Config.WindowManagerConfig.devZoom],
    )

    private val _savedSettings = MutableStateFlow(readSaved())
    val savedSettings: StateFlow<SavedDisplaySettings> = _savedSettings.asStateFlow()

    private val _previewOverride = MutableStateFlow<SavedDisplaySettings?>(null)
    val previewOverride: StateFlow<SavedDisplaySettings?> = _previewOverride.asStateFlow()

    private val _actualScreenPx = MutableStateFlow<Pair<Int, Int>?>(null)
    val actualScreenPx: StateFlow<Pair<Int, Int>?> = _actualScreenPx.asStateFlow()

    private val _metrics = MutableStateFlow(computeMetrics())
    val metrics: StateFlow<DisplayMetrics> = _metrics.asStateFlow()

    val activeSettings: SavedDisplaySettings
        get() = _previewOverride.value ?: _savedSettings.value

    val hasUnsavedPreview: Boolean
        get() = _previewOverride.value != null && _previewOverride.value != _savedSettings.value

    /** Preview a display preset and/or dev zoom live without writing `config.conf`. */
    fun setPreview(
        profile: DisplayProfile = activeSettings.profile,
        devZoom: Float = activeSettings.devZoom,
        customSize: Pair<Int, Int> = activeSettings.customSize,
    ) {
        val next = SavedDisplaySettings(
            profile = profile,
            customSize = customSize.first.coerceAtLeast(160) to customSize.second.coerceAtLeast(120),
            devZoom = devZoom.coerceIn(0.5f, 4.0f),
        )
        _previewOverride.value = if (next == _savedSettings.value) null else next
        recompute()
    }

    /** End live preview and return to the settings saved in `config.conf`. */
    fun clearPreview() {
        _previewOverride.value = null
        recompute()
    }

    /** Persist the currently active (or previewed) display settings to `config.conf`. */
    fun saveCurrentToConfig(): SavedDisplaySettings {
        val toSave = activeSettings
        val resolvedSize = if (toSave.profile.widthPx != null && toSave.profile.heightPx != null) {
            toSave.profile.widthPx to toSave.profile.heightPx
        } else {
            toSave.customSize
        }
        config[E39Config.WindowManagerConfig.displayProfile] = toSave.profile.name
        config[E39Config.WindowManagerConfig.devZoom] = toSave.devZoom
        config[E39Config.WindowManagerConfig.hmiWindowSize] = resolvedSize
        val saved = SavedDisplaySettings(toSave.profile, resolvedSize, toSave.devZoom)
        _savedSettings.value = saved
        _previewOverride.value = null
        recompute()
        return saved
    }

    /** Record the actual measured content viewport (used for kiosk auto-scale and debug readout). */
    fun updateActualScreenPx(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        val next = widthPx to heightPx
        if (_actualScreenPx.value != next) {
            _actualScreenPx.value = next
            if (isKioskProvider()) {
                recompute()
            }
        }
    }

    private fun computeMetrics(): DisplayMetrics {
        val active = activeSettings
        return DisplayMetrics.resolve(
            profile = active.profile,
            customSize = active.customSize,
            devZoom = active.devZoom,
            isKiosk = isKioskProvider(),
            actualScreenPx = _actualScreenPx.value,
        )
    }

    private fun recompute() {
        _metrics.value = computeMetrics()
    }
}
