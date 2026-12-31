package ca.stefanm.ibus.gui.security

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.docs.SENSITIVE_SCREEN_PARTITION
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.lib.logging.Logger
import com.uchuhimo.konf.Config
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * Request parameters passed to the lock-check screen when [HmiLockManager] redirects
 * a blocked navigation into a `@SensitiveScreenDocPartition` screen (#70).
 */
data class PendingLockedNavigation(
    val targetNodeClass: Class<out NavigationNode<*>>,
    val parameters: Any? = null,
)

/**
 * Coordinates HMI lock state, PIN verification, failed-attempt logging, and sensitive-screen
 * gating/eviction (#70).
 *
 * [isLocked] is held strictly in memory and always starts `true` whenever
 * [E39Config.SecurityConfig.lockEnabled] is `true` (and not bypassed via `skipLockCheck`),
 * so an unclean Pi power loss while unlocked can never bypass the lock on the next key cycle.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ApplicationScope
class HmiLockManager internal constructor(
    private val config: Config,
    val pinAttemptLogStore: PinAttemptLogStore,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val logger: Logger,
) {
    @Inject
    constructor(
        configurationStorage: ConfigurationStorage,
        pinAttemptLogStore: PinAttemptLogStore,
        navigationNodeTraverser: NavigationNodeTraverser,
        modalMenuService: ModalMenuService,
        logger: Logger,
    ) : this(
        config = configurationStorage.config,
        pinAttemptLogStore = pinAttemptLogStore,
        navigationNodeTraverser = navigationNodeTraverser,
        modalMenuService = modalMenuService,
        logger = logger,
    )

    companion object {
        private const val TAG = "HmiLockManager"
    }

    private val _lockEnabled = MutableStateFlow(config[E39Config.SecurityConfig.lockEnabled])
    val lockEnabled: StateFlow<Boolean> = _lockEnabled.asStateFlow()

    private val _unlockOnCarUnlock = MutableStateFlow(config[E39Config.SecurityConfig.unlockOnCarUnlock])
    val unlockOnCarUnlock: StateFlow<Boolean> = _unlockOnCarUnlock.asStateFlow()

    private val _hasPinConfigured = MutableStateFlow(readHasPin())
    val hasPinConfigured: StateFlow<Boolean> = _hasPinConfigured.asStateFlow()

    // In-memory only: boots locked whenever lockEnabled is true (and not skipped for UI tests).
    private val _isLocked = MutableStateFlow(
        config[E39Config.SecurityConfig.lockEnabled] && !config[E39Config.SecurityConfig.skipLockCheck]
    )
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    fun isSkipLockCheckEnabled(): Boolean = config[E39Config.SecurityConfig.skipLockCheck]

    internal fun setSkipLockCheck(skip: Boolean) {
        config[E39Config.SecurityConfig.skipLockCheck] = skip
        if (skip) {
            _isLocked.value = false
        } else if (_lockEnabled.value) {
            _isLocked.value = true
        }
    }

    internal fun resetForTest(skipLockCheck: Boolean = true) {
        config[E39Config.SecurityConfig.skipLockCheck] = skipLockCheck
        config[E39Config.SecurityConfig.lockEnabled] = false
        config[E39Config.SecurityConfig.unlockOnCarUnlock] = false
        _lockEnabled.value = false
        _unlockOnCarUnlock.value = false
        _isLocked.value = false
        clearPin()
        pinAttemptLogStore.clear()
    }

    fun machineType(): MachineType = config[E39Config.CarPlatformConfigSpec._machineType]

    fun isBmwPlatform(): Boolean = machineType() == MachineType.E39

    /**
     * True when at least one unlock mechanism is configured: either a PIN is set,
     * or BMW central-locking door unlock is enabled on an E39.
     */
    fun hasUnlockMethod(): Boolean =
        _hasPinConfigured.value || (isBmwPlatform() && _unlockOnCarUnlock.value)

    /** True when `EmptyMenu` should redirect to `LockCheckScreen` on launch. */
    fun requiresBootLockCheck(): Boolean =
        _lockEnabled.value && !isSkipLockCheckEnabled() && _isLocked.value

    /** True when navigating into `@SensitiveScreenDocPartition` should be blocked/redirected. */
    fun shouldGateSensitiveScreens(): Boolean =
        _lockEnabled.value && !isSkipLockCheckEnabled() && _isLocked.value

    /**
     * Installs a [Navigator.NavigationGate] that redirects sensitive-screen navigations to
     * [lockScreenClass] with [PendingLockedNavigation] whenever [shouldGateSensitiveScreens] is true.
     */
    fun attachNavigationGate(lockScreenClass: Class<out NavigationNode<*>>) {
        navigationNodeTraverser.setNavigationGate { targetNode, parameters, targetPartitions ->
            if (!shouldGateSensitiveScreens() || SENSITIVE_SCREEN_PARTITION !in targetPartitions) {
                return@setNavigationGate Navigator.NavigationDecision.Allow
            }
            val lockNode = navigationNodeTraverser.resolveNode(lockScreenClass)
            if (lockNode == null) {
                logger.e(TAG, "LockCheckScreen ${lockScreenClass.simpleName} is not registered in Navigator")
                return@setNavigationGate Navigator.NavigationDecision.Allow
            }
            if (targetNode.thisClass == lockScreenClass) {
                return@setNavigationGate Navigator.NavigationDecision.Allow
            }
            Navigator.NavigationDecision.Redirect(
                targetNode = lockNode,
                parameters = PendingLockedNavigation(
                    targetNodeClass = targetNode.thisClass,
                    parameters = parameters,
                ),
            )
        }
    }

    fun setLockEnabled(enabled: Boolean) {
        config[E39Config.SecurityConfig.lockEnabled] = enabled
        _lockEnabled.value = enabled
        if (enabled && !isSkipLockCheckEnabled()) {
            lockNow()
        } else {
            _isLocked.value = false
        }
    }

    fun setUnlockOnCarUnlock(enabled: Boolean) {
        config[E39Config.SecurityConfig.unlockOnCarUnlock] = enabled
        _unlockOnCarUnlock.value = enabled
    }

    fun setPin(newPin: String): Result<Unit> {
        val error = PinHasher.validatePinFormat(newPin)
        if (error != null) {
            return Result.failure(IllegalArgumentException(error))
        }
        val hashed = PinHasher.hash(newPin)
        config[E39Config.SecurityConfig.pinSalt] = hashed.saltBase64
        config[E39Config.SecurityConfig.pinHash] = hashed.hashBase64
        _hasPinConfigured.value = true
        return Result.success(Unit)
    }

    fun clearPin() {
        config[E39Config.SecurityConfig.pinSalt] = ""
        config[E39Config.SecurityConfig.pinHash] = ""
        _hasPinConfigured.value = false
    }

    /**
     * Checks [candidatePin] against the stored hash. Records an [InvalidPinAttempt] on mismatch.
     */
    fun verifyPin(
        candidatePin: String,
        attemptSource: String,
        timestampEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val salt = config[E39Config.SecurityConfig.pinSalt]
        val hash = config[E39Config.SecurityConfig.pinHash]
        val ok = PinHasher.verify(candidatePin, salt, hash)
        if (!ok) {
            logger.w(TAG, "Invalid PIN attempt from $attemptSource")
            pinAttemptLogStore.recordAttempt(attemptSource, timestampEpochMs)
        }
        return ok
    }

    /**
     * Attempts to unlock the HMI using [candidatePin]. Records failed attempts in [pinAttemptLogStore].
     */
    fun unlockWithPin(
        candidatePin: String,
        attemptSource: String = "LockCheckScreen",
        timestampEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!verifyPin(candidatePin, attemptSource, timestampEpochMs)) {
            return false
        }
        _isLocked.value = false
        logger.i(TAG, "HMI unlocked via PIN ($attemptSource)")
        return true
    }

    /**
     * Unlocks the HMI when the BMW General Module reports a door unlock (if configured).
     * Returns `true` if the HMI transitioned from locked to unlocked.
     */
    fun unlockFromCarDoor(): Boolean {
        if (!_lockEnabled.value || !_unlockOnCarUnlock.value || !_isLocked.value) {
            return false
        }
        _isLocked.value = false
        logger.i(TAG, "HMI unlocked via car central locking")
        return true
    }

    /**
     * Immediately locks the HMI, closes any open modal menus or side panes, and evicts all
     * `@SensitiveScreenDocPartition` screens from the navigator back stack.
     */
    fun lockNow() {
        if (!_lockEnabled.value) return
        _isLocked.value = true
        modalMenuService.closeModalMenu()
        modalMenuService.closeSidePaneOverlay(clearDarkening = true)
        navigationNodeTraverser.evictPartition(SENSITIVE_SCREEN_PARTITION)
        logger.i(TAG, "HMI locked")
    }

    private fun readHasPin(): Boolean =
        config[E39Config.SecurityConfig.pinSalt].isNotBlank() &&
            config[E39Config.SecurityConfig.pinHash].isNotBlank()
}
