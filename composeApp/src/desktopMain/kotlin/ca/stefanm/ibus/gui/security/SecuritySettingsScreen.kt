package ca.stefanm.ibus.gui.security

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.CheckBoxMenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "SecuritySettingsScreen",
    description = "Configure HMI lock for sensitive screens, car-door unlock, PIN, Lock Now, and invalid PIN attempt log (#70)",
    navigatesTo = [
        ScreenDoc.NavigateTo(PinAttemptHistoryScreen::class, linkDescription = "Invalid PIN Attempts"),
        ScreenDoc.NavigateTo(LockCheckScreen::class, linkDescription = "Unlock HMI / Lock Now"),
    ]
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
@OptIn(ExperimentalCoroutinesApi::class)
class SecuritySettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val hmiLockManager: HmiLockManager,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "SecuritySettingsScreen"

        /** Validates a `(newPin, confirmPin)` pair, returning an error message or `null` if valid. */
        internal fun validateNewPinPair(newPin: String, confirmPin: String): String? {
            PinHasher.validatePinFormat(newPin)?.let { return it }
            if (newPin != confirmPin) {
                return "PIN entries did not match"
            }
            return null
        }

        /**
         * Returns `true` when [SecuritySettingsScreen] should hide configuration controls behind
         * the unlock gate. If the lock is enabled with NO unlock method configured (no PIN and not
         * BMW car-door unlock), keep settings ungated so the user can never be permanently locked
         * out of setting a PIN or disabling the lock.
         */
        internal fun shouldGateSettings(
            lockEnabled: Boolean,
            isLocked: Boolean,
            hasPin: Boolean,
            isBmw: Boolean,
            unlockOnCarUnlock: Boolean,
        ): Boolean {
            val hasUnlockMethod = hasPin || (isBmw && unlockOnCarUnlock)
            return lockEnabled && isLocked && hasUnlockMethod
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = SecuritySettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val lockEnabled by hmiLockManager.lockEnabled.collectAsState()
        val isLocked by hmiLockManager.isLocked.collectAsState()
        val unlockOnCarUnlock by hmiLockManager.unlockOnCarUnlock.collectAsState()
        val hasPin by hmiLockManager.hasPinConfigured.collectAsState()
        val attempts by hmiLockManager.pinAttemptLogStore.attempts.collectAsState()
        val isBmw = remember { hmiLockManager.isBmwPlatform() }

        val hasUnlockMethod = hasPin || (isBmw && unlockOnCarUnlock)
        val gatedByLock = shouldGateSettings(
            lockEnabled = lockEnabled,
            isLocked = isLocked,
            hasPin = hasPin,
            isBmw = isBmw,
            unlockOnCarUnlock = unlockOnCarUnlock,
        )

        val items = buildList<MenuItem> {
            if (gatedByLock) {
                add(
                    TextMenuItem(
                        title = "HMI is locked — unlock to change security settings",
                        isSelectable = false,
                        onClicked = {},
                    )
                )
                add(
                    TextMenuItem(
                        title = "Unlock HMI...",
                        onClicked = {
                            navigationNodeTraverser.navigateToNode(LockCheckScreen::class.java)
                        },
                    )
                )
            } else {
                add(
                    CheckBoxMenuItem(
                        title = "Lock Sensitive Screens",
                        isChecked = lockEnabled,
                        onCheckChanged = { checked ->
                            if (checked && !hasUnlockMethod) {
                                // Require setting a PIN before locking so the user cannot lock
                                // themselves out of SecuritySettingsScreen with no way to unlock.
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.NONE,
                                        "Security",
                                        "Set a PIN first to enable HMI lock",
                                    )
                                )
                                promptSetNewPin(
                                    onPinSaved = {
                                        hmiLockManager.setLockEnabled(true)
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.NONE,
                                                "Security",
                                                "PIN saved and HMI lock enabled",
                                            )
                                        )
                                    }
                                )
                            } else {
                                hmiLockManager.setLockEnabled(checked)
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.NONE,
                                        "Security",
                                        if (checked) "HMI lock enabled (now locked)" else "HMI lock disabled",
                                    )
                                )
                            }
                        },
                    )
                )

                if (isBmw) {
                    add(
                        CheckBoxMenuItem(
                            title = "Unlock on Car Door Unlock",
                            isChecked = unlockOnCarUnlock,
                            onCheckChanged = { checked ->
                                hmiLockManager.setUnlockOnCarUnlock(checked)
                            },
                        )
                    )
                }

                add(
                    TextMenuItem(
                        title = if (hasPin) "Change PIN..." else "Set PIN...",
                        onClicked = {
                            if (hasPin) {
                                promptVerifyCurrentPin(
                                    prompt = "Enter Current PIN",
                                    onVerified = { promptSetNewPin() },
                                )
                            } else {
                                promptSetNewPin()
                            }
                        },
                    )
                )

                if (hasPin) {
                    add(
                        TextMenuItem(
                            title = "Clear PIN...",
                            onClicked = {
                                promptVerifyCurrentPin(
                                    prompt = "Enter Current PIN to Clear",
                                    onVerified = {
                                        hmiLockManager.clearPin()
                                        val disabledLock = lockEnabled && !(isBmw && unlockOnCarUnlock)
                                        if (disabledLock) {
                                            hmiLockManager.setLockEnabled(false)
                                        }
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.NONE,
                                                "Security",
                                                if (disabledLock) "PIN cleared (HMI lock disabled)" else "PIN cleared",
                                            )
                                        )
                                    },
                                )
                            },
                        )
                    )
                }

                add(
                    TextMenuItem(
                        title = "Invalid PIN Attempts (${attempts.size})...",
                        onClicked = {
                            navigationNodeTraverser.navigateToNode(PinAttemptHistoryScreen::class.java)
                        },
                    )
                )

                if (lockEnabled && hasUnlockMethod) {
                    add(
                        TextMenuItem(
                            title = "Lock Now",
                            onClicked = {
                                hmiLockManager.lockNow()
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.NONE,
                                        "HMI Locked",
                                        "Sensitive screens are now locked",
                                    )
                                )
                                navigationNodeTraverser.navigateToNode(LockCheckScreen::class.java)
                            },
                        )
                    )
                }
            }
        }

        val scrollContext = remember(knobListenerServiceMain, logger, navigationNodeTraverser) {
            object : SmoothScroll.SmoothScrollContext {
                override fun knobListenerService() = knobListenerServiceMain
                override fun tag() = TAG
                override fun logger() = logger
                override fun navigationNodeTraverser() = navigationNodeTraverser
            }
        }

        key(lockEnabled, isLocked, unlockOnCarUnlock, hasPin, attempts.size) {
            with(scrollContext) {
                OneColumnSmoothScreen(
                    header = "Security",
                    logTag = TAG,
                    prependGoBackEntry = true,
                    items = items,
                )
            }
        }
    }

    private fun promptVerifyCurrentPin(
        prompt: String,
        onVerified: () -> Unit,
    ) {
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.NUMERIC,
            prefilled = "",
            prompt = prompt,
            onTextEntered = { entered ->
                if (hmiLockManager.verifyPin(entered, attemptSource = TAG)) {
                    onVerified()
                } else {
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.ALERT_TRIANGLE,
                            "Incorrect PIN",
                            "Invalid attempt recorded",
                        )
                    )
                }
            },
        )
    }

    private fun promptSetNewPin(onPinSaved: (() -> Unit)? = null) {
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.NUMERIC,
            prefilled = "",
            prompt = "New PIN (${PinHasher.MIN_PIN_LENGTH}-${PinHasher.MAX_PIN_LENGTH} digits)",
            onTextEntered = { firstEntry ->
                val formatError = PinHasher.validatePinFormat(firstEntry)
                if (formatError != null) {
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.ALERT_TRIANGLE,
                            "Invalid PIN",
                            formatError,
                        )
                    )
                    return@showKeyboard
                }
                modalMenuService.showKeyboard(
                    type = Keyboard.KeyboardType.NUMERIC,
                    prefilled = "",
                    prompt = "Confirm New PIN",
                    onTextEntered = { confirmEntry ->
                        val pairError = validateNewPinPair(firstEntry, confirmEntry)
                        if (pairError != null) {
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.ALERT_TRIANGLE,
                                    "PIN Not Saved",
                                    pairError,
                                )
                            )
                            return@showKeyboard
                        }
                        hmiLockManager.setPin(firstEntry).fold(
                            onSuccess = {
                                if (onPinSaved != null) {
                                    onPinSaved()
                                } else {
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.NONE,
                                            "Security",
                                            "PIN updated",
                                        )
                                    )
                                }
                            },
                            onFailure = { err ->
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.ALERT_TRIANGLE,
                                        "PIN Not Saved",
                                        err.message ?: "Could not save PIN",
                                    )
                                )
                            },
                        )
                    },
                )
            },
        )
    }
}
