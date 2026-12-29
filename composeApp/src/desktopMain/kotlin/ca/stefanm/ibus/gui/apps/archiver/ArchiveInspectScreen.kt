package ca.stefanm.ibus.gui.apps.archiver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveInspection
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchivePaths
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveService
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import java.io.File
import javax.inject.Inject

/**
 * Read-only knob-scrollable archive contents viewer (#260).
 *
 * Shows archive format, compressed vs uncompressed size, entry counts, safety warnings,
 * and a sorted preview of entries, with a direct shortcut to [ArchiveExtractScreen].
 */
@ScreenDoc(
    screenName = "ArchiveInspectScreen",
    description = "Displays metadata and entry listing for an archive without extracting it (#260)",
    navigatesTo = [
        ScreenDoc.NavigateTo(ArchiveExtractScreen::class, linkDescription = "Extract Archive"),
    ]
)
@ScreenDoc.RequiresParameters(
    parameterType = ArchiveInspectScreen.ArchiveInspectScreenParams::class,
    reason = "Needs the source archive File whose contents will be inspected",
)
@ScreenDoc.AllowsGoBack
@AppsScreenDocPartition
@AutoDiscover
class ArchiveInspectScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val archiveService: ArchiveService,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ArchiveInspectScreen"
        const val MAX_DISPLAYED_ENTRIES = 500

        fun openForArchive(
            navigationNodeTraverser: NavigationNodeTraverser,
            params: ArchiveInspectScreenParams,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ArchiveInspectScreen::class.java,
                params,
            )
        }
    }

    data class ArchiveInspectScreenParams(
        val archiveFile: File,
        val displayName: String? = null,
        val mimeTypeHint: String? = null,
        val preferDefaultBrowseDir: Boolean = false,
    )

    private sealed interface LoadState {
        data object Loading : LoadState
        data class Loaded(val inspection: ArchiveInspection) : LoadState
        data class Error(val message: String) : LoadState
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ArchiveInspectScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = contents@{ incoming ->
        val params = incoming?.requestParameters as? ArchiveInspectScreenParams
        if (params == null) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Archive Contents",
                prependGoBackEntry = false,
                items = listOf(
                    TextMenuItem(title = "No archive specified.", isSelectable = false, onClicked = {}),
                    TextMenuItem(title = "Go Back", onClicked = { navigationNodeTraverser.goBack() }),
                ),
            )
            return@contents
        }

        val displayName = params.displayName?.takeIf { it.isNotBlank() } ?: params.archiveFile.name
        var state by remember(params.archiveFile.absolutePath) { mutableStateOf<LoadState>(LoadState.Loading) }

        LaunchedEffect(params.archiveFile.absolutePath) {
            state = LoadState.Loading
            val result = archiveService.inspect(
                archiveFile = params.archiveFile,
                displayName = displayName,
                mimeTypeHint = params.mimeTypeHint,
            )
            state = result.fold(
                onSuccess = { LoadState.Loaded(it) },
                onFailure = { LoadState.Error(it.message ?: "Could not read archive") },
            )
        }

        val items: List<MenuItem> = buildList {
            add(TextMenuItem(title = "Go Back", onClicked = { navigationNodeTraverser.goBack() }))
            when (val current = state) {
                LoadState.Loading -> {
                    add(TextMenuItem(title = "Reading: $displayName", isSelectable = false, onClicked = {}))
                }

                is LoadState.Error -> {
                    add(TextMenuItem(title = "Could not inspect archive.", isSelectable = false, onClicked = {}))
                    add(TextMenuItem(title = current.message, isSelectable = false, onClicked = {}))
                }

                is LoadState.Loaded -> {
                    val insp = current.inspection
                    if (insp.unsafeEntryPaths.isEmpty()) {
                        add(
                            TextMenuItem(
                                title = "Extract Archive...",
                                onClicked = {
                                    ArchiveExtractScreen.openForArchive(
                                        navigationNodeTraverser,
                                        ArchiveExtractScreen.ArchiveExtractScreenParams(
                                            archiveFile = params.archiveFile,
                                            displayName = displayName,
                                            mimeTypeHint = params.mimeTypeHint,
                                            preferDefaultBrowseDir = params.preferDefaultBrowseDir,
                                        ),
                                    )
                                },
                            )
                        )
                    } else {
                        add(
                            TextMenuItem(
                                title = "Warning: ${insp.unsafeEntryPaths.size} unsafe path(s) blocked",
                                isSelectable = false,
                                onClicked = {},
                            )
                        )
                    }

                    add(TextMenuItem(title = "Format: ${insp.kind.displayName}", isSelectable = false, onClicked = {}))
                    val sizeLine = if (insp.totalUncompressedBytes > 0L) {
                        "Size: ${ArchivePaths.formatBytes(insp.archiveSizeBytes)} (${ArchivePaths.formatBytes(insp.totalUncompressedBytes)} unpacked)"
                    } else {
                        "Archive size: ${ArchivePaths.formatBytes(insp.archiveSizeBytes)}"
                    }
                    add(TextMenuItem(title = sizeLine, isSelectable = false, onClicked = {}))
                    add(
                        TextMenuItem(
                            title = "Entries: ${insp.fileCount} file(s), ${insp.directoryCount} folder(s)",
                            isSelectable = false,
                            onClicked = {},
                        )
                    )

                    val sortedEntries = insp.entries.sortedWith(
                        compareBy<ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveEntryInfo> { !it.isDirectory }
                            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.path }
                    )
                    val shown = sortedEntries.take(MAX_DISPLAYED_ENTRIES)
                    shown.forEach { entry ->
                        val label = if (entry.isDirectory) {
                            "[DIR] ${entry.path.trimEnd('/')}"
                        } else if (entry.sizeBytes >= 0L) {
                            "${entry.path} (${ArchivePaths.formatBytes(entry.sizeBytes)})"
                        } else {
                            entry.path
                        }
                        add(TextMenuItem(title = label, isSelectable = false, onClicked = {}))
                    }
                    val hidden = sortedEntries.size - shown.size
                    if (hidden > 0) {
                        add(
                            TextMenuItem(
                                title = "... and $hidden more entry(s)",
                                isSelectable = false,
                                onClicked = {},
                            )
                        )
                    }
                }
            }
        }

        key(state::class, items.size) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
                header = "Archive: $displayName",
                prependGoBackEntry = false,
                items = items,
            )
        }
    }
}
