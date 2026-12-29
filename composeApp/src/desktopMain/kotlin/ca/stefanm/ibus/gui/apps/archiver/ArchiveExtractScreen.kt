package ca.stefanm.ibus.gui.apps.archiver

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
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveCollisionPolicy
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveInspection
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveOperationEvent
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchivePaths
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchivePreflightResult
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveProgress
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveService
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenResult
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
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
 * Knob-driven HMI screen for extracting `.zip`, `.tar`, `.tar.gz`/`.tgz`, `.tar.bz2`/`.tbz2`,
 * `.tar.xz`/`.txz`, and single-file `.gz`/`.bz2`/`.xz` archives (#260).
 */
@ScreenDoc(
    screenName = "ArchiveExtractScreen",
    description = "Extracts a local or cached archive into a user-selected destination folder (#260)",
    navigatesTo = [
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "Pick Destination or Browse Extracted Folder"),
        ScreenDoc.NavigateTo(ArchiveInspectScreen::class, linkDescription = "Inspect Archive Contents"),
    ]
)
@ScreenDoc.RequiresParameters(
    parameterType = ArchiveExtractScreen.ArchiveExtractScreenParams::class,
    reason = "Needs the source archive File to extract",
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class ArchiveExtractScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val screenTimeoutController: ScreenTimeoutController,
    private val archiveService: ArchiveService,
    private val logger: Logger,
) : NavigationNode<ArchiveExtractScreen.ArchiveExtractScreenResult> {

    companion object {
        const val TAG = "ArchiveExtractScreen"

        fun openForArchive(
            navigationNodeTraverser: NavigationNodeTraverser,
            params: ArchiveExtractScreenParams,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ArchiveExtractScreen::class.java,
                params,
            )
        }

        internal fun defaultDestinationFor(
            archiveFile: File,
            explicitDestination: File?,
            preferDefaultBrowseDir: Boolean,
        ): File {
            if (explicitDestination != null && explicitDestination.isDirectory && explicitDestination.canWrite()) {
                return explicitDestination
            }
            if (!preferDefaultBrowseDir) {
                val parent = archiveFile.parentFile
                if (parent != null && parent.isDirectory && parent.canWrite()) {
                    return parent
                }
            }
            return ArchiverHomeScreen.defaultBrowseDirectory()
        }
    }

    data class ArchiveExtractScreenParams(
        val archiveFile: File,
        val displayName: String? = null,
        val mimeTypeHint: String? = null,
        val destinationDir: File? = null,
        /** True for remote/cached archives so extraction defaults into the user's browse folder instead of cache. */
        val preferDefaultBrowseDir: Boolean = false,
        val extractIntoSubfolder: Boolean? = null,
        val collisionPolicy: ArchiveCollisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
    )

    sealed interface ArchiveExtractScreenResult {
        data class Completed(val extractedTarget: File) : ArchiveExtractScreenResult
        data object Cancelled : ArchiveExtractScreenResult
        data class Failed(val message: String) : ArchiveExtractScreenResult
    }

    private data class StagedOptions(
        val archivePath: String,
        val destinationDir: File,
        val extractIntoSubfolder: Boolean?,
        val collisionPolicy: ArchiveCollisionPolicy,
    )

    private var stagedOptions: StagedOptions? = null

    private enum class PhaseKey {
        INSPECTING,
        READY,
        RUNNING,
        COMPLETED,
        CANCELLED,
        FAILED,
    }

    private sealed interface UiPhase {
        val key: PhaseKey

        data object Inspecting : UiPhase {
            override val key = PhaseKey.INSPECTING
        }

        data class Ready(
            val inspection: ArchiveInspection?,
            val inspectError: String?,
            val preflight: ArchivePreflightResult,
        ) : UiPhase {
            override val key = PhaseKey.READY
        }

        data class Running(
            val targetOutput: File,
            val progress: ArchiveProgress?,
        ) : UiPhase {
            override val key = PhaseKey.RUNNING
        }

        data class Completed(
            val outputTarget: File,
            val entriesProcessed: Int,
            val extractedBytes: Long,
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

    override val thisClass: Class<out NavigationNode<ArchiveExtractScreenResult>>
        get() = ArchiveExtractScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = contents@{ incoming ->
        val params = incoming?.requestParameters as? ArchiveExtractScreenParams
        if (params == null) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Extract Archive",
                prependGoBackEntry = false,
                items = listOf(
                    TextMenuItem(title = "No archive specified.", isSelectable = false, onClicked = {}),
                    TextMenuItem(
                        title = "Go Back",
                        onClicked = {
                            stagedOptions = null
                            navigationNodeTraverser.setResultAndGoBack(
                                this,
                                ArchiveExtractScreenResult.Failed("No archive specified"),
                            )
                        },
                    ),
                ),
            )
            return@contents
        }

        val archiveFile = params.archiveFile
        val displayName = params.displayName?.takeIf { it.isNotBlank() } ?: archiveFile.name
        val initialStaged = stagedOptions?.takeIf { it.archivePath == archiveFile.absolutePath }
            ?: StagedOptions(
                archivePath = archiveFile.absolutePath,
                destinationDir = defaultDestinationFor(archiveFile, params.destinationDir, params.preferDefaultBrowseDir),
                extractIntoSubfolder = params.extractIntoSubfolder,
                collisionPolicy = params.collisionPolicy,
            ).also { stagedOptions = it }

        val scope = rememberCoroutineScope()
        var destinationDir by remember(archiveFile.absolutePath) { mutableStateOf(initialStaged.destinationDir) }
        var extractIntoSubfolder by remember(archiveFile.absolutePath) {
            mutableStateOf(initialStaged.extractIntoSubfolder ?: true)
        }
        var userTouchedSubfolder by remember(archiveFile.absolutePath) {
            mutableStateOf(initialStaged.extractIntoSubfolder != null)
        }
        var collisionPolicy by remember(archiveFile.absolutePath) { mutableStateOf(initialStaged.collisionPolicy) }
        var inspection by remember(archiveFile.absolutePath) { mutableStateOf<ArchiveInspection?>(null) }
        var inspectError by remember(archiveFile.absolutePath) { mutableStateOf<String?>(null) }
        var phase by remember(archiveFile.absolutePath) { mutableStateOf<UiPhase>(UiPhase.Inspecting) }
        var extractJob by remember(archiveFile.absolutePath) { mutableStateOf<Job?>(null) }

        fun syncStaged(
            nextDest: File = destinationDir,
            nextSubfolder: Boolean = extractIntoSubfolder,
            nextPolicy: ArchiveCollisionPolicy = collisionPolicy,
            touchedSubfolder: Boolean = userTouchedSubfolder,
        ) {
            destinationDir = nextDest
            extractIntoSubfolder = nextSubfolder
            collisionPolicy = nextPolicy
            userTouchedSubfolder = touchedSubfolder
            stagedOptions = StagedOptions(
                archivePath = archiveFile.absolutePath,
                destinationDir = nextDest,
                extractIntoSubfolder = if (touchedSubfolder) nextSubfolder else null,
                collisionPolicy = nextPolicy,
            )
        }

        suspend fun computeReadyPhase(
            insp: ArchiveInspection?,
            err: String?,
            dest: File = destinationDir,
            subfolder: Boolean = extractIntoSubfolder,
            policy: ArchiveCollisionPolicy = collisionPolicy,
        ): UiPhase.Ready = withContext(Dispatchers.IO) {
            val preflight = if (err != null) {
                ArchivePreflightResult.Failed(err)
            } else {
                archiveService.preflightExtract(
                    archiveFile = archiveFile,
                    destinationDir = dest,
                    extractIntoSubfolder = subfolder,
                    displayName = displayName,
                    mimeTypeHint = params.mimeTypeHint,
                    collisionPolicy = policy,
                    inspection = insp,
                )
            }
            UiPhase.Ready(
                inspection = insp,
                inspectError = err,
                preflight = preflight,
            )
        }

        fun reloadReady(
            nextDest: File = destinationDir,
            nextSubfolder: Boolean = extractIntoSubfolder,
            nextPolicy: ArchiveCollisionPolicy = collisionPolicy,
            touchedSubfolder: Boolean = userTouchedSubfolder,
        ) {
            syncStaged(nextDest, nextSubfolder, nextPolicy, touchedSubfolder)
            scope.launch {
                phase = computeReadyPhase(
                    insp = inspection,
                    err = inspectError,
                    dest = nextDest,
                    subfolder = nextSubfolder,
                    policy = nextPolicy,
                )
            }
        }

        LaunchedEffect(archiveFile.absolutePath) {
            phase = UiPhase.Inspecting
            val res = archiveService.inspect(
                archiveFile = archiveFile,
                displayName = displayName,
                mimeTypeHint = params.mimeTypeHint,
            )
            val parsed = res.getOrNull()
            val err = res.exceptionOrNull()?.message
            inspection = parsed
            inspectError = err
            if (parsed != null && !userTouchedSubfolder) {
                extractIntoSubfolder = parsed.recommendsDedicatedSubfolder
            }
            phase = computeReadyPhase(
                insp = parsed,
                err = err,
                dest = destinationDir,
                subfolder = extractIntoSubfolder,
                policy = collisionPolicy,
            )
        }

        DisposableEffect(phase is UiPhase.Running) {
            val inhibit = if (phase is UiPhase.Running) {
                screenTimeoutController.acquireInhibit(ScreenBlankInhibitor.ArchiveOperation)
            } else {
                null
            }
            onDispose { inhibit?.close() }
        }

        DisposableEffect(archiveFile.absolutePath) {
            onDispose {
                extractJob?.cancel()
                extractJob = null
            }
        }

        fun startExtraction(ready: ArchivePreflightResult.Ready) {
            extractJob?.cancel()
            phase = UiPhase.Running(targetOutput = ready.outputTarget, progress = null)
            extractJob = scope.launch {
                try {
                    archiveService.extract(
                        archiveFile = archiveFile,
                        destinationDir = destinationDir,
                        extractIntoSubfolder = extractIntoSubfolder,
                        displayName = displayName,
                        mimeTypeHint = params.mimeTypeHint,
                        collisionPolicy = collisionPolicy,
                        knownInspection = inspection,
                    ).collect { event ->
                        when (event) {
                            is ArchiveOperationEvent.Progress -> {
                                phase = UiPhase.Running(
                                    targetOutput = ready.outputTarget,
                                    progress = event.progress,
                                )
                            }
                            is ArchiveOperationEvent.Completed -> {
                                phase = UiPhase.Completed(
                                    outputTarget = event.outputTarget,
                                    entriesProcessed = event.entriesProcessed,
                                    extractedBytes = event.outputBytes,
                                    elapsedMs = event.elapsedMs,
                                )
                            }
                            is ArchiveOperationEvent.Failed -> {
                                phase = UiPhase.Failed(event.message)
                            }
                        }
                    }
                } catch (_: CancellationException) {
                    phase = UiPhase.Cancelled
                } finally {
                    extractJob = null
                }
            }
        }

        val items: List<MenuItem> = buildList {
            when (val current = phase) {
                UiPhase.Inspecting -> {
                    add(TextMenuItem(title = "Reading: $displayName", isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveExtractScreen,
                                    ArchiveExtractScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Ready -> {
                    add(TextMenuItem(title = "Archive: $displayName", isSelectable = false, onClicked = {}))
                    current.inspection?.let { insp ->
                        val summary = if (insp.kind.isSingleFileStream) {
                            "${insp.kind.displayName} (${ArchivePaths.formatBytes(insp.archiveSizeBytes)})"
                        } else {
                            "${insp.kind.displayName}: ${insp.fileCount} file(s), ${ArchivePaths.formatBytes(insp.totalUncompressedBytes)}"
                        }
                        add(TextMenuItem(title = summary, isSelectable = false, onClicked = {}))
                    }

                    val targetPreview = when (val pf = current.preflight) {
                        is ArchivePreflightResult.Ready -> pf.outputTarget.name.ifBlank { pf.outputTarget.absolutePath }
                        is ArchivePreflightResult.Failed -> destinationDir.name.ifBlank { destinationDir.absolutePath }
                    }
                    add(TextMenuItem(title = "Extract to: $targetPreview", isSelectable = false, onClicked = {}))

                    if (current.preflight is ArchivePreflightResult.Failed) {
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
                            title = "Destination: ${destinationDir.name.ifBlank { destinationDir.absolutePath }}",
                            onClicked = {
                                val baseDir = ArchiverHomeScreen.defaultBrowseDirectory()
                                val openDir = if (destinationDir.isDirectory && destinationDir.absolutePath.startsWith(baseDir.absolutePath)) {
                                    destinationDir
                                } else {
                                    baseDir
                                }
                                navigationNodeTraverser.navigateToNodeWithParameters(
                                    FileManagerScreen::class.java,
                                    FileManagerScreenOpenParameters(
                                        openMode = OpenMode.SELECT_FOLDER_LOCATION,
                                        baseDirectory = baseDir,
                                        openDirectory = openDir,
                                        fileFilter = Filter.FoldersOnly,
                                        onResult = { res ->
                                            if (res is FileManagerScreenResult.FileManagerScreenResultForSelectFolder.FolderSelected) {
                                                syncStaged(nextDest = res.directory)
                                            }
                                        },
                                    ),
                                )
                            },
                        )
                    )

                    if (current.inspection != null && !current.inspection.kind.isSingleFileStream) {
                        val subName = ArchivePaths.sanitizeBaseName(
                            ArchivePaths.stripArchiveExtension(displayName),
                            fallback = "extracted",
                        )
                        val subLabel = if (extractIntoSubfolder) {
                            "Subfolder: Create '$subName/'"
                        } else {
                            "Subfolder: Extract directly here"
                        }
                        add(
                            TextMenuItem(
                                title = subLabel,
                                onClicked = {
                                    reloadReady(
                                        nextSubfolder = !extractIntoSubfolder,
                                        touchedSubfolder = true,
                                    )
                                },
                            )
                        )
                    }

                    add(
                        TextMenuItem(
                            title = "Existing files: ${collisionPolicy.displayName}",
                            onClicked = { reloadReady(nextPolicy = collisionPolicy.nextForExtract()) },
                        )
                    )

                    if (current.inspection != null) {
                        add(
                            TextMenuItem(
                                title = "View Archive Contents...",
                                onClicked = {
                                    ArchiveInspectScreen.openForArchive(
                                        navigationNodeTraverser,
                                        ArchiveInspectScreen.ArchiveInspectScreenParams(
                                            archiveFile = archiveFile,
                                            displayName = displayName,
                                            mimeTypeHint = params.mimeTypeHint,
                                        ),
                                    )
                                },
                            )
                        )
                    }

                    if (current.preflight is ArchivePreflightResult.Ready) {
                        add(
                            TextMenuItem(
                                title = "Start Extracting",
                                onClicked = { startExtraction(current.preflight) },
                            )
                        )
                    }

                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveExtractScreen,
                                    ArchiveExtractScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Running -> {
                    add(TextMenuItem(title = "Extracting: $displayName", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "To: ${current.targetOutput.name}", isSelectable = false, onClicked = {}))
                    val prog = current.progress
                    val progressLine = if (prog != null) {
                        val pctPart = prog.percent?.let { "$it% — " } ?: ""
                        "Progress: $pctPart${prog.completedEntries}/${prog.totalEntries} items"
                    } else {
                        "Progress: Opening archive..."
                    }
                    val bytesLine = if (prog != null && prog.totalBytes > 0L) {
                        "Data: ${ArchivePaths.formatBytes(prog.processedBytes)} / ${ArchivePaths.formatBytes(prog.totalBytes)}"
                    } else if (prog != null && prog.processedBytes > 0L) {
                        "Written: ${ArchivePaths.formatBytes(prog.processedBytes)}"
                    } else {
                        "Entry: ${prog?.currentEntryName ?: displayName}"
                    }
                    add(TextMenuItem(title = progressLine, isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = bytesLine, isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Cancel",
                            onClicked = {
                                logger.i(TAG, "User cancelled archive extraction for $displayName")
                                extractJob?.cancel()
                            },
                        )
                    )
                }

                is UiPhase.Completed -> {
                    add(TextMenuItem(title = "Extracted: ${current.outputTarget.name}", isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Items: ${current.entriesProcessed} (${ArchivePaths.formatBytes(current.extractedBytes)})",
                            isSelectable = false,
                            onClicked = {},
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Time: ${ArchivePaths.formatDuration(current.elapsedMs)}",
                            isSelectable = false,
                            onClicked = {},
                        )
                    )
                    val browseDir = if (current.outputTarget.isDirectory) {
                        current.outputTarget
                    } else {
                        current.outputTarget.parentFile ?: destinationDir
                    }
                    add(
                        TextMenuItem(
                            title = "Browse Extracted Folder",
                            onClicked = {
                                stagedOptions = null
                                val rootBase = ArchiverHomeScreen.defaultBrowseDirectory()
                                val effectiveBase = if (browseDir.absolutePath.startsWith(rootBase.absolutePath)) {
                                    rootBase
                                } else {
                                    browseDir
                                }
                                navigationNodeTraverser.navigateToNodeWithParameters(
                                    FileManagerScreen::class.java,
                                    FileManagerScreenOpenParameters(
                                        openMode = OpenMode.BROWSE,
                                        baseDirectory = effectiveBase,
                                        openDirectory = browseDir,
                                    ),
                                )
                            },
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveExtractScreen,
                                    ArchiveExtractScreenResult.Completed(current.outputTarget),
                                )
                            },
                        )
                    )
                }

                UiPhase.Cancelled -> {
                    add(TextMenuItem(title = "Extraction cancelled.", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "Try Again", onClicked = { reloadReady() }))
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveExtractScreen,
                                    ArchiveExtractScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Failed -> {
                    add(TextMenuItem(title = "Extraction failed.", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = current.message, isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "Try Again", onClicked = { reloadReady() }))
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveExtractScreen,
                                    ArchiveExtractScreenResult.Failed(current.message),
                                )
                            },
                        )
                    )
                }
            }
        }

        key(phase.key, items.size) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Extract Archive",
                prependGoBackEntry = false,
                items = items,
            )
        }
    }
}
