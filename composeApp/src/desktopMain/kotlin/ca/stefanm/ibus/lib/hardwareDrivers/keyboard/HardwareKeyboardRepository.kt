package ca.stefanm.ibus.lib.hardwareDrivers.keyboard

import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.PhysicalKeyboardSupport
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.event.KeyEvent
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Provider

/**
 * Result of dispatching a hardware key event through [HardwareKeyboardRepository].
 */
data class HardwareKeyDispatchResult(
    val consumed: Boolean,
    val mappedInputEvent: InputEvent? = null,
)

/**
 * Tracks physical keyboard modifier state (`Fn`/`Sym`/`Caps`/`Shift`), live detachable
 * keyboard attachment state (#280), and bridges physical keys to HMI [InputEvent]s when
 * a physical keyboard is attached and no text-entry keyboard overlay is open (#147).
 */
interface HardwareKeyboardRepository {
    val modifierState: StateFlow<KeyboardModifierState>
    val lastKeyEvent: StateFlow<HardwareKeyEvent?>
    val lastMappedInputEvent: StateFlow<InputEvent?>

    /**
     * Live physical keyboard attachment state (#280):
     * - Always `true` on `PhysicalKeyboardSupport.BUILT_IN` (`CARDPUTER_ZERO`).
     * - Live attachment state on `PhysicalKeyboardSupport.DETACHABLE` (`SURFACE_RT`),
     *   defaulting to `false` (safe fallback to on-screen keyboard) when unknown.
     * - Always `false` on `PhysicalKeyboardSupport.NONE` (`E39`, `VOLVO_P2`).
     */
    val isPhysicalKeyboardConnected: StateFlow<Boolean>

    fun currentMachineType(): MachineType
    fun isKeyboardOpen(): Boolean

    /** Re-check live physical keyboard attachment state immediately and return it. */
    fun refreshPhysicalKeyboardAttachment(): Boolean = isPhysicalKeyboardConnected.value

    /**
     * Set or clear an explicit runtime physical keyboard attachment override
     * (used by `TestProbe.SetPhysicalKeyboardAttached`, `surface-bridge-server`, and
     * `HardwareKeyboardDebugWindow`). Pass `null` to resume automatic file/sysfs detection.
     */
    fun setPhysicalKeyboardAttachedOverride(attached: Boolean?) {}

    fun setModifiers(state: KeyboardModifierState)
    fun toggleFn()
    fun toggleSym()
    fun toggleCapsLock()
    fun clearModifiers()

    /** Process a normalized [HardwareKeyEvent] (non-blocking, e.g. from AWT listener or Debug window). */
    fun dispatchKeyEvent(event: HardwareKeyEvent): HardwareKeyDispatchResult

    /** Process a normalized [HardwareKeyEvent] and suspend until any mapped [InputEvent] is emitted. */
    suspend fun dispatchKeyEventSuspend(event: HardwareKeyEvent): HardwareKeyDispatchResult

    /** Process a raw AWT [KeyEvent] from `WindowManager`; returns true if consumed. */
    fun handleAwtKeyEvent(event: KeyEvent, pressed: Boolean): Boolean

    /**
     * Register an active physical-keyboard text input handler while a text prompt is open (#156).
     * Returns a cleanup callback that unregisters the handler when the prompt closes.
     */
    fun registerTextInputHandler(handler: (HardwareKeyEvent) -> Boolean): () -> Unit
}

