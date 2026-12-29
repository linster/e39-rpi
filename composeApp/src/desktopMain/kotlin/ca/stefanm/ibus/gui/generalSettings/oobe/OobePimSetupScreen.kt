package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.system.FirstBootStatusReader
import ca.stefanm.ibus.lib.system.FirstBootTask
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import ca.stefanm.ibus.lib.system.backends.OnDemandBackendsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobePimSetupScreen",
    description = "Out-of-Box Experience (OOBE) Screen 3: One-time PIM setup with live 1-line progress (#192)",
    navigatesTo = [
        ScreenDoc.NavigateTo(OobeCompleteScreen::class, linkDescription = "Continue / Skip"),
    ]
)
@ScreenDoc.OptionalParameters(
    parameterType = OobeSession::class,
    reason = "Carries active OOBE wizard session state across steps; defaults to a fresh FIRST_BOOT session",
)
@ScreenDoc.AllowsGoBack
@SettingsScreenDocPartition
@OobeScreenDocPartition
@AutoDiscover
class OobePimSetupScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
    private val onDemandBackendsRepository: OnDemandBackendsRepository,
    private val remoteCalendarRepository: RemoteCalendarRepository,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobePimSetupScreen"
        private const val POLL_INTERVAL_MS = 1_000L
        private const val PIM_FIRSTBOOT_TASK_NAME = "e39pim"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobePimSetupScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val hasOnDemandBackends = machineType.hasOnDemandBackends

        val backendStatus by onDemandBackendsRepository.status.collectAsState()
        val calendarStatus by remember { remoteCalendarRepository.status() }.collectAsState(null)
        val scope = rememberCoroutineScope()

        var userStarted by remember { mutableStateOf(false) }
        var startedAtEpoch by remember { mutableLongStateOf(0L) }
        var nowEpoch by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000L) }
        var firstBootTask by remember { mutableStateOf<FirstBootTask?>(null) }
        var errorMessage by remember { mutableStateOf<String?>(null) }

        val firstBootReader = remember { FirstBootStatusReader() }

        LaunchedEffect(Unit) {
            if (hasOnDemandBackends) {
                onDemandBackendsRepository.refresh()
            } else {
                startedAtEpoch = System.currentTimeMillis() / 1_000L
            }
            while (true) {
                nowEpoch = System.currentTimeMillis() / 1_000L
                firstBootTask = withContext(Dispatchers.IO) {
                    firstBootReader.read().firstOrNull { it.name == PIM_FIRSTBOOT_TASK_NAME }
                }
                delay(POLL_INTERVAL_MS)
            }
        }

        val elapsedSeconds = if (startedAtEpoch > 0L) (nowEpoch - startedAtEpoch).coerceAtLeast(0L) else 0L

        val progress = OobeFlow.computePimProgress(
            firstBootTask = firstBootTask,
            backendState = backendStatus.pim,
            calendarStatus = calendarStatus,
            userStarted = userStarted,
            hasOnDemandBackends = hasOnDemandBackends,
            elapsedSeconds = elapsedSeconds,
            nowEpochSeconds = nowEpoch,
            errorMessage = errorMessage,
        )

        fun startPimSetup() {
            errorMessage = null
            userStarted = true
            startedAtEpoch = System.currentTimeMillis() / 1_000L
            scope.launch {
                logger.i(TAG, "User initiated one-time PIM setup from OOBE")
                val res = onDemandBackendsRepository.switchToPim()
                res.exceptionOrNull()?.let { err ->
                    logger.w(TAG, "OOBE PIM startup failed: ${err.message}")
                    errorMessage = err.message ?: err.toString()
                }
            }
        }

        fun goComplete(outcome: OobePimOutcome) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                OobeCompleteScreen::class.java,
                session.copy(pimOutcome = outcome),
            )
        }

        val introLine = when (progress.phase) {
            OobePimPhase.DONE -> "One-time PIM setup finished successfully!"
            OobePimPhase.ALREADY_DONE -> "One-time PIM setup is already complete!"
            OobePimPhase.STARTING -> "Setting up PIM for first use (~7-10 min once). You can wait or continue."
            OobePimPhase.FAILED -> "PIM setup hit an error. You can retry now or skip for later."
            OobePimPhase.READY_TO_START -> "First-time PIM setup unpacks ~1.5 GB and takes about 7-10 min once."
        }

        val items: List<MenuItem> = buildList {
            add(TextMenuItem(title = introLine, isSelectable = false, onClicked = {}))
            add(TextMenuItem(title = progress.line, isSelectable = false, onClicked = {}))
            when (progress.phase) {
                OobePimPhase.READY_TO_START -> {
                    if (hasOnDemandBackends && onDemandBackendsRepository.canControl()) {
                        add(TextMenuItem(title = "Start PIM Setup", onClicked = { startPimSetup() }))
                    }
                    add(TextMenuItem(title = "Skip for now", onClicked = { goComplete(OobePimOutcome.SKIPPED) }))
                    add(TextMenuItem(title = "Back", onClicked = { navigationNodeTraverser.goBack() }))
                }
                OobePimPhase.STARTING -> {
                    add(
                        TextMenuItem(
                            title = "Continue in background",
                            onClicked = { goComplete(OobePimOutcome.RUNNING_IN_BACKGROUND) },
                        )
                    )
                }
                OobePimPhase.DONE -> {
                    // No auto-advance: user explicitly selects Continue.
                    add(TextMenuItem(title = "Continue", onClicked = { goComplete(OobePimOutcome.COMPLETED) }))
                }
                OobePimPhase.ALREADY_DONE -> {
                    add(TextMenuItem(title = "Continue", onClicked = { goComplete(OobePimOutcome.ALREADY_DONE) }))
                    if (hasOnDemandBackends && onDemandBackendsRepository.canControl() &&
                        backendStatus.pim != BackendRunState.RUNNING
                    ) {
                        add(TextMenuItem(title = "Start PIM now", onClicked = { startPimSetup() }))
                    }
                    add(TextMenuItem(title = "Back", onClicked = { navigationNodeTraverser.goBack() }))
                }
                OobePimPhase.FAILED -> {
                    if (hasOnDemandBackends && onDemandBackendsRepository.canControl()) {
                        add(TextMenuItem(title = "Retry PIM Setup", onClicked = { startPimSetup() }))
                    }
                    add(TextMenuItem(title = "Skip for now", onClicked = { goComplete(OobePimOutcome.SKIPPED) }))
                    add(TextMenuItem(title = "Back", onClicked = { navigationNodeTraverser.goBack() }))
                }
            }
        }

        // Only rebuild SmoothScroll when the button list shape (phase) changes so the
        // live 1-line progress text updates smoothly in place without resetting focus.
        key(progress.phase, items.size) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "One-Time PIM Setup",
                prependGoBackEntry = false,
                items = items,
            )
        }
    }
}
