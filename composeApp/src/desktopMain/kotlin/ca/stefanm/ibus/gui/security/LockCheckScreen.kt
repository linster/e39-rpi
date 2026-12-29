package ca.stefanm.ibus.gui.security

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.resources.Res
import ca.stefanm.ibus.resources.snoot_lock_denied
import ca.stefanm.ibus.resources.snoot_lock_locked
import ca.stefanm.ibus.resources.snoot_lock_nopin
import ca.stefanm.ibus.resources.snoot_lock_unlocked
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "LockCheckScreen",
    description = "Unlock gate shown on boot (from EmptyMenu) or when entering a @SensitiveScreenDocPartition screen while locked (#70)",
    navigatesTo = [
        ScreenDoc.NavigateTo(BMWMainMenu::class, linkDescription = "Continue to Main Menu (unlocked or locked)"),
    ]
)
@ScreenDoc.OptionalParameters(
    parameterType = PendingLockedNavigation::class,
    reason = "Resumes a gated navigation target after PIN unlock; opens standalone HMI unlock prompt when omitted",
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

    internal enum class LockArtState(
        val drawable: DrawableResource,
        val contentDescription: String,
    ) {
        LOCKED(Res.drawable.snoot_lock_locked, "Snoot guarding locked padlock"),
        DENIED(Res.drawable.snoot_lock_denied, "Stern Snoot with denied padlock"),
        UNLOCKED(Res.drawable.snoot_lock_unlocked, "Happy Snoot with unlocked padlock and key"),
        NO_PIN(Res.drawable.snoot_lock_nopin, "Confused Snoot with unconfigured padlock"),
    }

    companion object {
        const val TAG = "LockCheckScreen"
        internal const val UNLOCK_CELEBRATION_MS = 650L

        internal fun resolveLockArt(
            isLocked: Boolean = true,
            hasError: Boolean,
            hasPin: Boolean,
            isBmw: Boolean,
        ): LockArtState = when {
            !isLocked -> LockArtState.UNLOCKED
            hasError -> LockArtState.DENIED
            !hasPin && !isBmw -> LockArtState.NO_PIN
            else -> LockArtState.LOCKED
        }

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
        val wasLockedOnEntry = remember(pending) { hmiLockManager.isLocked.value }
        var lastError by remember(pending) { mutableStateOf<String?>(null) }

        // If already unlocked on entry, navigate immediately with no flash screen.
        // If unlocked from this screen (PIN or door unlock), briefly show the happy unlocked Snoot first.
        LaunchedEffect(isLocked) {
            if (!isLocked) {
                if (wasLockedOnEntry) {
                    delay(UNLOCK_CELEBRATION_MS)
                }
                completeUnlockNavigation(navigationNodeTraverser, pending)
            }
        }

        val statusLine = when {
            !isLocked -> "Unlocked!"
            isBmw && hasPin -> "Unlock car doors or enter PIN"
            isBmw -> "Unlock car doors to unlock personal data"
            hasPin -> "Enter PIN to unlock personal data"
            else -> "No PIN configured (Settings -> Security)"
        }

        val artState = resolveLockArt(
            isLocked = isLocked,
            hasError = lastError != null,
            hasPin = hasPin,
            isBmw = isBmw,
        )

        val actionItems = buildList<MenuItem> {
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

        val theme = ThemeWrapper.ThemeHandle.current
        Column(
            modifier = Modifier
                .background(theme.colors.menuBackground)
                .fillMaxSize(),
        ) {
            BmwSingleLineHeader(if (isLocked) "HMI Locked" else "HMI Unlocked")
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.36f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(artState.drawable),
                        contentDescription = artState.contentDescription,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize(0.92f)
                            .aspectRatio(1f),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.64f)
                        .fillMaxHeight()
                        .padding(start = 6.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = statusLine,
                        color = theme.colors.TEXT_WHITE,
                        fontSize = theme.smallItem.fontSize,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    lastError?.let { err ->
                        Text(
                            text = err,
                            color = theme.colors.selectedColor,
                            fontSize = theme.smallItem.fontSize,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    if (isLocked) {
                        key(hasPin, pending) {
                            SmoothScroll.SmoothScroll(
                                modifier = Modifier.fillMaxWidth(),
                                knobListenerService = knobListenerServiceMain,
                                tag = TAG,
                                logger = logger,
                                prependGoBackEntry = false,
                                navigationNodeTraverser = navigationNodeTraverser,
                                items = actionItems.map { it.toDynamicLambda() },
                            )
                        }
                    } else {
                        Text(
                            text = "Personal data is now accessible",
                            color = theme.colors.TEXT_WHITE,
                            fontSize = theme.smallItem.fontSize,
                            fontWeight = FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}
