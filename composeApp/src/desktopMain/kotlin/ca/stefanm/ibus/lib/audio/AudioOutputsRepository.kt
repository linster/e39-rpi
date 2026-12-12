package ca.stefanm.ibus.lib.audio

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * Reactive, testable abstraction over PipeWire audio sinks (#146).
 *
 * Production uses [PipeWireAudioOutputsRepository] (wrapping [AudioOutputs] `pw-dump` / `wpctl`);
 * desktop dev and `uitest` use [FakeAudioOutputsRepository] (`audioConfig.useFakeData = true`).
 */
interface AudioOutputsRepository {
    val isFake: Boolean
    val outputs: StateFlow<List<AudioOutput>>
    val defaultOutput: StateFlow<AudioOutput?>

    fun canChange(): Boolean
    suspend fun refresh(): List<AudioOutput>
    suspend fun list(): List<AudioOutput> = refresh()
    suspend fun default(): AudioOutput? = refresh().firstOrNull { it.isDefault }
    suspend fun setVolume(output: AudioOutput, percent: Int): Result<Unit>
    suspend fun setMuted(output: AudioOutput, muted: Boolean): Result<Unit>
    suspend fun makeDefault(output: AudioOutput): Result<Unit>
    suspend fun reclaimBluetoothFocus(output: AudioOutput): Result<Unit>
}

/** Wraps [AudioOutputs] (`pw-dump` / `wpctl`) and publishes reactive [outputs] / [defaultOutput] flows. */
@ApplicationScope
class PipeWireAudioOutputsRepository @Inject constructor(
    private val audioOutputs: AudioOutputs,
) : AudioOutputsRepository {

    override val isFake: Boolean = false

    private val _outputs = MutableStateFlow<List<AudioOutput>>(emptyList())
    override val outputs: StateFlow<List<AudioOutput>> = _outputs.asStateFlow()

    private val _defaultOutput = MutableStateFlow<AudioOutput?>(null)
    override val defaultOutput: StateFlow<AudioOutput?> = _defaultOutput.asStateFlow()

    override fun canChange(): Boolean = audioOutputs.canChange()

    override suspend fun refresh(): List<AudioOutput> {
        val current = audioOutputs.list()
        publish(current)
        return current
    }

    override suspend fun setVolume(output: AudioOutput, percent: Int): Result<Unit> =
        audioOutputs.setVolume(output, percent).onSuccess {
            val clamped = percent.coerceIn(0, 150)
            publish(_outputs.value.map { if (it.id == output.id) it.copy(volumePercent = clamped) else it })
        }

    override suspend fun setMuted(output: AudioOutput, muted: Boolean): Result<Unit> =
        audioOutputs.setMuted(output, muted).onSuccess {
            publish(_outputs.value.map { if (it.id == output.id) it.copy(muted = muted) else it })
        }

    override suspend fun makeDefault(output: AudioOutput): Result<Unit> =
        audioOutputs.makeDefault(output).onSuccess {
            val updated = _outputs.value
                .map { it.copy(isDefault = it.id == output.id) }
                .sortedWith(compareByDescending<AudioOutput> { it.isDefault }.thenBy { it.description })
            publish(updated)
        }

    override suspend fun reclaimBluetoothFocus(output: AudioOutput): Result<Unit> =
        audioOutputs.reclaimBluetoothFocus(output)

    private fun publish(list: List<AudioOutput>) {
        _outputs.value = list
        _defaultOutput.value = list.firstOrNull { it.isDefault } ?: list.firstOrNull()
    }
}

/**
 * Controllable in-memory audio outputs for desktop dev, `AudioDebugWindow`, and `uitest` (#146).
 */
@ApplicationScope
class FakeAudioOutputsRepository @Inject constructor(
    private val logger: Logger,
) : AudioOutputsRepository {

    companion object {
        const val TAG = "FakeAudioOutputsRepo"

        val SPEAKER_SINK = AudioOutput(
            id = 10,
            name = "alsa_output.platform-es8389.stereo",
            description = "Cardputer Speaker",
            volumePercent = 65,
            muted = false,
            isDefault = true,
            kind = AudioOutputKind.SPEAKER,
        )

        val HEADPHONES_SINK = AudioOutput(
            id = 20,
            name = "alsa_output.platform-es8389.headphones",
            description = "Headphones",
            volumePercent = 55,
            muted = false,
            isDefault = false,
            kind = AudioOutputKind.HEADPHONES,
        )

        val HDMI_SINK = AudioOutput(
            id = 30,
            name = "alsa_output.platform-hdmi.stereo",
            description = "HDMI TV Audio",
            volumePercent = 70,
            muted = false,
            isDefault = false,
            kind = AudioOutputKind.HDMI,
        )

        val BLUETOOTH_SINK = AudioOutput(
            id = 40,
            name = "bluez_output.AA_BB_CC_DD_EE_FF.1",
            description = "JBL Go Speaker",
            volumePercent = 60,
            muted = false,
            isDefault = false,
            kind = AudioOutputKind.BLUETOOTH,
        )

        val DEFAULT_OUTPUTS = listOf(SPEAKER_SINK, HEADPHONES_SINK, BLUETOOTH_SINK)
    }

    override val isFake: Boolean = true

    private var _canChange = true
    private val _outputs = MutableStateFlow(sortOutputs(DEFAULT_OUTPUTS))
    override val outputs: StateFlow<List<AudioOutput>> = _outputs.asStateFlow()

    private val _defaultOutput = MutableStateFlow<AudioOutput?>(_outputs.value.firstOrNull { it.isDefault })
    override val defaultOutput: StateFlow<AudioOutput?> = _defaultOutput.asStateFlow()

    val reclaimedFocusIds = mutableListOf<Int>()

    override fun canChange(): Boolean = _canChange

    fun setCanChange(enabled: Boolean) {
        _canChange = enabled
    }

    fun setOutputs(list: List<AudioOutput>) {
        publish(sortOutputs(list))
    }

    /** Plug or unplug an optional sink (e.g. Headphones, HDMI TV, Bluetooth speaker). */
    fun toggleSink(sink: AudioOutput, makeDefaultWhenAdded: Boolean = false) {
        val current = _outputs.value
        val exists = current.any { it.id == sink.id }
        val next = if (exists) {
            val remaining = current.filterNot { it.id == sink.id }
            if (remaining.isNotEmpty() && remaining.none { it.isDefault }) {
                remaining.mapIndexed { idx, item -> item.copy(isDefault = idx == 0) }
            } else {
                remaining
            }
        } else {
            val base = if (makeDefaultWhenAdded) current.map { it.copy(isDefault = false) } else current
            base + sink.copy(isDefault = makeDefaultWhenAdded || base.isEmpty())
        }
        publish(sortOutputs(next))
    }

    fun reset() {
        _canChange = true
        reclaimedFocusIds.clear()
        publish(sortOutputs(DEFAULT_OUTPUTS))
    }

    override suspend fun refresh(): List<AudioOutput> = _outputs.value

    override suspend fun default(): AudioOutput? = _defaultOutput.value

    override suspend fun setVolume(output: AudioOutput, percent: Int): Result<Unit> {
        if (!_canChange) return Result.failure(IllegalStateException("Audio isn't managed by the HMI on this system"))
        val clamped = percent.coerceIn(0, 150)
        logger.i(TAG, "Simulated ${output.description} volume -> $clamped%")
        publish(sortOutputs(_outputs.value.map { if (it.id == output.id) it.copy(volumePercent = clamped) else it }))
        return Result.success(Unit)
    }

    override suspend fun setMuted(output: AudioOutput, muted: Boolean): Result<Unit> {
        if (!_canChange) return Result.failure(IllegalStateException("Audio isn't managed by the HMI on this system"))
        logger.i(TAG, "Simulated ${output.description} muted -> $muted")
        publish(sortOutputs(_outputs.value.map { if (it.id == output.id) it.copy(muted = muted) else it }))
        return Result.success(Unit)
    }

    override suspend fun makeDefault(output: AudioOutput): Result<Unit> {
        if (!_canChange) return Result.failure(IllegalStateException("Audio isn't managed by the HMI on this system"))
        logger.i(TAG, "Simulated default output -> ${output.description}")
        publish(sortOutputs(_outputs.value.map { it.copy(isDefault = it.id == output.id) }))
        return Result.success(Unit)
    }

    override suspend fun reclaimBluetoothFocus(output: AudioOutput): Result<Unit> {
        if (!_canChange) return Result.failure(IllegalStateException("Audio isn't managed by the HMI on this system"))
        if (!output.isBluetooth) return Result.failure(IllegalArgumentException("${output.description} is not a Bluetooth output"))
        logger.i(TAG, "Simulated reclaim Bluetooth focus -> ${output.description}")
        reclaimedFocusIds += output.id
        return Result.success(Unit)
    }

    private fun publish(list: List<AudioOutput>) {
        _outputs.value = list
        _defaultOutput.value = list.firstOrNull { it.isDefault } ?: list.firstOrNull()
    }

    private fun sortOutputs(list: List<AudioOutput>): List<AudioOutput> =
        list.sortedWith(compareByDescending<AudioOutput> { it.isDefault }.thenBy { it.description })
}
