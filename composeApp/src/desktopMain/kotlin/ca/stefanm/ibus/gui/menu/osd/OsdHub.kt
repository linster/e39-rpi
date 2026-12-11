package ca.stefanm.ibus.gui.menu.osd

import ca.stefanm.ibus.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Strongly-typed transient on-screen display banners posted to [OsdHub].
 */
sealed interface OsdMessage {
    val title: String
    val valueText: String
    val progressFraction: Float
    val isWarning: Boolean
    val durationMs: Long

    data class Volume(
        val outputLabel: String,
        val outputName: String,
        val volumePercent: Int,
        val muted: Boolean,
        override val durationMs: Long = DEFAULT_DURATION_MS,
    ) : OsdMessage {
        override val title: String get() = "$outputLabel: $outputName"
        override val valueText: String get() = if (muted) "Muted" else "$volumePercent%"
        override val progressFraction: Float get() = volumePercent.coerceIn(0, 100) / 100f
        override val isWarning: Boolean get() = muted
    }

    data class Brightness(
        val percent: Int,
        val screenOn: Boolean,
        override val durationMs: Long = DEFAULT_DURATION_MS,
    ) : OsdMessage {
        override val title: String get() = "Backlight"
        override val valueText: String get() = "$percent%"
        override val progressFraction: Float get() = percent.coerceIn(0, 100) / 100f
        override val isWarning: Boolean get() = false
    }

    companion object {
        const val DEFAULT_DURATION_MS = 2_000L
    }
}

/**
 * Central hub for transient, non-focus-stealing OSD banners (volume, brightness, etc.),
 * mirroring `NotificationHub`: owns a single active banner and auto-dismiss timer so
 * back-to-back OSD events cleanly replace one another instead of stacking.
 */
@ApplicationScope
class OsdHub internal constructor(
    private val scope: CoroutineScope,
    private val defaultDurationMs: Long,
) {
    @Inject
    constructor() : this(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        defaultDurationMs = OsdMessage.DEFAULT_DURATION_MS,
    )

    private val _currentOsd = MutableStateFlow<OsdMessage?>(null)
    private val _isOsdVisible = MutableStateFlow(false)

    val currentOsd: StateFlow<OsdMessage?>
        get() = _currentOsd.asStateFlow()

    val isOsdVisible: StateFlow<Boolean>
        get() = _isOsdVisible.asStateFlow()

    private var hideTimer: Job? = null

    @Synchronized
    fun postOsd(message: OsdMessage) {
        hideTimer?.cancel()
        _currentOsd.value = message
        _isOsdVisible.value = true
        val effectiveDurationMs = message.durationMs.takeIf { it > 0L } ?: defaultDurationMs
        hideTimer = scope.launch {
            delay(effectiveDurationMs)
            hideIfCurrent(message)
        }
    }

    @Synchronized
    private fun hideIfCurrent(message: OsdMessage) {
        // Keep currentOsd intact while PaneManager's AnimatedVisibility exit runs,
        // matching NotificationHub.hideIfCurrent.
        if (_currentOsd.value === message) {
            _isOsdVisible.value = false
        }
    }

    @Synchronized
    fun clearOsd() {
        hideTimer?.cancel()
        hideTimer = null
        _isOsdVisible.value = false
        _currentOsd.value = null
    }
}
