package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import androidx.compose.ui.input.key.Key
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

/**
 * Coordinates hardware backlight hotkeys, transient Brightness OSD, media blanking
 * inhibitors, and the idle screen-timeout state machine (active → dim → blank →
 * wake-consumes-first-event) (#145).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ApplicationScope
class ScreenTimeoutController internal constructor(
    private val backlightRepository: BacklightRepository,
    private val inputEvents: SharedFlow<InputEvent>,
    private val knobMain: KnobListenerService?,
    private val knobMainAux: KnobListenerService?,
    private val knobModal: KnobListenerService?,
    private val logger: Logger,
    private val scope: CoroutineScope,
    private val dimLeadTimeMs: Long,
    private val osdDurationMs: Long,
    initialKeepScreenOnDuringMedia: Boolean,
    private val saveKeepScreenOnDuringMedia: (Boolean) -> Unit,
) {
    @Inject
    constructor(
        backlightRepository: BacklightRepository,
        @Named(ApplicationModule.INPUT_EVENTS) inputEvents: SharedFlow<InputEvent>,
        @Named(ApplicationModule.KNOB_LISTENER_MAIN) knobMain: KnobListenerService,
        @Named(ApplicationModule.KNOB_LISTENER_MAIN_AUX) knobMainAux: KnobListenerService,
        @Named(ApplicationModule.KNOB_LISTENER_MODAL) knobModal: KnobListenerService,
        configurationStorage: ConfigurationStorage,
        logger: Logger,
    ) : this(
        backlightRepository = backlightRepository,
        inputEvents = inputEvents,
        knobMain = knobMain,
        knobMainAux = knobMainAux,
        knobModal = knobModal,
        logger = logger,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        dimLeadTimeMs = DEFAULT_DIM_LEAD_MS,
        osdDurationMs = DEFAULT_OSD_DURATION_MS,
        initialKeepScreenOnDuringMedia = configurationStorage.config[E39Config.BacklightConfig.keepScreenOnDuringMedia],
        saveKeepScreenOnDuringMedia = { enabled ->
            configurationStorage.config[E39Config.BacklightConfig.keepScreenOnDuringMedia] = enabled
        },
    )

    companion object {
        const val TAG = "ScreenTimeoutController"
        const val DEFAULT_DIM_LEAD_MS = 10_000L
        const val DEFAULT_OSD_DURATION_MS = 2_000L

        fun mapComposeKey(key: Key): BrightnessKeyAction? = when (key) {
            Key.BrightnessUp -> BrightnessKeyAction.UP
            Key.BrightnessDown -> BrightnessKeyAction.DOWN
            else -> null
        }
    }

    private data class SavedKnobStates(
        val main: Boolean,
        val mainAux: Boolean,
        val modal: Boolean,
    )

    private val _activeInhibitors = MutableStateFlow<Set<String>>(emptySet())
    val activeInhibitors: StateFlow<Set<String>> = _activeInhibitors.asStateFlow()

    private val _keepScreenOnDuringMedia = MutableStateFlow(initialKeepScreenOnDuringMedia)
    val keepScreenOnDuringMedia: StateFlow<Boolean> = _keepScreenOnDuringMedia.asStateFlow()

    private val _osdState = MutableStateFlow<BrightnessOsdState?>(null)
    val osdState: StateFlow<BrightnessOsdState?> = _osdState.asStateFlow()

    private val _wakeConsumedCount = MutableStateFlow(0)
    val wakeConsumedCount: StateFlow<Int> = _wakeConsumedCount.asStateFlow()

    private var savedKnobStates: SavedKnobStates? = null
    private var idleJob: Job? = null
    private var osdJob: Job? = null
    private var running = false

    val isInhibited: Boolean
        get() = _keepScreenOnDuringMedia.value && _activeInhibitors.value.isNotEmpty()

    /** Suspend loop run by `ScreenTimeoutService` (or tests) observing `INPUT_EVENTS`. */
    suspend fun runIdleMonitor() {
        running = true
        scheduleIdleTimer()
        try {
            inputEvents.collect {
                onInputEventActivity()
            }
        } finally {
            running = false
            idleJob?.cancel()
            restoreKnobListeners()
        }
    }

    fun setKeepScreenOnDuringMedia(enabled: Boolean) {
        _keepScreenOnDuringMedia.value = enabled
        runCatching { saveKeepScreenOnDuringMedia(enabled) }
        scheduleIdleTimer()
    }

    fun setTimeoutSeconds(seconds: Int) {
        backlightRepository.setTimeoutSeconds(seconds)
        scheduleIdleTimer()
    }

    fun setInhibit(reason: String, active: Boolean) {
        _activeInhibitors.value = if (active) {
            _activeInhibitors.value + reason
        } else {
            _activeInhibitors.value - reason
        }
        scheduleIdleTimer()
    }

    fun acquireInhibit(reason: String): AutoCloseable {
        setInhibit(reason, true)
        return AutoCloseable { setInhibit(reason, false) }
    }

    /**
     * Called on AWT/Compose key presses or pointer taps while the HMI window is focused.
     * Returns `true` when the screen was blanked and this activity was consumed solely to wake it.
     */
    fun onUserKeyOrPointerActivity(): Boolean {
        val st = backlightRepository.state.value
        if (st != null && !st.screenOn) {
            _wakeConsumedCount.value += 1
            scope.launch { wake() }
            return true
        }
        if (st != null && st.dimmed) {
            scope.launch { wake() }
        } else {
            scheduleIdleTimer()
        }
        return false
    }

    private suspend fun onInputEventActivity() {
        val st = backlightRepository.state.value
        if (st != null && !st.screenOn) {
            // Knob listeners were disabled on blank; because INPUT_EVENTS has no replay,
            // waking here consumes this event cleanly so it cannot click the underlying screen.
            _wakeConsumedCount.value += 1
            wake()
            return
        }
        if (st != null && st.dimmed) {
            wake()
        } else {
            scheduleIdleTimer()
        }
    }

    fun dispatchBrightnessKeyAsync(action: BrightnessKeyAction) {
        scope.launch { handleBrightnessKey(action) }
    }

    suspend fun handleBrightnessKey(action: BrightnessKeyAction): Boolean {
        if (!backlightRepository.canControl()) return false
        val current = backlightRepository.state.value ?: backlightRepository.refresh() ?: return false

        // If blanked, first restore knob listeners cleanly.
        if (!current.screenOn) {
            restoreKnobListeners()
        }
        val delta = when (action) {
            BrightnessKeyAction.UP -> BacklightMath.HOTKEY_STEP_PERCENT
            BrightnessKeyAction.DOWN -> -BacklightMath.HOTKEY_STEP_PERCENT
        }
        val res = backlightRepository.adjustPercent(delta)
        if (res.isFailure) return false

        val updated = backlightRepository.state.value ?: return true
        showOsd(BrightnessOsdState(percent = updated.percent, screenOn = updated.screenOn))
        scheduleIdleTimer()
        return true
    }

    suspend fun forceDim() {
        if (!backlightRepository.canControl()) return
        idleJob?.cancel()
        backlightRepository.setDimmed(true)
    }

    suspend fun forceBlank() {
        if (!backlightRepository.canControl()) return
        idleJob?.cancel()
        dismissOsd()
        captureAndDisableKnobListeners()
        backlightRepository.setScreenOn(false)
    }

    suspend fun wake() {
        if (!backlightRepository.canControl()) {
            restoreKnobListeners()
            return
        }
        backlightRepository.setScreenOn(true)
        restoreKnobListeners()
        scheduleIdleTimer()
    }

    fun dismissOsd() {
        osdJob?.cancel()
        osdJob = null
        _osdState.value = null
    }

    fun resetDiagnostics() {
        dismissOsd()
        _wakeConsumedCount.value = 0
        restoreKnobListeners()
        scheduleIdleTimer()
    }

    private fun showOsd(state: BrightnessOsdState) {
        _osdState.value = state
        osdJob?.cancel()
        osdJob = scope.launch {
            delay(osdDurationMs)
            _osdState.value = null
        }
    }

    internal fun scheduleIdleTimer() {
        idleJob?.cancel()
        idleJob = null
        if (!running) return
        val st = backlightRepository.state.value ?: return
        if (!backlightRepository.canControl()) return
        if (!st.screenOn || st.timeoutSeconds <= 0 || isInhibited) return

        val timeoutMs = st.timeoutSeconds * 1000L
        idleJob = scope.launch {
            val lead = dimLeadTimeMs.coerceIn(0L, timeoutMs)
            val preDimDelay = (timeoutMs - lead).coerceAtLeast(0L)
            if (preDimDelay > 0L) {
                delay(preDimDelay)
                if (!isInhibited && backlightRepository.state.value?.screenOn == true) {
                    backlightRepository.setDimmed(true)
                }
            }
            if (lead > 0L) {
                delay(lead)
            }
            if (!isInhibited && backlightRepository.state.value?.screenOn == true) {
                logger.i(TAG, "Idle timeout (${st.timeoutSeconds}s) reached; blanking backlight")
                dismissOsd()
                captureAndDisableKnobListeners()
                backlightRepository.setScreenOn(false)
            }
        }
    }

    private fun captureAndDisableKnobListeners() {
        if (savedKnobStates == null && (knobMain != null || knobMainAux != null || knobModal != null)) {
            savedKnobStates = SavedKnobStates(
                main = knobMain?.listenerEnabled?.value ?: true,
                mainAux = knobMainAux?.listenerEnabled?.value ?: false,
                modal = knobModal?.listenerEnabled?.value ?: false,
            )
        }
        knobMain?.disableListener()
        knobMainAux?.disableListener()
        knobModal?.disableListener()
    }

    private fun restoreKnobListeners() {
        val saved = savedKnobStates ?: return
        savedKnobStates = null
        if (saved.main) knobMain?.enableListener()
        if (saved.mainAux) knobMainAux?.enableListener()
        if (saved.modal) knobModal?.enableListener()
    }
}
