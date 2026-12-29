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
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveFormat
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveOperationEvent
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchivePaths
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchivePreflightResult
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveProgress
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveService
import ca.stefanm.ibus.gui.apps.archiver.engine.SourceScanResult
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenResult
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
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
 * Knob-driven HMI screen for compressing a local file or directory into a `.zip`, `.tar.gz`,
 * `.tar.bz2`, `.tar.xz`, or `.tar` archive (#260).
 */
@ScreenDoc(
    screenName = "ArchiveCompressScreen",
    description = "Compresses a local file or folder into a ZIP/TAR.GZ/TAR.BZ2/TAR.XZ/TAR archive (#260)",
    navigatesTo = [
        ScreenDoc.NavigateTo(FileManagerScreen::class, linkDescription = "Pick Destination or Browse Output"),
        ScreenDoc.NavigateTo(ArchiveInspectScreen::class, linkDescription = "Inspect Created Archive"),
    ]
)
@ScreenDoc.RequiresParameters(
    parameterType = ArchiveCompressScreen.ArchiveCompressScreenParams::class,
    reason = "Needs the source file or folder to compress into an archive",
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class ArchiveCompressScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val screenTimeoutController: ScreenTimeoutController,
    private val archiveService: ArchiveService,
    private val logger: Logger,
) : NavigationNode<ArchiveCompressScreen.ArchiveCompressScreenResult> {

    companion object {
        const val TAG = "ArchiveCompressScreen"

        fun openForSource(
            navigationNodeTraverser: NavigationNodeTraverser,
            params: ArchiveCompressScreenParams,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ArchiveCompressScreen::class.java,
                params,
            )
        }

        internal fun defaultDestinationFor(source: File, explicitDestination: File?): File {
            if (explicitDestination != null && explicitDestination.isDirectory && explicitDestination.canWrite()) {
                return explicitDestination
            }
            val parent = source.parentFile
            if (parent != null && parent.isDirectory && parent.canWrite()) {
                return parent
            }
            return ArchiverHomeScreen.defaultBrowseDirectory()
        }
    }

    data class ArchiveCompressScreenParams(
        val source: File,
        val initialFormat: ArchiveFormat = ArchiveFormat.ZIP,
        val destinationDir: File? = null,
        val collisionPolicy: ArchiveCollisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
    )

    sealed interface ArchiveCompressScreenResult {
        data class Completed(val archiveFile: File) : ArchiveCompressScreenResult
        data object Cancelled : ArchiveCompressScreenResult
        data class Failed(val message: String) : ArchiveCompressScreenResult
    }

    private data class StagedOptions(
        val sourcePath: String,
        val format: ArchiveFormat,
        val baseName: String,
        val destinationDir: File,
        val collisionPolicy: ArchiveCollisionPolicy,
    )

    // Preserved across child FileManagerScreen destination-picker round-trips.
    private var stagedOptions: StagedOptions? = null

    private enum class PhaseKey {
        SCANNING,
        READY,
        RUNNING,
        COMPLETED,
        CANCELLED,
        FAILED,
    }

    private sealed interface UiPhase {
        val key: PhaseKey

        data object Scanning : UiPhase {
            override val key = PhaseKey.SCANNING
        }

        data class Ready(
            val scan: SourceScanResult?,
            val scanWarning: String?,
            val preflight: ArchivePreflightResult,
        ) : UiPhase {
            override val key = PhaseKey.READY
        }

        data class Running(
            val outputFile: File,
            val progress: ArchiveProgress?,
        ) : UiPhase {
            override val key = PhaseKey.RUNNING
        }

        data class Completed(
            val outputFile: File,
            val entriesProcessed: Int,
            val outputBytes: Long,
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

    override val thisClass: Class<out NavigationNode<ArchiveCompressScreenResult>>
        get() = ArchiveCompressScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = contents@{ incoming ->
        val params = incoming?.requestParameters as? ArchiveCompressScreenParams
        if (params == null) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Compress",
                prependGoBackEntry = false,
                items = listOf(
                    TextMenuItem(title = "No file or folder specified.", isSelectable = false, onClicked = {}),
                    TextMenuItem(
                        title = "Go Back",
                        onClicked = {
                            stagedOptions = null
                            navigationNodeTraverser.setResultAndGoBack(
                                this,
                                ArchiveCompressScreenResult.Failed("No file or folder specified"),
                            )
                        },
                    ),
                ),
            )
            return@contents
        }

        val source = params.source
        val initialStaged = stagedOptions?.takeIf { it.sourcePath == source.absolutePath }
            ?: StagedOptions(
                sourcePath = source.absolutePath,
                format = params.initialFormat,
                baseName = ArchivePaths.defaultCompressBaseName(source),
                destinationDir = defaultDestinationFor(source, params.destinationDir),
                collisionPolicy = params.collisionPolicy,
            ).also { stagedOptions = it }

        val scope = rememberCoroutineScope()
        var selectedFormat by remember(source.absolutePath) { mutableStateOf(initialStaged.format) }
        var baseName by remember(source.absolutePath) { mutableStateOf(initialStaged.baseName) }
        var destinationDir by remember(source.absolutePath) { mutableStateOf(initialStaged.destinationDir) }
        var collisionPolicy by remember(source.absolutePath) { mutableStateOf(initialStaged.collisionPolicy) }
        var scanResult by remember(source.absolutePath) { mutableStateOf<SourceScanResult?>(null) }
        var scanWarning by remember(source.absolutePath) { mutableStateOf<String?>(null) }
        var phase by remember(source.absolutePath) { mutableStateOf<UiPhase>(UiPhase.Scanning) }
        var compressJob by remember(source.absolutePath) { mutableStateOf<Job?>(null) }

        fun syncStaged(
            nextFormat: ArchiveFormat = selectedFormat,
            nextBaseName: String = baseName,
            nextDest: File = destinationDir,
            nextPolicy: ArchiveCollisionPolicy = collisionPolicy,
        ) {
            selectedFormat = nextFormat
            baseName = nextBaseName
            destinationDir = nextDest
            collisionPolicy = nextPolicy
            stagedOptions = StagedOptions(
                sourcePath = source.absolutePath,
                format = nextFormat,
                baseName = nextBaseName,
                destinationDir = nextDest,
                collisionPolicy = nextPolicy,
            )
        }

        suspend fun computeReadyPhase(
            scan: SourceScanResult?,
            warning: String?,
            format: ArchiveFormat = selectedFormat,
            name: String = baseName,
            dest: File = destinationDir,
            policy: ArchiveCollisionPolicy = collisionPolicy,
        ): UiPhase.Ready = withContext(Dispatchers.IO) {
            val preflight = archiveService.preflightCompress(
                source = source,
                destinationDir = dest,
                baseName = name,
                format = format,
                collisionPolicy = policy,
                scannedSourceBytes = scan?.totalBytes,
            )
            UiPhase.Ready(
                scan = scan,
                scanWarning = warning,
                preflight = preflight,
            )
        }

        fun reloadReady(
            nextFormat: ArchiveFormat = selectedFormat,
            nextBaseName: String = baseName,
            nextDest: File = destinationDir,
            nextPolicy: ArchiveCollisionPolicy = collisionPolicy,
        ) {
            syncStaged(nextFormat, nextBaseName, nextDest, nextPolicy)
            scope.launch {
                phase = computeReadyPhase(
                    scan = scanResult,
                    warning = scanWarning,
                    format = nextFormat,
                    name = nextBaseName,
                    dest = nextDest,
                    policy = nextPolicy,
                )
            }
        }

        LaunchedEffect(source.absolutePath, selectedFormat, baseName, destinationDir, collisionPolicy) {
            if (phase is UiPhase.Scanning) {
                val scanned = archiveService.scanSource(source)
                val parsed = scanned.getOrNull()
                val warn = scanned.exceptionOrNull()?.message
                scanResult = parsed
                scanWarning = warn
                phase = computeReadyPhase(parsed, warn)
            }
        }

        DisposableEffect(phase is UiPhase.Running) {
            val inhibit = if (phase is UiPhase.Running) {
                screenTimeoutController.acquireInhibit(ScreenBlankInhibitor.ArchiveOperation)
            } else {
                null
            }
            onDispose { inhibit?.close() }
        }

        DisposableEffect(source.absolutePath) {
            onDispose {
                compressJob?.cancel()
                compressJob = null
            }
        }

        fun startCompression(ready: ArchivePreflightResult.Ready) {
            compressJob?.cancel()
            phase = UiPhase.Running(outputFile = ready.outputTarget, progress = null)
            compressJob = scope.launch {
                try {
                    archiveService.compress(
                        source = source,
                        destinationDir = destinationDir,
                        baseName = baseName,
                        format = selectedFormat,
                        collisionPolicy = collisionPolicy,
                    ).collect { event ->
                        when (event) {
                            is ArchiveOperationEvent.Progress -> {
                                phase = UiPhase.Running(
                                    outputFile = ready.outputTarget,
                                    progress = event.progress,
                                )
                            }
                            is ArchiveOperationEvent.Completed -> {
                                phase = UiPhase.Completed(
                                    outputFile = event.outputTarget,
                                    entriesProcessed = event.entriesProcessed,
                                    outputBytes = event.outputBytes,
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
                    compressJob = null
                }
            }
        }

        val headerTitle = if (source.isDirectory) "Compress Folder" else "Compress File"
        val items: List<MenuItem> = buildList {
            when (val current = phase) {
                UiPhase.Scanning -> {
                    add(TextMenuItem(title = "Scanning: ${source.name}", isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveCompressScreen,
                                    ArchiveCompressScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Ready -> {
                    val sourceLabel = if (source.isDirectory) "Folder" else "File"
                    add(TextMenuItem(title = "$sourceLabel: ${source.name}", isSelectable = false, onClicked = {}))
                    val sizeSummary = current.scan?.let { scan ->
                        if (scan.isDirectory) {
                            "Contents: ${scan.fileCount} file(s), ${ArchivePaths.formatBytes(scan.totalBytes)}"
                        } else {
                            "Size: ${ArchivePaths.formatBytes(scan.totalBytes)}"
                        }
                    } ?: "Contents: ${current.scanWarning ?: "unknown"}"
                    add(TextMenuItem(title = sizeSummary, isSelectable = false, onClicked = {}))

                    val outputPreview = when (val pf = current.preflight) {
                        is ArchivePreflightResult.Ready -> pf.outputTarget.name
                        is ArchivePreflightResult.Failed -> ArchivePaths.defaultCompressOutputFile(
                            destinationDir,
                            baseName,
                            selectedFormat,
                        ).name
                    }
                    add(TextMenuItem(title = "Output: $outputPreview", isSelectable = false, onClicked = {}))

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
                            title = "Format: ${selectedFormat.displayName}",
                            onClicked = { reloadReady(nextFormat = selectedFormat.next()) },
                        )
                    )

                    add(
                        TextMenuItem(
                            title = "Archive Name: $baseName",
                            onClicked = {
                                modalMenuService.showKeyboard(
                                    type = Keyboard.KeyboardType.FULL,
                                    prefilled = baseName,
                                    prompt = "Archive Name",
                                    onTextEntered = { entered ->
                                        val clean = ArchivePaths.sanitizeBaseName(entered, fallback = baseName)
                                        reloadReady(nextBaseName = clean)
                                    },
                                )
                            },
                        )
                    )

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

                    if (current.preflight is ArchivePreflightResult.Ready && current.preflight.defaultTargetAlreadyExists) {
                        add(
                            TextMenuItem(
                                title = "Existing archive: ${collisionPolicy.displayName}",
                                onClicked = { reloadReady(nextPolicy = collisionPolicy.nextForCompress()) },
                            )
                        )
                    }

                    if (current.preflight is ArchivePreflightResult.Ready) {
                        add(
                            TextMenuItem(
                                title = "Start Compressing",
                                onClicked = { startCompression(current.preflight) },
                            )
                        )
                    }

                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveCompressScreen,
                                    ArchiveCompressScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Running -> {
                    add(TextMenuItem(title = "Compressing: ${source.name}", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "Output: ${current.outputFile.name}", isSelectable = false, onClicked = {}))
                    val prog = current.progress
                    val progressLine = if (prog != null) {
                        val pctPart = prog.percent?.let { "$it% — " } ?: ""
                        "Progress: $pctPart${prog.completedEntries}/${prog.totalEntries} items"
                    } else {
                        "Progress: Preparing archive..."
                    }
                    val bytesLine = if (prog != null && prog.totalBytes > 0L) {
                        "Data: ${ArchivePaths.formatBytes(prog.processedBytes)} / ${ArchivePaths.formatBytes(prog.totalBytes)}"
                    } else {
                        "Format: ${selectedFormat.displayName}"
                    }
                    add(TextMenuItem(title = progressLine, isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = bytesLine, isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Cancel",
                            onClicked = {
                                logger.i(TAG, "User cancelled archive compression for ${source.name}")
                                compressJob?.cancel()
                            },
                        )
                    )
                }

                is UiPhase.Completed -> {
                    add(TextMenuItem(title = "Done: ${current.outputFile.name}", isSelectable = false, onClicked = {}))
                    val sourceBytes = scanResult?.totalBytes ?: if (source.isFile) source.length() else 0L
                    add(
                        TextMenuItem(
                            title = "Size: ${ArchivePaths.formatCompressionRatio(sourceBytes, current.outputBytes)}",
                            isSelectable = false,
                            onClicked = {},
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Items: ${current.entriesProcessed}  Time: ${ArchivePaths.formatDuration(current.elapsedMs)}",
                            isSelectable = false,
                            onClicked = {},
                        )
                    )
                    add(
                        TextMenuItem(
                            title = "Inspect Archive",
                            onClicked = {
                                ArchiveInspectScreen.openForArchive(
                                    navigationNodeTraverser,
                                    ArchiveInspectScreen.ArchiveInspectScreenParams(
                                        archiveFile = current.outputFile,
                                        displayName = current.outputFile.name,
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
                                    this@ArchiveCompressScreen,
                                    ArchiveCompressScreenResult.Completed(current.outputFile),
                                )
                            },
                        )
                    )
                }

                UiPhase.Cancelled -> {
                    add(TextMenuItem(title = "Compression cancelled.", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "Partial temp file removed.", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "Try Again", onClicked = { reloadReady() }))
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveCompressScreen,
                                    ArchiveCompressScreenResult.Cancelled,
                                )
                            },
                        )
                    )
                }

                is UiPhase.Failed -> {
                    add(TextMenuItem(title = "Compression failed.", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = current.message, isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = "Try Again", onClicked = { reloadReady() }))
                    add(
                        TextMenuItem(
                            title = "Go Back",
                            onClicked = {
                                stagedOptions = null
                                navigationNodeTraverser.setResultAndGoBack(
                                    this@ArchiveCompressScreen,
                                    ArchiveCompressScreenResult.Failed(current.message),
                                )
                            },
                        )
                    )
                }
            }
        }

        key(phase.key, items.size) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = headerTitle,
                prependGoBackEntry = false,
                items = items,
            )
        }
    }
}
