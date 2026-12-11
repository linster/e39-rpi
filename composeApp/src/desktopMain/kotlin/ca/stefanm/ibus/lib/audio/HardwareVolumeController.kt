package ca.stefanm.ibus.lib.audio

import androidx.compose.ui.input.key.Key
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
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

/** Global hardware volume/mute hotkey actions (#146). */
enum class VolumeKeyAction {
    UP,
    DOWN,
    MUTE,
}

/** Transient non-blocking Volume OSD banner state shown over any HMI screen (#146). */
data class VolumeOsdState(
    val outputName: String,
    val outputKind: AudioOutputKind,
    val volumePercent: Int,
    val muted: Boolean,
)

/**
 * Handles global `KEY_VOLUMEUP`, `KEY_VOLUMEDOWN`, and `KEY_MUTE` hardware keys
 * across any screen (#146): adjusts the default PipeWire sink via [AudioOutputsRepository]
 * (±5%, clamped 0..100%, auto-unmuting on `UP`) and publishes a transient [osdState]
 * that auto-dismisses without stealing focus from video/music playback.
 */
@ApplicationScope
class HardwareVolumeController internal constructor(
    private val audioOutputsRepository: AudioOutputsRepository,
    private val logger: Logger,
    private val scope: CoroutineScope,
    private val osdDurationMs: Long,
) {
    @Inject
    constructor(
        audioOutputsRepository: AudioOutputsRepository,
        logger: Logger,
    ) : this(
        audioOutputsRepository = audioOutputsRepository,
        logger = logger,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        osdDurationMs = DEFAULT_OSD_DURATION_MS,
    )

    companion object {
        const val TAG = "HardwareVolumeController"
        const val VOLUME_STEP_PERCENT = 5
        const val MIN_VOLUME_PERCENT = 0
        const val MAX_VOLUME_PERCENT = 100
        const val DEFAULT_OSD_DURATION_MS = 2_000L

        fun mapComposeKey(key: Key): VolumeKeyAction? = when (key) {
            Key.VolumeUp -> VolumeKeyAction.UP
            Key.VolumeDown -> VolumeKeyAction.DOWN
            Key.VolumeMute -> VolumeKeyAction.MUTE
            else -> null
        }
    }

    private val _osdState = MutableStateFlow<VolumeOsdState?>(null)
    val osdState: StateFlow<VolumeOsdState?> = _osdState.asStateFlow()

    private var dismissJob: Job? = null

    /** Fire-and-forget entry point for Compose `onPreviewKeyEvent`. */
    fun dispatchKeyAsync(action: VolumeKeyAction) {
        scope.launch { handleKey(action) }
    }

    /** Execute a volume/mute hotkey action; returns `true` if handled. */
    suspend fun handleKey(action: VolumeKeyAction): Boolean {
        if (!audioOutputsRepository.canChange()) return false
        val current = audioOutputsRepository.defaultOutput.value ?: audioOutputsRepository.default() ?: return false

        var nextVolume = current.volumePercent
        var nextMuted = current.muted

        when (action) {
            VolumeKeyAction.UP -> {
                nextVolume = (current.volumePercent + VOLUME_STEP_PERCENT).coerceIn(MIN_VOLUME_PERCENT, MAX_VOLUME_PERCENT)
                val volRes = audioOutputsRepository.setVolume(current, nextVolume)
                if (volRes.isFailure) {
                    logger.w(TAG, "Vol+ failed: ${volRes.exceptionOrNull()?.message}")
                    return false
                }
                if (current.muted) {
                    audioOutputsRepository.setMuted(current, false).onSuccess { nextMuted = false }
                }
            }
            VolumeKeyAction.DOWN -> {
                nextVolume = (current.volumePercent - VOLUME_STEP_PERCENT).coerceIn(MIN_VOLUME_PERCENT, MAX_VOLUME_PERCENT)
                val volRes = audioOutputsRepository.setVolume(current, nextVolume)
                if (volRes.isFailure) {
                    logger.w(TAG, "Vol- failed: ${volRes.exceptionOrNull()?.message}")
                    return false
                }
            }
            VolumeKeyAction.MUTE -> {
                nextMuted = !current.muted
                val muteRes = audioOutputsRepository.setMuted(current, nextMuted)
                if (muteRes.isFailure) {
                    logger.w(TAG, "Mute toggle failed: ${muteRes.exceptionOrNull()?.message}")
                    return false
                }
            }
        }

        showOsd(
            VolumeOsdState(
                outputName = current.description,
                outputKind = current.kind,
                volumePercent = nextVolume,
                muted = nextMuted,
            )
        )
        return true
    }

    fun dismissOsd() {
        dismissJob?.cancel()
        dismissJob = null
        _osdState.value = null
    }

    private fun showOsd(state: VolumeOsdState) {
        _osdState.value = state
        dismissJob?.cancel()
        dismissJob = scope.launch {
            delay(osdDurationMs)
            _osdState.value = null
        }
    }
}
