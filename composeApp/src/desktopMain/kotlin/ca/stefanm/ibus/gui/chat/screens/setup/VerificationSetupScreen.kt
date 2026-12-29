package ca.stefanm.ibus.gui.chat.screens.setup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenPrompts
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.key
import de.connect2x.trixnity.client.verification
import de.connect2x.trixnity.client.verification.ActiveDeviceVerification
import de.connect2x.trixnity.client.verification.ActiveSasVerificationMethod
import de.connect2x.trixnity.client.verification.ActiveSasVerificationState
import de.connect2x.trixnity.client.verification.ActiveVerificationState
import de.connect2x.trixnity.client.verification.SelfVerificationMethod
import de.connect2x.trixnity.client.verification.VerificationService
import de.connect2x.trixnity.core.model.events.m.key.verification.VerificationMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Official Matrix Client-Server spec SAS emoji names (indices 0..63), used so
 * emoji verification remains readable even on displays without color emoji fonts.
 */
internal val SAS_EMOJI_NAMES: List<String> = listOf(
    "Dog", "Cat", "Lion", "Horse", "Unicorn", "Pig", "Elephant", "Rabbit",
    "Panda", "Rooster", "Penguin", "Turtle", "Fish", "Octopus", "Butterfly", "Flower",
    "Tree", "Cactus", "Mushroom", "Globe", "Moon", "Cloud", "Fire", "Banana",
    "Apple", "Strawberry", "Corn", "Pizza", "Cake", "Heart", "Smiley", "Robot",
    "Hat", "Glasses", "Spanner", "Santa", "Thumbs Up", "Umbrella", "Hourglass", "Clock",
    "Gift", "Light Bulb", "Book", "Pencil", "Paperclip", "Scissors", "Lock", "Key",
    "Hammer", "Telephone", "Flag", "Train", "Bicycle", "Aeroplane", "Rocket", "Trophy",
    "Ball", "Guitar", "Trumpet", "Bell", "Anchor", "Headphones", "Folder", "Pin",
)

internal fun sasEmojiName(index: Int, fallbackGlyph: String? = null): String {
    return SAS_EMOJI_NAMES.getOrNull(index)
        ?: fallbackGlyph?.takeIf { it.isNotBlank() }
        ?: "#$index"
}

internal fun formatSasDecimal(decimal: List<Int>): String =
    decimal.joinToString(" - ")

internal fun formatSasEmojiRows(emojis: List<Pair<Int, String>>): List<String> {
    if (emojis.isEmpty()) return emptyList()
    val numbered = emojis.mapIndexed { idx, (emojiIdx, glyph) ->
        "${idx + 1}.${sasEmojiName(emojiIdx, glyph)}"
    }
    return numbered.chunked(4).map { it.joinToString("  ") }
}

internal fun formatPreconditionReasons(
    reasons: Set<VerificationService.SelfVerificationMethods.PreconditionsNotMet.Reason>
): String {
    if (reasons.isEmpty()) return "initializing"
    return reasons.joinToString(", ") { reason ->
        when (reason) {
            VerificationService.SelfVerificationMethods.PreconditionsNotMet.Reason.SyncNotRunning ->
                "sync not running"
            VerificationService.SelfVerificationMethods.PreconditionsNotMet.Reason.DeviceKeysNotFetchedYet ->
                "fetching device keys"
            VerificationService.SelfVerificationMethods.PreconditionsNotMet.Reason.CrossSigningKeysNotFetchedYet ->
                "fetching cross-signing keys"
            else -> reason.toString()
        }
    }
}

