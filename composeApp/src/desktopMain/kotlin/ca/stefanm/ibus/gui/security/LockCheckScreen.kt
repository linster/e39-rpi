package ca.stefanm.ibus.gui.security

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.MainMenusScreenDocPartition
import ca.stefanm.ibus.gui.menu.BMWMainMenu
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "LockCheckScreen",
    description = "Unlock gate shown on boot (from EmptyMenu) or when entering a @SensitiveScreenDocPartition screen while locked (#70)",
    navigatesTo = [
        ScreenDoc.NavigateTo(BMWMainMenu::class, linkDescription = "Continue to Main Menu (unlocked or locked)"),
    ]
)
@ScreenDoc.AllowsGoBack
@MainMenusScreenDocPartition
@AutoDiscover
@OptIn(ExperimentalCoroutinesApi::class)
class LockCheckScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val hmiLockManager: HmiLockManager,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "LockCheckScreen"

        /**
         * Completes navigation once [HmiLockManager.isLocked] becomes `false`.
         *
         * - When redirected from a blocked sensitive screen ([pending] != null): pops
         *   `LockCheckScreen` so pressing Go Back from the destination returns to the caller,
         *   then navigates to `pending.targetNodeClass` with its original parameters.
         * - When launched at startup ([pending] == null): navigates to [BMWMainMenu].
         */
        internal fun completeUnlockNavigation(
            navigationNodeTraverser: NavigationNodeTraverser,
            pending: PendingLockedNavigation?,
            defaultHome: Class<out NavigationNode<*>> = BMWMainMenu::class.java,
        ) {
            if (pending != null) {
                navigationNodeTraverser.goBack()
                val params = pending.parameters
                if (params != null) {
                    navigationNodeTraverser.navigateToNodeWithParameters(pending.targetNodeClass, params)
                } else {
                    navigationNodeTraverser.navigateToNode(pending.targetNodeClass)
                }
            } else {
                navigationNodeTraverser.navigateToNode(defaultHome)
            }
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = LockCheckScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val pending = incoming?.requestParameters as? PendingLockedNavigation
        val isLocked by hmiLockManager.isLocked.collectAsState()
        val hasPin by hmiLockManager.hasPinConfigured.collectAsState()
        val isBmw = remember { hmiLockManager.isBmwPlatform() }
        var lastError by remember(pending) { mutableStateOf<String?>(null) }

        LaunchedEffect(isLocked) {
            if (!isLocked) {
                completeUnlockNavigation(navigationNodeTraverser, pending)
            }
        }

        val statusLine = when {
            isBmw && hasPin -> "Unlock car doors or enter PIN to view personal data"
            isBmw -> "Unlock car doors to unlock personal data"
            hasPin -> "Enter PIN to unlock personal data"
            else -> "No PIN configured (set one in Settings -> Security)"
        }

        val items = buildList<MenuItem> {
            add(TextMenuItem(title = statusLine, isSelectable = false, onClicked = {}))
            lastError?.let { err ->
                add(TextMenuItem(title = err, isSelectable = false, onClicked = {}))
            }
            if (hasPin) {
                add(
                    TextMenuItem(
                        title = "Enter PIN...",
                        onClicked = {
                            modalMenuService.showKeyboard(
                                type = Keyboard.KeyboardType.NUMERIC,
                                prefilled = "",
                                prompt = "Enter PIN",
                                onTextEntered = { entered ->
                                    val unlocked = hmiLockManager.unlockWithPin(entered, attemptSource = TAG)
                                    if (unlocked) {
                                        lastError = null
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.NONE,
                                                "HMI Unlocked",
                                                "Personal data is now accessible",
                                            )
                                        )
                                    } else {
                                        lastError = "Incorrect PIN (attempt logged)"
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
                        },
                    )
                )
            }
            if (pending != null) {
                add(
                    TextMenuItem(
                        title = "Go Back",
                        onClicked = { navigationNodeTraverser.goBack() },
                    )
                )
            } else {
                add(
                    TextMenuItem(
                        title = "Continue Locked",
                        onClicked = { navigationNodeTraverser.navigateToNode(BMWMainMenu::class.java) },
                    )
                )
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

        key(hasPin, lastError, pending) {
            with(scrollContext) {
                OneColumnSmoothScreen(
                    header = "HMI Locked",
                    logTag = TAG,
                    prependGoBackEntry = false,
                    items = items,
                )
            }
        }
    }
}