@ApplicationScope
class DefaultHardwareKeyboardRepository internal constructor(
    private val settingsRepository: CardputerKeyboardSettingsRepository,
    private val inputEventsWriter: MutableSharedFlow<InputEvent>,
    private val machineTypeProvider: () -> MachineType,
    private val keyboardShowingProvider: () -> Boolean,
    private val logger: Logger,
    private val emitScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val attachmentDetector: PhysicalKeyboardAttachmentDetector = PhysicalKeyboardAttachmentDetector(),
    private val autoPollAttachment: Boolean = false,
) : HardwareKeyboardRepository {

    @Inject
    constructor(
        settingsRepository: CardputerKeyboardSettingsRepository,
        @Named(ApplicationModule.INPUT_EVENTS_WRITER)
        inputEventsWriter: MutableSharedFlow<InputEvent>,
        configurationStorage: ConfigurationStorage,
        modalMenuService: Provider<ModalMenuService>,
        logger: Logger,
    ) : this(
        settingsRepository = settingsRepository,
        inputEventsWriter = inputEventsWriter,
        machineTypeProvider = { configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType] },
        keyboardShowingProvider = { modalMenuService.get().isTextKeyboardShowing.value },
        logger = logger,
        autoPollAttachment = true,
    )

    companion object {
        const val TAG = "HardwareKeyboard"
        const val ACTIVE_ATTACHMENT_POLL_MS = 300L
        const val IDLE_ATTACHMENT_POLL_MS = 1_000L
    }

    private val _modifierState = MutableStateFlow(KeyboardModifierState())
    override val modifierState: StateFlow<KeyboardModifierState> = _modifierState.asStateFlow()

    private val _lastKeyEvent = MutableStateFlow<HardwareKeyEvent?>(null)
    override val lastKeyEvent: StateFlow<HardwareKeyEvent?> = _lastKeyEvent.asStateFlow()

    private val _lastMappedInputEvent = MutableStateFlow<InputEvent?>(null)
    override val lastMappedInputEvent: StateFlow<InputEvent?> = _lastMappedInputEvent.asStateFlow()

    @Volatile
    private var physicalKeyboardAttachedOverride: Boolean? = null

    private val _isPhysicalKeyboardConnected = MutableStateFlow(computePhysicalKeyboardConnected())
    override val isPhysicalKeyboardConnected: StateFlow<Boolean> = _isPhysicalKeyboardConnected.asStateFlow()

    init {
        if (autoPollAttachment) {
            emitScope.launch(Dispatchers.IO) {
                while (isActive) {
                    val delayMs = if (currentMachineType().hasDetachablePhysicalKeyboard && isKeyboardOpen()) {
                        ACTIVE_ATTACHMENT_POLL_MS
                    } else {
                        IDLE_ATTACHMENT_POLL_MS
                    }
                    delay(delayMs)
                    refreshPhysicalKeyboardAttachment()
                }
            }
        }
    }

    @Volatile
    private var activeTextInputHandler: ((HardwareKeyEvent) -> Boolean)? = null

    override fun registerTextInputHandler(handler: (HardwareKeyEvent) -> Boolean): () -> Unit {
        activeTextInputHandler = handler
        return {
            if (activeTextInputHandler === handler) {
                activeTextInputHandler = null
            }
        }
    }

    override fun currentMachineType(): MachineType = machineTypeProvider()

    override fun isKeyboardOpen(): Boolean = keyboardShowingProvider()

    private fun computePhysicalKeyboardConnected(): Boolean = when (currentMachineType().physicalKeyboardSupport) {
        PhysicalKeyboardSupport.NONE -> false
        PhysicalKeyboardSupport.BUILT_IN -> true
        PhysicalKeyboardSupport.DETACHABLE -> physicalKeyboardAttachedOverride ?: attachmentDetector.isAttached()
    }

    override fun refreshPhysicalKeyboardAttachment(): Boolean {
        val next = computePhysicalKeyboardConnected()
        val previous = _isPhysicalKeyboardConnected.value
        if (previous != next) {
            _isPhysicalKeyboardConnected.value = next
            logger.i(TAG, "Physical keyboard attachment changed: $previous -> $next (machineType=${currentMachineType()})")
            if (!next) {
                clearModifiers()
            }
        }
        return next
    }

    override fun setPhysicalKeyboardAttachedOverride(attached: Boolean?) {
        physicalKeyboardAttachedOverride = attached
        refreshPhysicalKeyboardAttachment()
    }

    override fun setModifiers(state: KeyboardModifierState) {
        _modifierState.value = state
    }

    override fun toggleFn() {
        val cur = _modifierState.value
        _modifierState.value = cur.copy(fnActive = !cur.fnActive, symActive = if (!cur.fnActive) false else cur.symActive)
    }

    override fun toggleSym() {
        val cur = _modifierState.value
        _modifierState.value = cur.copy(symActive = !cur.symActive, fnActive = if (!cur.symActive) false else cur.fnActive)
    }

    override fun toggleCapsLock() {
        val cur = _modifierState.value
        _modifierState.value = cur.copy(capsLock = !cur.capsLock)
    }

    override fun clearModifiers() {
        _modifierState.value = KeyboardModifierState()
    }

    private fun resolveEvent(event: HardwareKeyEvent): HardwareKeyDispatchResult {
        _lastKeyEvent.value = event
        val token = CardputerKeyBindings.normalizeKeyToken(event.keyToken)

        // Modifier / layer tracking works regardless of whether a keyboard overlay is open.
        // M5Stack's tca8418_keypad_m5stack kernel FSM already implements press-and-hold,
        // single-tap oneshot, and double-tap lock in hardware, emitting KEY_PRESSED when
        // the layer activates and KEY_RELEASED when it deactivates — so mirror event.pressed
        // directly instead of toggling on press alone.
        when (token) {
            "FN" -> {
                val cur = _modifierState.value
                _modifierState.value = cur.copy(
                    fnActive = event.pressed,
                    symActive = if (event.pressed) false else cur.symActive,
                )
                return HardwareKeyDispatchResult(consumed = true)
            }
            "SYM" -> {
                val cur = _modifierState.value
                _modifierState.value = cur.copy(
                    symActive = event.pressed,
                    fnActive = if (event.pressed) false else cur.fnActive,
                )
                return HardwareKeyDispatchResult(consumed = true)
            }
            "CAPS_LOCK" -> {
                if (event.pressed) toggleCapsLock()
                return HardwareKeyDispatchResult(consumed = false)
            }
            "SHIFT" -> {
                _modifierState.value = _modifierState.value.copy(shiftActive = event.pressed)
                return HardwareKeyDispatchResult(consumed = false)
            }
        }

        // When a keyboard overlay is open, never trigger thumb-key navigation bindings.
        // Instead, route directly to any registered physical-keyboard text input pane (#156).
        if (isKeyboardOpen()) {
            val textInputHandler = activeTextInputHandler
            if (textInputHandler != null) {
                val handled = textInputHandler(event)
                return HardwareKeyDispatchResult(consumed = handled, mappedInputEvent = null)
            }
            return HardwareKeyDispatchResult(consumed = false)
        }

        // Thumb-key / navigation mapping is active ONLY on machines with an attached physical
        // keyboard (built-in on CardputerZero, or live-attached Type Cover on Surface RT) AND
        // when no text-entry keyboard overlay is open (#147, #280).
        val machineType = currentMachineType()
        if (!machineType.hasPhysicalKeyboard || !isPhysicalKeyboardConnected.value) {
            return HardwareKeyDispatchResult(consumed = false)
        }

        val mapped = CardputerKeyMapper.mapToInputEvent(event, settingsRepository.bindings.value)
            ?: return HardwareKeyDispatchResult(consumed = false)

        _lastMappedInputEvent.value = mapped
        logger.d(TAG, "Hardware key $token -> $mapped")
        return HardwareKeyDispatchResult(consumed = true, mappedInputEvent = mapped)
    }

    override fun dispatchKeyEvent(event: HardwareKeyEvent): HardwareKeyDispatchResult {
        val result = resolveEvent(event)
        result.mappedInputEvent?.let { mapped ->
            // INPUT_EVENTS_WRITER has extraBufferCapacity=0; always emit via coroutine.
            emitScope.launch { inputEventsWriter.emit(mapped) }
        }
        return result
    }

    override suspend fun dispatchKeyEventSuspend(event: HardwareKeyEvent): HardwareKeyDispatchResult {
        val result = resolveEvent(event)
        result.mappedInputEvent?.let { mapped ->
            inputEventsWriter.emit(mapped)
        }
        return result
    }

    override fun handleAwtKeyEvent(event: KeyEvent, pressed: Boolean): Boolean {
        val normalized = CardputerKeyMapper.fromAwtKeyEvent(event, pressed) ?: return false
        val result = dispatchKeyEvent(normalized)
        if (result.consumed) {
            event.consume()
        }
        return result.consumed
    }
}
