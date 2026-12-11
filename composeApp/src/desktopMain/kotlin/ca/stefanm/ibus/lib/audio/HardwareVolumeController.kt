package ca.stefanm.ibus.lib.audio

import androidx.compose.ui.input.key.Key
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.osd.OsdHub
import ca.stefanm.ibus.gui.menu.osd.OsdMessage
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Global hardware volume/mute hotkey actions (#146). */
enum class VolumeKeyAction {
    UP,
    DOWN,
    MUTE,
}

/**
 * Handles global `KEY_VOLUMEUP`, `KEY_VOLUMEDOWN`, and `KEY_MUTE` hardware keys
 * across any screen (#146): adjusts the default PipeWire sink via [AudioOutputsRepository]
 * (±5%, clamped 0..100%, auto-unmuting on `UP`) and posts a transient volume banner to [OsdHub].
 */
@ApplicationScope
class HardwareVolumeController internal constructor(
    private val audioOutputsRepository: AudioOutputsRepository,
    private val osdHub: OsdHub,
    private val logger: Logger,
    private val scope: CoroutineScope,
) {
    @Inject
    constructor(
        audioOutputsRepository: AudioOutputsRepository,
        osdHub: OsdHub,
        logger: Logger,
    ) : this(
        audioOutputsRepository = audioOutputsRepository,
        osdHub = osdHub,
        logger = logger,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    companion object {
        const val TAG = "HardwareVolumeController"
        const val VOLUME_STEP_PERCENT = 5
        const val MIN_VOLUME_PERCENT = 0
        const val MAX_VOLUME_PERCENT = 100

        fun mapComposeKey(key: Key): VolumeKeyAction? = when (key) {
            Key.VolumeUp -> VolumeKeyAction.UP
            Key.VolumeDown -> VolumeKeyAction.DOWN
            Key.VolumeMute -> VolumeKeyAction.MUTE
            else -> null
        }
    }

    /** Fire-and-forget entry point for Compose `onPreviewKeyEvent`. */
    fun dispatchKeyAsync(action: VolumeKeyAction) {
        scope.launch { handleKey(action) }
    }

    /** Execute a volume/mute hotkey action; returns `true` if handled. */
    suspend fun handleKey(action: VolumeKeyAction): Boolean {
        if (!audioOutputsRepository.canChange()) return false
        val currentOutput = audioOutputsRepository.defaultOutput.value ?: audioOutputsRepository.default() ?: return false

        var nextVolume = currentOutput.volumePercent
        var nextMuted = currentOutput.muted

        when (action) {
            VolumeKeyAction.UP -> {
                nextVolume = (currentOutput.volumePercent + VOLUME_STEP_PERCENT).coerceIn(MIN_VOLUME_PERCENT, MAX_VOLUME_PERCENT)
                val volumeResult = audioOutputsRepository.setVolume(currentOutput, nextVolume)
                if (volumeResult.isFailure) {
                    logger.w(TAG, "Vol+ failed: ${volumeResult.exceptionOrNull()?.message}")
                    return false
                }
                if (currentOutput.muted) {
                    audioOutputsRepository.setMuted(currentOutput, false).onSuccess { nextMuted = false }
                }
            }
            VolumeKeyAction.DOWN -> {
                nextVolume = (currentOutput.volumePercent - VOLUME_STEP_PERCENT).coerceIn(MIN_VOLUME_PERCENT, MAX_VOLUME_PERCENT)
                val volumeResult = audioOutputsRepository.setVolume(currentOutput, nextVolume)
                if (volumeResult.isFailure) {
                    logger.w(TAG, "Vol- failed: ${volumeResult.exceptionOrNull()?.message}")
                    return false
                }
            }
            VolumeKeyAction.MUTE -> {
                nextMuted = !currentOutput.muted
                val muteResult = audioOutputsRepository.setMuted(currentOutput, nextMuted)
                if (muteResult.isFailure) {
                    logger.w(TAG, "Mute toggle failed: ${muteResult.exceptionOrNull()?.message}")
                    return false
                }
            }
        }

        osdHub.postOsd(
            OsdMessage.Volume(
                outputLabel = currentOutput.kind.label,
                outputName = currentOutput.description,
                volumePercent = nextVolume,
                muted = nextMuted,
            )
        )
        return true
    }
}
