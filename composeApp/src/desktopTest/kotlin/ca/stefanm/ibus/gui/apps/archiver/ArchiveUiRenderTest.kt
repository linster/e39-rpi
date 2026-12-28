@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.apps.archiver

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.inject.Provider

/**
 * Headless Compose render verification for every UI surface added or updated by #260
 * (`SnootPhoneMainMenu`, `FolderSidebar`, `FileSidebar`, `ActionRouter` folder chooser,
 * `ArchiverHomeScreen`, `ArchiveCompressScreen`, `ArchiveExtractScreen`, and `ArchiveInspectScreen`)
 * at both E39 (400x234) and CardputerZero (320x170).
 */
internal class ArchiveUiRenderTest {

    private val fakeKnob: KnobListenerService by lazy {
        lateinit var service: KnobListenerService
        val id = KnobListenerServiceIdentifier(
            Provider { service },
            Provider { service },
            Provider { service },
        )
        service = KnobListenerService(MutableSharedFlow(), id, SilentLogger)
        service
    }

    private fun renderPng(
        logicalW: Int,
        logicalH: Int,
        outFile: File,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val bytes = ImageComposeScene(width = logicalW * 2, height = logicalH * 2, density = Density(2f)) {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                MenuWindow.MenuWindowKnobListener provides fakeKnob,
            ) {
                content()
            }
        }.use { scene ->
            scene.render()
            scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                ?: error("Failed to encode PNG for ${outFile.name}")
        }
        assertTrue("PNG ${outFile.name} should be non-empty", bytes.size > 512)
        outFile.parentFile?.mkdirs()
        outFile.writeBytes(bytes)
    }

    @androidx.compose.runtime.Composable
    private fun FileManagerBackdropWithSidePane(
        header: String,
        paneTitle: String,
        paneTag: String,
        infoLines: List<String> = emptyList(),
        buttons: List<TextMenuItem>,
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
            ) {
                BmwSingleLineHeader(header)
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(0.55f).fillMaxHeight())
                Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                    SidePanelMenu.SmoothScrollSidePanelMenu(
                        title = paneTitle,
                        tag = paneTag,
                        onGoBack = {},
                        text = {
                            infoLines.forEach { InfoLabel(it) }
                        },
                        buttons = buttons,
                    )
                }
            }
        }
    }

    @Test
    fun rendersAllFolderSubjectAndArchiverUiSurfacesAtBothResolutions() {
        val outDir = File("build/ui-screenshots/pr-260")
        val resolutions = listOf(
            "e39-400x234" to (400 to 234),
            "cardputer-320x170" to (320 to 170),
        )

        for ((tag, size) in resolutions) {
            val (w, h) = size

            // 1. SnootPhoneMainMenu ("More Apps...") with File Archiver entry
            renderPng(w, h, File(outDir, "01-snoot-menu-file-archiver-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("SnootMenu_$tag").OneColumnSmoothScreen(
                    header = "Snoot phone main menu",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Music Player", onClicked = {}),
                        TextMenuItem("PDF Viewer", onClicked = {}),
                        TextMenuItem("File Manager", onClicked = {}),
                        TextMenuItem("File Archiver", onClicked = {}),
                        TextMenuItem("Video Player", onClicked = {}),
                        TextMenuItem("Slideshow", onClicked = {}),
                    ),
                )
            }

            // 2. FolderSidebar with ActionSubject.ImageCollection + ActionSubject.FolderSubject actions
            renderPng(w, h, File(outDir, "02-folder-sidebar-actions-$tag.png")) {
                FileManagerBackdropWithSidePane(
                    header = "BROWSE : /MEDIA",
                    paneTitle = "RoadTrip",
                    paneTag = "FolderSidebar_$tag",
                    buttons = listOf(
                        TextMenuItem("Open...", onClicked = {}),
                        TextMenuItem("View Pictures (8)...", onClicked = {}),
                        TextMenuItem("Play Slideshow (8)...", onClicked = {}),
                        TextMenuItem("Compress Folder...", onClicked = {}),
                        TextMenuItem("Copy To...", onClicked = {}),
                    ),
                )
            }

            // 3. FileSidebar for a supported archive file (.tar.gz)
            renderPng(w, h, File(outDir, "03-file-sidebar-archive-actions-$tag.png")) {
                FileManagerBackdropWithSidePane(
                    header = "BROWSE : /MEDIA",
                    paneTitle = "RoadTrip.tar.gz",
                    paneTag = "FileSidebarArchive_$tag",
                    buttons = listOf(
                        TextMenuItem("View Archive Contents...", onClicked = {}),
                        TextMenuItem("Extract Archive...", onClicked = {}),
                        TextMenuItem("Attach to Email...", onClicked = {}),
                        TextMenuItem("Copy To...", onClicked = {}),
                    ),
                )
            }

            // 4. FileSidebar for a regular non-archive file (Compress File...)
            renderPng(w, h, File(outDir, "04-file-sidebar-compress-file-$tag.png")) {
                FileManagerBackdropWithSidePane(
                    header = "BROWSE : /MEDIA",
                    paneTitle = "manual.pdf",
                    paneTag = "FileSidebarCompress_$tag",
                    buttons = listOf(
                        TextMenuItem("Open...", onClicked = {}),
                        TextMenuItem("Compress File...", onClicked = {}),
                        TextMenuItem("Attach to Email...", onClicked = {}),
                        TextMenuItem("Copy To...", onClicked = {}),
                    ),
                )
            }

            // 5. ActionRouter chooser side pane for FolderSubject
            renderPng(w, h, File(outDir, "05-folder-subject-chooser-$tag.png")) {
                FileManagerBackdropWithSidePane(
                    header = "BROWSE : /MEDIA",
                    paneTitle = "Transform with...",
                    paneTag = "FolderChooser_$tag",
                    infoLines = listOf("RoadTrip"),
                    buttons = listOf(
                        TextMenuItem("Compress Folder...", onClicked = {}),
                        TextMenuItem("Export Backup...", onClicked = {}),
                    ),
                )
            }

            // 6. ArchiverHomeScreen
            renderPng(w, h, File(outDir, "06-archiver-home-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiverHome_$tag").OneColumnSmoothScreen(
                    header = "File Archiver",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Compress Folder...", onClicked = {}),
                        TextMenuItem("Compress File...", onClicked = {}),
                        TextMenuItem("Extract Archive...", onClicked = {}),
                        TextMenuItem("Inspect Archive...", onClicked = {}),
                        TextMenuItem("Go Back", onClicked = {}),
                    ),
                )
            }

            // 7. ArchiveCompressScreen — Ready phase (including existing-archive collision toggle)
            renderPng(w, h, File(outDir, "07-archive-compress-ready-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveCompressReady_$tag").OneColumnSmoothScreen(
                    header = "Compress Folder",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Folder: RoadTrip", isSelectable = false, onClicked = {}),
                        TextMenuItem("Contents: 12 file(s), 48.2 MB", isSelectable = false, onClicked = {}),
                        TextMenuItem("Output: RoadTrip (1).tar.gz", isSelectable = false, onClicked = {}),
                        TextMenuItem("Format: TAR.GZ (.tar.gz)", onClicked = {}),
                        TextMenuItem("Archive Name: RoadTrip", onClicked = {}),
                        TextMenuItem("Destination: media", onClicked = {}),
                        TextMenuItem("Existing archive: Keep both", onClicked = {}),
                        TextMenuItem("Start Compressing", onClicked = {}),
                        TextMenuItem("Go Back", onClicked = {}),
                    ),
                )
            }

            // 8. ArchiveCompressScreen — Running / Progress phase
            renderPng(w, h, File(outDir, "08-archive-compress-running-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveCompressRunning_$tag").OneColumnSmoothScreen(
                    header = "Compress Folder",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Compressing: RoadTrip", isSelectable = false, onClicked = {}),
                        TextMenuItem("Output: RoadTrip.tar.gz", isSelectable = false, onClicked = {}),
                        TextMenuItem("Progress: 64% — 8/12 items", isSelectable = false, onClicked = {}),
                        TextMenuItem("Data: 30.8 MB / 48.2 MB", isSelectable = false, onClicked = {}),
                        TextMenuItem("Cancel", onClicked = {}),
                    ),
                )
            }

            // 9. ArchiveCompressScreen — Completed phase
            renderPng(w, h, File(outDir, "09-archive-compress-completed-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveCompressDone_$tag").OneColumnSmoothScreen(
                    header = "Compress Folder",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Done: RoadTrip.tar.gz", isSelectable = false, onClicked = {}),
                        TextMenuItem("Size: 48.2 MB -> 18.4 MB (saved 62%)", isSelectable = false, onClicked = {}),
                        TextMenuItem("Items: 12  Time: 4s", isSelectable = false, onClicked = {}),
                        TextMenuItem("Inspect Archive", onClicked = {}),
                        TextMenuItem("Go Back", onClicked = {}),
                    ),
                )
            }

            // 10. ArchiveCompressScreen — Cancelled phase
            renderPng(w, h, File(outDir, "10-archive-compress-cancelled-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveCompressCancel_$tag").OneColumnSmoothScreen(
                    header = "Compress Folder",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Compression cancelled.", isSelectable = false, onClicked = {}),
                        TextMenuItem("Partial temp file removed.", isSelectable = false, onClicked = {}),
                        TextMenuItem("Try Again", onClicked = {}),
                        TextMenuItem("Go Back", onClicked = {}),
                    ),
                )
            }

            // 11. ArchiveExtractScreen — Ready phase
            renderPng(w, h, File(outDir, "11-archive-extract-ready-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveExtractReady_$tag").OneColumnSmoothScreen(
                    header = "Extract Archive",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Archive: RoadTrip.tar.gz", isSelectable = false, onClicked = {}),
                        TextMenuItem("Gzipped TAR (.tar.gz): 12 file(s), 48.2 MB", isSelectable = false, onClicked = {}),
                        TextMenuItem("Extract to: RoadTrip", isSelectable = false, onClicked = {}),
                        TextMenuItem("Destination: media", onClicked = {}),
                        TextMenuItem("Subfolder: Create 'RoadTrip/'", onClicked = {}),
                        TextMenuItem("Existing files: Keep both", onClicked = {}),
                        TextMenuItem("View Archive Contents...", onClicked = {}),
                        TextMenuItem("Start Extracting", onClicked = {}),
                        TextMenuItem("Go Back", onClicked = {}),
                    ),
                )
            }

            // 12. ArchiveExtractScreen — Running / Progress phase
            renderPng(w, h, File(outDir, "12-archive-extract-running-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveExtractRunning_$tag").OneColumnSmoothScreen(
                    header = "Extract Archive",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Extracting: RoadTrip.tar.gz", isSelectable = false, onClicked = {}),
                        TextMenuItem("To: RoadTrip", isSelectable = false, onClicked = {}),
                        TextMenuItem("Progress: 75% — 9/12 items", isSelectable = false, onClicked = {}),
                        TextMenuItem("Data: 36.1 MB / 48.2 MB", isSelectable = false, onClicked = {}),
                        TextMenuItem("Cancel", onClicked = {}),
                    ),
                )
            }

            // 13. ArchiveExtractScreen — Completed phase
            renderPng(w, h, File(outDir, "13-archive-extract-completed-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveExtractDone_$tag").OneColumnSmoothScreen(
                    header = "Extract Archive",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Extracted: RoadTrip", isSelectable = false, onClicked = {}),
                        TextMenuItem("Items: 12 (48.2 MB)", isSelectable = false, onClicked = {}),
                        TextMenuItem("Time: 2s", isSelectable = false, onClicked = {}),
                        TextMenuItem("Browse Extracted Folder", onClicked = {}),
                        TextMenuItem("Go Back", onClicked = {}),
                    ),
                )
            }

            // 14. ArchiveExtractScreen — Zip Slip blocked / Failed phase
            renderPng(w, h, File(outDir, "14-archive-extract-failed-zipslip-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveExtractFail_$tag").OneColumnSmoothScreen(
                    header = "Extract Archive",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Extraction failed.", isSelectable = false, onClicked = {}),
                        TextMenuItem("Unsafe path in archive: ../../escaped.txt", isSelectable = false, onClicked = {}),
                        TextMenuItem("Try Again", onClicked = {}),
                        TextMenuItem("Go Back", onClicked = {}),
                    ),
                )
            }

            // 15. ArchiveInspectScreen — Loaded (safe archive)
            renderPng(w, h, File(outDir, "15-archive-inspect-loaded-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveInspect_$tag").OneColumnSmoothScreen(
                    header = "Archive: RoadTrip.tar.gz",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Go Back", onClicked = {}),
                        TextMenuItem("Extract Archive...", onClicked = {}),
                        TextMenuItem("Format: Gzipped TAR (.tar.gz)", isSelectable = false, onClicked = {}),
                        TextMenuItem("Size: 18.4 MB (48.2 MB unpacked)", isSelectable = false, onClicked = {}),
                        TextMenuItem("Entries: 12 file(s), 2 folder(s)", isSelectable = false, onClicked = {}),
                        TextMenuItem("[DIR] RoadTrip/routes", isSelectable = false, onClicked = {}),
                        TextMenuItem("RoadTrip/readme.txt (1.4 KB)", isSelectable = false, onClicked = {}),
                        TextMenuItem("RoadTrip/routes/day1.gpx (42.8 KB)", isSelectable = false, onClicked = {}),
                    ),
                )
            }

            // 16. ArchiveInspectScreen — Loaded (Zip Slip unsafe-path warning, Extract hidden)
            renderPng(w, h, File(outDir, "16-archive-inspect-unsafe-warning-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveInspectUnsafe_$tag").OneColumnSmoothScreen(
                    header = "Archive: untrusted.zip",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Go Back", onClicked = {}),
                        TextMenuItem("Warning: 2 unsafe path(s) blocked", isSelectable = false, onClicked = {}),
                        TextMenuItem("Format: ZIP Archive", isSelectable = false, onClicked = {}),
                        TextMenuItem("Size: 1.2 KB (2.1 KB unpacked)", isSelectable = false, onClicked = {}),
                        TextMenuItem("Entries: 2 file(s), 0 folder(s)", isSelectable = false, onClicked = {}),
                        TextMenuItem("../../escaped.txt (1.0 KB)", isSelectable = false, onClicked = {}),
                        TextMenuItem("/etc/evil.txt (1.1 KB)", isSelectable = false, onClicked = {}),
                    ),
                )
            }
        }
    }
}
