package ca.stefanm.ibus.gui.apps.videoPlayer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.CollisionPolicy
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.PlayabilityAdvice
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.PreflightResult
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.TranscodeEvent
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.TranscodeProgress
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.TranscodeRequest
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoPlayabilityAdvisor
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbe
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbeOutcome
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbeResult
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscodeFormatting
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscodePaths
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscodePreset
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscoder
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenBlankInhibitor
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Standalone knob-driven HMI screen for shrinking a large/high-bitrate video to an adjacent
 * device-friendly MP4 copy (`movie.mp4` -> `movie.small.mp4`) (#198 Phase 1).
 *
 * Intentionally decoupled from `ActionRouter` so callers can launch it directly via
 * [VideoTranscodeScreen.openForFile].
 */
@ScreenDoc(
    screenName = "VideoTranscodeScreen",
    description = "Shrinks a large/high-bitrate video to an adjacent smaller MP4 copy for smooth USB playback (#198)",
    navigatesTo = [
        ScreenDoc.NavigateTo(VideoPlayerScreen::class, linkDescription = "Play Shrunk Video"),
    ]
)
@ScreenDoc.RequiresParameters(
    parameterType = VideoTranscodeScreen.VideoTranscodeScreenParams::class,
    reason = "Needs the source video File to transcode/shrink for the HMI",
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class VideoTranscodeScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
    private val screenTimeoutController: ScreenTimeoutController,
    private val videoProbe: VideoProbe,
    private val videoTranscoder: VideoTranscoder,
    private val logger: Logger,
) : NavigationNode<VideoTranscodeScreen.VideoTranscodeScreenResult> {

    companion object {
        const val TAG = "VideoTranscodeScreen"

        fun openForFile(
            navigationNodeTraverser: NavigationNodeTraverser,
            params: VideoTranscodeScreenParams,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                VideoTranscodeScreen::class.java,
                params,
            )
        }
    }

    data class VideoTranscodeScreenParams(
        val sourceFile: File,
        val playOnComplete: Boolean = false,
        val initialPreset: VideoTranscodePreset? = null,
        val collisionPolicy: CollisionPolicy = CollisionPolicy.FIND_UNIQUE,
    )

    sealed interface VideoTranscodeScreenResult {
        data class Completed(val outputFile: File) : VideoTranscodeScreenResult
        data object Cancelled : VideoTranscodeScreenResult
        data class Failed(val message: String) : VideoTranscodeScreenResult
    }

    private enum class PhaseKey {
        MISSING_PARAMS,
        PROBING,
        READY,
        RUNNING,
        COMPLETED,
        CANCELLED,
        FAILED,
    }

    private sealed interface UiPhase {
        val key: PhaseKey

        data object Probing : UiPhase {
            override val key = PhaseKey.PROBING
        }

        data class Ready(
            val probe: VideoProbeResult?,
            val probeWarning: String?,
            val advice: PlayabilityAdvice?,
            val preflight: PreflightResult,
            val defaultTargetAlreadyExists: Boolean,
        ) : UiPhase {
            override val key = PhaseKey.READY
        }

        data class Running(
            val outputFile: File,
            val progress: TranscodeProgress?,
        ) : UiPhase {
            override val key = PhaseKey.RUNNING
        }

        data class Completed(
            val outputFile: File,
            val outputSizeBytes: Long,
            val elapsedMs: Long,
        ) : UiPhase {
            override val key = PhaseKey.COMPLETED
        }

        data object Cancelled : UiPhase {
            override val key = PhaseKey.CANCELLED
        }

        data class Failed(val message: String) : UiPhase {
            override val key = PhaseKey.FAILED
        }
    }

    override val thisClass: Class<out NavigationNode<VideoTranscodeScreenResult>>
        get() = VideoTranscodeScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = contents@{ incoming ->
        val params = incoming?.requestParameters as? VideoTranscodeScreenParams
        if (params == null) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Shrink Video",
                prependGoBackEntry = false,
                items = listOf(
                    TextMenuItem(
                        title = "No video file specified.",
                        isSelectable = false,
                        onClicked = {},
                    ),
                    TextMenuItem(
                        title = "Go Back",
                        onClicked = {
                            navigationNodeTraverser.setResultAndGoBack(
                                this,
                                VideoTranscodeScreenResult.Failed("No video file specified"),
                            )
                        },
                    ),
                ),
            )
            return@contents
        }

        val sourceFile = params.sourceFile
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val preferCompactDisplay = machineType == MachineType.CARDPUTER_ZERO

        val scope = rememberCoroutineScope()
        var selectedPreset by remember(sourceFile) {
            mutableStateOf(
                params.initialPreset ?: if (preferCompactDisplay) {
                    VideoTranscodePreset.COMPACT_360P
                } else {
                    VideoTranscodePreset.STANDARD_480P
                }
            )
        }
        var collisionPolicy by remember(sourceFile) { mutableStateOf(params.collisionPolicy) }
        var phase by remember(sourceFile) { mutableStateOf<UiPhase>(UiPhase.Probing) }
        var probeResult by remember(sourceFile) { mutableStateOf<VideoProbeResult?>(null) }
        var probeWarning by remember(sourceFile) { mutableStateOf<String?>(null) }
        var advice by remember(sourceFile) { mutableStateOf<PlayabilityAdvice?>(null) }
        var transcodeJob by remember(sourceFile) { mutableStateOf<Job?>(null) }
        var autoPlayedOnComplete by remember(sourceFile) { mutableStateOf(false) }

        suspend fun refreshPreflight(
            currentProbe: VideoProbeResult?,
            currentWarning: String?,
            currentAdvice: PlayabilityAdvice?,
            preset: VideoTranscodePreset,
            policy: CollisionPolicy,
        ): UiPhase.Ready = withContext(Dispatchers.IO) {
            val defaultTarget = VideoTranscodePaths.defaultAdjacentOutputFile(sourceFile)
            val preflight = videoTranscoder.preflight(
                TranscodeRequest(
                    sourceFile = sourceFile,
                    preset = preset,
                    collisionPolicy = policy,
                    sourceDurationMs = currentProbe?.durationMs,
                )
            )
            UiPhase.Ready(
                probe = currentProbe,
                probeWarning = currentWarning,
                advice = currentAdvice,
                preflight = preflight,
                defaultTargetAlreadyExists = defaultTarget.exists(),
            )
        }

        // Initial probe + preflight on screen entry.
        LaunchedEffect(sourceFile) {
            phase = UiPhase.Probing
            val outcome = videoProbe.probe(sourceFile)
            val parsedProbe = (outcome as? VideoProbeOutcome.Success)?.result
            val parsedWarning = when (outcome) {
                is VideoProbeOutcome.Success -> null
                is VideoProbeOutcome.BinaryMissing -> outcome.message
                is VideoProbeOutcome.UnreadableFile -> outcome.message
                is VideoProbeOutcome.ProbeFailed -> outcome.message
            }
            val parsedAdvice = parsedProbe?.let {
                VideoPlayabilityAdvisor.advise(
                    probe = it,
                    preferCompactDisplay = preferCompactDisplay,
                )
            }
            if (params.initialPreset == null && parsedAdvice != null) {
                selectedPreset = parsedAdvice.suggestedPreset
            }
            probeResult = parsedProbe
            probeWarning = parsedWarning
            advice = parsedAdvice
            phase = refreshPreflight(
                currentProbe = parsedProbe,
                currentWarning = parsedWarning,
                currentAdvice = parsedAdvice,
                preset = selectedPreset,
                policy = collisionPolicy,
            )
        }

        // Keep screen awake only while actively transcoding.
        DisposableEffect(phase is UiPhase.Running) {
            val inhibit = if (phase is UiPhase.Running) {
                screenTimeoutController.acquireInhibit(ScreenBlankInhibitor.VideoTranscode)
            } else {
                null
            }
            onDispose { inhibit?.close() }
        }

        // Always terminate ffmpeg and clean up `.part` if the user leaves the screen.
        DisposableEffect(sourceFile) {
            onDispose {
                transcodeJob?.cancel()
                transcodeJob = null
            }
        }

        // Optional playOnComplete auto-launch once transcoding finishes cleanly.
        val completedPhase = phase as? UiPhase.Completed
        LaunchedEffect(completedPhase, params.playOnComplete) {
            if (completedPhase != null && params.playOnComplete && !autoPlayedOnComplete) {
                autoPlayedOnComplete = true
                VideoPlayerScreen.openWithFile(
                    navigationNodeTraverser,
                    VideoPlayerScreen.VideoPlayerScreenParams(
                        file = completedPhase.outputFile,
                        callOnPlaybackEnd = { navigationNodeTraverser.goBack() },
                    ),
                )
            }
        }

        fun startTranscode(readyPreflight: PreflightResult.Ready) {
            transcodeJob?.cancel()
            phase = UiPhase.Running(
                outputFile = readyPreflight.outputFile,
                progress = null,
            )
            val request = TranscodeRequest(
                sourceFile = sourceFile,
                preset = selectedPreset,
                collisionPolicy = collisionPolicy,
                sourceDurationMs = probeResult?.durationMs,
            )
            transcodeJob = scope.launch {
                try {
                    videoTranscoder.transcode(request).collect { event ->
                        when (event) {
                            is TranscodeEvent.Progress -> {
                                phase = UiPhase.Running(
                                    outputFile = readyPreflight.outputFile,
                                    progress = event.progress,
                                )
                            }
                            is TranscodeEvent.Completed -> {
                                phase = UiPhase.Completed(
                                    outputFile = event.outputFile,
                                    outputSizeBytes = event.outputSizeBytes,
                                    elapsedMs = event.elapsedMs,
                                )
                            }
                            is TranscodeEvent.Failed -> {
                                phase = UiPhase.Failed(event.message)
                            }
                        }
                    }
                } catch (_: CancellationException) {
                    phase = UiPhase.Cancelled
                } finally {
                    transcodeJob = null
                }
            }
        }

        fun reloadReady(nextPreset: VideoTranscodePreset = selectedPreset, nextPolicy: CollisionPolicy = collisionPolicy) {
            selectedPreset = nextPreset
            collisionPolicy = nextPolicy
            scope.launch {
                phase = refreshPreflight(
                    currentProbe = probeResult,
                    currentWarning = probeWarning,
                    currentAdvice = advice,
                    preset = nextPreset,
                    policy = nextPolicy,
                )
            }
        }

        val items: List<MenuItem> = buildList {
            when (val current = phase) {
                UiPhase.Probing -> {
                    add(TextMenuItem(title = "Analyzing: ${sourceFile.name}", isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@VideoTranscodeScreen,
                                    VideoTranscodeScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Ready -> {
                    add(TextMenuItem(title = "File: ${sourceFile.name}", isSelectable = false, onClicked = {}))
                    val sourceLine = if (current.probe != null) {
                        "Source: ${VideoTranscodeFormatting.formatSourceSummary(current.probe)}"
                    } else {
                        val sizePart = if (sourceFile.exists()) VideoTranscodeFormatting.formatBytes(sourceFile.length()) else "unknown size"
                        "Source: $sizePart (${current.probeWarning ?: "probe unavailable"})"
                    }
                    add(TextMenuItem(title = sourceLine, isSelectable = false, onClicked = {}))
                    current.advice?.let {
                        add(TextMenuItem(title = it.summaryLine, isSelectable = false, onClicked = {}))
                    }

                    val targetName = when (val pf = current.preflight) {
                        is PreflightResult.Ready -> pf.outputFile.name
                        is PreflightResult.Failed.OutputAlreadyExists -> pf.outputFile.name
                        else -> VideoTranscodePaths.resolveOutputFile(sourceFile, collisionPolicy).name
                    }
                    add(TextMenuItem(title = "Output: $targetName", isSelectable = false, onClicked = {}))

                    if (current.preflight is PreflightResult.Failed) {
                        add(
                            TextMenuItem(
                                title = "Error: ${current.preflight.message}",
                                isSelectable = false,
                                onClicked = {},
                            )
                        )
                    }

                    add(
                        TextMenuItem(
                            title = "Preset: ${selectedPreset.displayName}",
                            onClicked = { reloadReady(nextPreset = selectedPreset.next()) },
                        )
                    )

                    if (current.defaultTargetAlreadyExists) {
                        val policyLabel = when (collisionPolicy) {
                            CollisionPolicy.OVERWRITE -> "Existing copy: Overwrite"
                            CollisionPolicy.FIND_UNIQUE,
                            CollisionPolicy.FAIL_IF_EXISTS -> "Existing copy: Keep both"
                        }
                        add(
                            TextMenuItem(
                                title = policyLabel,
                                onClicked = {
                                    val toggled = if (collisionPolicy == CollisionPolicy.OVERWRITE) {
                                        CollisionPolicy.FIND_UNIQUE
                                    } else {
                                        CollisionPolicy.OVERWRITE
                                    }
                                    reloadReady(nextPolicy = toggled)
                                },
                            )
                        )
                    }

                    if (current.preflight is PreflightResult.Ready) {
                        add(
                            TextMenuItem(
                                title = "Start Shrinking",
                                onClicked = { startTranscode(current.preflight) },
                            )
                        )
                    }

                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@VideoTranscodeScreen,
                                    VideoTranscodeScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Running -> {
                    add(TextMenuItem(title = "Shrinking: ${sourceFile.name}", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "Output: ${current.outputFile.name}", isSelectable = false, onClicked = {}))
                    val progressLine = current.progress?.let {
                        VideoTranscodeFormatting.formatProgressLine(it)
                    } ?: "Progress: Starting ffmpeg..."
                    val speedLine = current.progress?.let {
                        VideoTranscodeFormatting.formatSpeedEtaLine(it)
                    } ?: "Preset: ${selectedPreset.displayName}"
                    add(TextMenuItem(title = progressLine, isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = speedLine, isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Cancel",
                            onClicked = {
                                logger.i(TAG, "User cancelled video transcode for ${sourceFile.name}")
                                transcodeJob?.cancel()
                            },
                        )
                    )
                }

                is UiPhase.Completed -> {
                    add(TextMenuItem(title = "Done: ${current.outputFile.name}", isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = VideoTranscodeFormatting.formatCompletionSizeLine(
                                sourceBytes = sourceFile.length(),
                                outputBytes = current.outputSizeBytes,
                            ),
                            isSelectable = false,
                            onClicked = {},
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Time: ${VideoTranscodeFormatting.formatDuration(current.elapsedMs)}",
                            isSelectable = false,
                            onClicked = {},
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Play Shrunk Video",
                            onClicked = {
                                VideoPlayerScreen.openWithFile(
                                    navigationNodeTraverser,
                                    VideoPlayerScreen.VideoPlayerScreenParams(
                                        file = current.outputFile,
                                        callOnPlaybackEnd = { navigationNodeTraverser.goBack() },
                                    ),
                                )
                            },
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@VideoTranscodeScreen,
                                    VideoTranscodeScreenResult.Completed(current.outputFile),
                                )
                            },
                        )
                    )
                }

                UiPhase.Cancelled -> {
                    add(TextMenuItem(title = "Transcoding cancelled.", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "Partial temp file removed.", isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Try Again",
                            onClicked = { reloadReady() },
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@VideoTranscodeScreen,
                                    VideoTranscodeScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Failed -> {
                    add(TextMenuItem(title = "Transcoding failed.", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = current.message, isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Try Again",
                            onClicked = { reloadReady() },
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@VideoTranscodeScreen,
                                    VideoTranscodeScreenResult.Failed(current.message),
                                )
                            },
                        )
                    )
                }
            }
        }

        // Preserve SmoothScroll knob focus during live progress updates; reset only when
        // the phase or menu shape changes.
        key(phase.key, items.size) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Shrink Video",
                prependGoBackEntry = false,
                items = items,
            )
        }
    }
}