@ScreenDoc(
    screenName = "VerificationSetupScreen",
    description = "Verify this Matrix device with another logged-in session using SAS (emoji/decimal).",
    navigatesTo = []
)
@ScreenDoc.OptionalParameters(
    parameterType = VerificationSetupScreen.VerificationSetupParameters::class,
    reason = "Targets a specific Matrix accountId for device verification; defaults to the primary account",
)
@ScreenDoc.AllowsGoBack
@MatrixChatScreenDocPartition
@AutoDiscover
class VerificationSetupScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val matrixService: MatrixService,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "VerificationSetupScreen"

        fun openForAccount(
            navigationNodeTraverser: NavigationNodeTraverser,
            accountId: MatrixAccountId,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                VerificationSetupScreen::class.java,
                VerificationSetupParameters(accountId = accountId),
            )
        }
    }

    data class VerificationSetupParameters(
        val accountId: MatrixAccountId,
    )

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = VerificationSetupScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val requestedAccountId = (incoming?.requestParameters as? VerificationSetupParameters)?.accountId
        val matrixClient = requestedAccountId?.let { matrixService.getMatrixClient(it) }
            ?: matrixService.getMatrixClient()
        if (matrixClient == null) {
            StatusPrompt(
                header = "Matrix Verification",
                headline = "Not logged in to Matrix.",
                details = listOf("Sign in to a Matrix account first."),
                options = listOf(
                    TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() })
                ),
            )
        } else {
            VerificationContent(matrixClient)
        }
    }

    @Composable
    private fun VerificationContent(matrixClient: MatrixClient) {
        val scope = rememberCoroutineScope()
        val selfMethods by remember(matrixClient) {
            matrixClient.verification.getSelfVerificationMethods()
        }.collectAsState(initial = null)
        val activeVerification by remember(matrixClient) {
            matrixClient.verification.activeDeviceVerification
        }.collectAsState()
        val keyBackupEnabled by remember(matrixClient) {
            matrixClient.key.keyBackupEnabled
        }.collectAsState(initial = null)

        var errorMessage by remember { mutableStateOf<String?>(null) }
        var isStarting by remember { mutableStateOf(false) }

        val crossSignedMethod = (selfMethods as? VerificationService.SelfVerificationMethods.CrossSigningEnabled)
            ?.methods
            ?.filterIsInstance<SelfVerificationMethod.CrossSignedDeviceVerification>()
            ?.firstOrNull()

        val startSasRequest: () -> Unit = {
            val method = crossSignedMethod
            if (method != null && !isStarting) {
                scope.launch {
                    isStarting = true
                    errorMessage = null
                    method.createDeviceVerification()
                        .onFailure { err ->
                            logger.e(TAG, "Failed to start device verification", err)
                            errorMessage = err.message ?: err::class.simpleName ?: "Unknown error"
                        }
                    isStarting = false
                }
            }
        }

        val currentVerification = activeVerification
        if (currentVerification != null) {
            ActiveVerificationView(
                matrixClient = matrixClient,
                verification = currentVerification,
                actionScope = scope,
                canRetry = crossSignedMethod != null && !isStarting,
                onRetry = startSasRequest,
            )
            return
        }

        val details = buildList {
            add("Device: ${matrixClient.deviceId} (${matrixClient.userId.full})")
            when (val methods = selfMethods) {
                null -> add("Checking verification status...")
                VerificationService.SelfVerificationMethods.AlreadyCrossSigned -> {
                    add("Status: Verified (cross-signed)")
                    add("Key backup: ${if (keyBackupEnabled == true) "Active" else "Syncing..."}")
                }
                VerificationService.SelfVerificationMethods.NoCrossSigningEnabled -> {
                    add("Status: Cross-signing not enabled on account.")
                    add("You can still accept a verification request from another device.")
                }
                is VerificationService.SelfVerificationMethods.PreconditionsNotMet -> {
                    add("Waiting: ${formatPreconditionReasons(methods.reasons)}")
                }
                is VerificationService.SelfVerificationMethods.CrossSigningEnabled -> {
                    add("Status: Unverified")
                    if (crossSignedMethod != null) {
                        add("Start SAS below or verify from Element / NeoChat.")
                    } else {
                        add("No other verified device found; start from Element / NeoChat.")
                    }
                }
            }
            if (isStarting) {
                add("Sending verification request...")
            }
            errorMessage?.let { add("Error: $it") }
        }

        val options = buildList {
            if (crossSignedMethod != null && !isStarting) {
                add(
                    TextMenuItem(
                        title = "Verify with another device (SAS)",
                        onClicked = startSasRequest,
                    )
                )
            }
            add(
                TextMenuItem(
                    title = "Go Back",
                    onClicked = { navigationNodeTraverser.goBack() },
                )
            )
        }

        key(selfMethods, isStarting, errorMessage) {
            StatusPrompt(
                header = "Matrix Device Verification",
                headline = if (selfMethods is VerificationService.SelfVerificationMethods.AlreadyCrossSigned) {
                    "Device Verified"
                } else {
                    "Verify This Device"
                },
                details = details,
                options = options,
            )
        }
    }

    @Composable
    private fun ActiveVerificationView(
        matrixClient: MatrixClient,
        verification: ActiveDeviceVerification,
        actionScope: CoroutineScope,
        canRetry: Boolean,
        onRetry: () -> Unit,
    ) {
        val state by verification.state.collectAsState()

        // Drive automatic SAS progression from a collector scoped to the entire
        // verification (NOT inside a `when` branch), so state transitions never
        // cancel in-flight `start()` / `accept()` HTTP requests with
        // LeftCompositionCancellationException.
        LaunchedEffect(verification) {
            verification.state.collect { current ->
                if (current is ActiveVerificationState.Ready && VerificationMethod.Sas in current.methods) {
                    actionScope.launch {
                        runCatching { current.start(VerificationMethod.Sas) }
                            .onFailure { logger.e(TAG, "Failed to auto-start SAS verification", it) }
                    }
                }
            }
        }

        val cancelVerification: () -> Unit = {
            actionScope.launch {
                runCatching { verification.cancel() }
                    .onFailure { logger.w(TAG, "Error cancelling verification: ${it.message}") }
            }
        }

        when (val current = state) {
            is ActiveVerificationState.OwnRequest -> {
                StatusPrompt(
                    header = "Matrix Verification",
                    headline = "Request Sent",
                    details = listOf(
                        "Open Element / NeoChat on a verified device and accept.",
                        "Device: ${matrixClient.deviceId}",
                    ),
                    options = listOf(
                        TextMenuItem("Cancel", onClicked = cancelVerification),
                        TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() }),
                    ),
                )
            }

            is ActiveVerificationState.TheirRequest -> {
                StatusPrompt(
                    header = "Matrix Verification",
                    headline = "Incoming Request",
                    details = listOf(
                        "From: ${verification.theirUserId.full}",
                        "Device: ${verification.theirDeviceId ?: "unknown"}",
                    ),
                    options = listOf(
                        TextMenuItem(
                            "Accept",
                            onClicked = {
                                actionScope.launch {
                                    runCatching { current.ready() }
                                        .onFailure { logger.e(TAG, "Failed to accept verification request", it) }
                                }
                            },
                        ),
                        TextMenuItem("Decline", onClicked = cancelVerification),
                    ),
                )
            }

            is ActiveVerificationState.Ready -> {
                val supportsSas = VerificationMethod.Sas in current.methods
                StatusPrompt(
                    header = "Matrix Verification",
                    headline = if (supportsSas) "Starting SAS..." else "Device Ready",
                    details = if (supportsSas) {
                        listOf("Negotiating emoji / decimal verification with other device...")
                    } else {
                        listOf("Other device does not support SAS verification.")
                    },
                    options = buildList {
                        if (supportsSas) {
                            add(
                                TextMenuItem(
                                    "Start SAS Verification",
                                    onClicked = {
                                        actionScope.launch {
                                            runCatching { current.start(VerificationMethod.Sas) }
                                                .onFailure { logger.e(TAG, "Failed to start SAS", it) }
                                        }
                                    },
                                )
                            )
                        }
                        add(TextMenuItem("Cancel", onClicked = cancelVerification))
                    },
                )
            }

            is ActiveVerificationState.Start -> {
                when (val method = current.method) {
                    is ActiveSasVerificationMethod -> {
                        SasVerificationView(
                            method = method,
                            actionScope = actionScope,
                            onCancel = cancelVerification,
                        )
                    }

                    else -> {
                        StatusPrompt(
                            header = "Matrix Verification",
                            headline = "Unsupported Method",
                            details = listOf("Method ${method::class.simpleName} is not supported."),
                            options = listOf(
                                TextMenuItem("Cancel", onClicked = cancelVerification),
                                TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() }),
                            ),
                        )
                    }
                }
            }

            is ActiveVerificationState.WaitForDone -> {
                StatusPrompt(
                    header = "Matrix Verification",
                    headline = "Finalizing...",
                    details = listOf("Waiting for other device to finish verification."),
                    options = listOf(
                        TextMenuItem("Cancel", onClicked = cancelVerification),
                    ),
                )
            }

            is ActiveVerificationState.Done -> {
                LaunchedEffect(verification) {
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.MESSAGE_CIRCLE,
                            "Matrix Verification",
                            "Device ${matrixClient.deviceId} verified!",
                        )
                    )
                }
                StatusPrompt(
                    header = "Matrix Verification",
                    headline = "Device Verified!",
                    details = listOf(
                        "Device ${matrixClient.deviceId} is now trusted.",
                        "Historical room keys will sync from key backup automatically.",
                    ),
                    options = listOf(
                        TextMenuItem("Done", onClicked = { navigationNodeTraverser.goBack() }),
                    ),
                )
            }

            is ActiveVerificationState.AcceptedByOtherDevice -> {
                StatusPrompt(
                    header = "Matrix Verification",
                    headline = "Accepted Elsewhere",
                    details = listOf("This verification request was accepted by another device."),
                    options = buildList {
                        if (canRetry) {
                            add(TextMenuItem("Try Again", onClicked = onRetry))
                        }
                        add(TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() }))
                    },
                )
            }

            is ActiveVerificationState.Cancel -> {
                StatusPrompt(
                    header = "Matrix Verification",
                    headline = "Cancelled",
                    details = listOf(
                        "Reason: ${current.content.reason}",
                        "Code: ${current.content.code.value}",
                    ),
                    options = buildList {
                        if (canRetry) {
                            add(TextMenuItem("Try Again", onClicked = onRetry))
                        }
                        add(TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() }))
                    },
                )
            }

            is ActiveVerificationState.Undefined -> {
                StatusPrompt(
                    header = "Matrix Verification",
                    headline = "Preparing...",
                    details = listOf("Initializing verification session..."),
                    options = listOf(
                        TextMenuItem("Cancel", onClicked = cancelVerification),
                        TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() }),
                    ),
                )
            }
        }
    }

    @Composable
    private fun SasVerificationView(
        method: ActiveSasVerificationMethod,
        actionScope: CoroutineScope,
        onCancel: () -> Unit,
    ) {
        val sasState by method.state.collectAsState()

        // Run accept() on actionScope scoped to the whole method so transitioning
        // TheirSasStart -> Accept never cancels the in-flight accept HTTP call.
        LaunchedEffect(method) {
            method.state.collect { current ->
                if (current is ActiveSasVerificationState.TheirSasStart) {
                    actionScope.launch {
                        runCatching { current.accept() }
                            .onFailure { logger.e(TAG, "Failed to accept incoming SAS start", it) }
                    }
                }
            }
        }

        when (val current = sasState) {
            is ActiveSasVerificationState.OwnSasStart -> {
                StatusPrompt(
                    header = "SAS Verification",
                    headline = "Starting SAS...",
                    details = listOf("Waiting for other device to accept SAS."),
                    options = listOf(TextMenuItem("Cancel", onClicked = onCancel)),
                )
            }

            is ActiveSasVerificationState.TheirSasStart -> {
                StatusPrompt(
                    header = "SAS Verification",
                    headline = "Accepting SAS...",
                    details = listOf("Exchanging SAS parameters..."),
                    options = listOf(TextMenuItem("Cancel", onClicked = onCancel)),
                )
            }

            is ActiveSasVerificationState.Accept,
            is ActiveSasVerificationState.WaitForKeys -> {
                StatusPrompt(
                    header = "SAS Verification",
                    headline = "Exchanging Keys...",
                    details = listOf("Computing verification emojis and numbers..."),
                    options = listOf(TextMenuItem("Cancel", onClicked = onCancel)),
                )
            }

            is ActiveSasVerificationState.ComparisonByUser -> {
                val decimalLine = "Decimal: ${formatSasDecimal(current.decimal)}"
                val emojiRows = formatSasEmojiRows(current.emojis)
                StatusPrompt(
                    header = "SAS Verification",
                    headline = "Compare Codes",
                    details = listOf(decimalLine) + emojiRows,
                    options = listOf(
                        TextMenuItem(
                            "They Match",
                            onClicked = {
                                actionScope.launch {
                                    runCatching { current.match() }
                                        .onFailure { logger.e(TAG, "Failed to confirm SAS match", it) }
                                }
                            },
                        ),
                        TextMenuItem(
                            "Do NOT Match",
                            onClicked = {
                                actionScope.launch {
                                    runCatching { current.noMatch() }
                                        .onFailure { logger.e(TAG, "Failed to reject SAS mismatch", it) }
                                }
                            },
                        ),
                        TextMenuItem("Cancel", onClicked = onCancel),
                    ),
                )
            }

            is ActiveSasVerificationState.WaitForMacs -> {
                StatusPrompt(
                    header = "SAS Verification",
                    headline = "Confirmed!",
                    details = listOf("Waiting for other device to confirm match..."),
                    options = listOf(TextMenuItem("Cancel", onClicked = onCancel)),
                )
            }
        }
    }

    @Composable
    private fun StatusPrompt(
        header: String,
        headline: String,
        details: List<String>,
        options: List<TextMenuItem>,
    ) {
        val textColor: Color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE
        FullScreenPrompts.OptionPrompt(
            header = header,
            options = options,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text(
                    text = headline,
                    color = textColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                details.forEach { line ->
                    Text(
                        text = line,
                        color = textColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Normal,
                    )
                }
            }
        }
    }
}
