package ca.stefanm.ibus.gui.security

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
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
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "PinAttemptHistoryScreen",
    description = "Lists timestamps and sources of invalid PIN entry attempts, with confirmation-gated clear (#70)",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@SettingsScreenDocPartition
@AutoDiscover
@OptIn(ExperimentalCoroutinesApi::class)
class PinAttemptHistoryScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val hmiLockManager: HmiLockManager,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "PinAttemptHistoryScreen"
        private val TIMESTAMP_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        internal fun formatAttemptRow(
            attempt: InvalidPinAttempt,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): String {
            val formatted = Instant.ofEpochMilli(attempt.timestampEpochMs)
                .atZone(zoneId)
                .format(TIMESTAMP_FORMATTER)
            return "$formatted — ${attempt.source}"
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = PinAttemptHistoryScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val attempts by hmiLockManager.pinAttemptLogStore.attempts.collectAsState()
        val isLocked by hmiLockManager.isLocked.collectAsState()
        val lockEnabled by hmiLockManager.lockEnabled.collectAsState()
        val canClear = attempts.isNotEmpty() && !(lockEnabled && isLocked)

        val items = buildList<MenuItem> {
            if (canClear) {
                add(
                    TextMenuItem(
                        title = "Clear Attempt Log...",
                        onClicked = { openClearConfirmPane(attempts.size) },
                    )
                )
            }
            if (attempts.isEmpty()) {
                add(
                    TextMenuItem(
                        title = "No invalid PIN attempts recorded",
                        isSelectable = false,
                        onClicked = {},
                    )
                )
            } else {
                attempts.forEach { attempt ->
                    add(
                        TextMenuItem(
                            title = formatAttemptRow(attempt),
                            isSelectable = false,
                            onClicked = {},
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

        key(attempts, canClear) {
            with(scrollContext) {
                OneColumnSmoothScreen(
                    header = "Invalid PIN Attempts",
                    logTag = TAG,
                    prependGoBackEntry = true,
                    items = items,
                )
            }
        }
    }

    private fun openClearConfirmPane(count: Int) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            // Cancel MUST be first so default knob focus never accidentally clears the log.
            SidePanelMenu.SidePanelMenu(
                title = "Clear Attempt Log?",
                text = {
                    SidePanelMenu.InfoLabel(
                        "Remove $count recorded invalid PIN attempt(s)?",
                        FontWeight.Medium,
                    )
                },
                buttons = listOf(
                    TextMenuItem(
                        title = "Cancel",
                        onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                    ),
                    TextMenuItem(
                        title = "Clear Log",
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            hmiLockManager.pinAttemptLogStore.clear()
                            notificationHub.postNotificationBackground(
                                Notification(
                                    Notification.NotificationImage.NONE,
                                    "Security",
                                    "Invalid PIN attempt log cleared",
                                )
                            )
                        },
                    ),
                ),
            )
        }
    }
}
