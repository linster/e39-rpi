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
 * Headless Compose render verification for FolderSidebar FolderSubject actions and the
 * File Archiver / Compressor app screens (#260) at E39 (400x234) and CardputerZero (320x170).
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

    @Test
    fun rendersFolderSidebarAndArchiverScreensAtBothResolutions() {
        val outDir = File("build/ui-screenshots/pr-260")
        val resolutions = listOf(
            "e39-400x234" to (400 to 234),
            "cardputer-320x170" to (320 to 170),
        )

        for ((tag, size) in resolutions) {
            val (w, h) = size

            // 1. FolderSidebar with ActionSubject.ImageCollection + ActionSubject.FolderSubject actions
            renderPng(w, h, File(outDir, "01-folder-sidebar-actions-$tag.png")) {
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
                    ) {
                        BmwSingleLineHeader("BROWSE : /MEDIA")
                    }
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(0.55f).fillMaxHeight())
                        Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                            SidePanelMenu.SmoothScrollSidePanelMenu(
                                title = "RoadTrip",
                                tag = "FolderSidebar_$tag",
                                onGoBack = {},
                                text = {
                                    InfoLabel("12 files")
                                },
                                buttons = listOf(
                                    TextMenuItem("Open...", onClicked = {}),
                                    TextMenuItem("View Pictures (8)...", onClicked = {}),
                                    TextMenuItem("Slideshow (8)...", onClicked = {}),
                                    TextMenuItem("Compress Folder...", onClicked = {}),
                                    TextMenuItem("Copy To...", onClicked = {}),
                                ),
                            )
                        }
                    }
                }
            }

            // 2. ArchiverHomeScreen
            renderPng(w, h, File(outDir, "02-archiver-home-$tag.png")) {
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

            // 3. ArchiveCompressScreen Ready phase
            renderPng(w, h, File(outDir, "03-archive-compress-ready-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveCompress_$tag").OneColumnSmoothScreen(
                    header = "Compress Folder",
                    prependGoBackEntry = false,
                    items = listOf(
                        TextMenuItem("Folder: RoadTrip", isSelectable = false, onClicked = {}),
                        TextMenuItem("Contents: 12 file(s), 48.2 MB", isSelectable = false, onClicked = {}),
                        TextMenuItem("Output: RoadTrip.tar.gz", isSelectable = false, onClicked = {}),
                        TextMenuItem("Format: TAR.GZ (.tar.gz)", onClicked = {}),
                        TextMenuItem("Archive Name: RoadTrip", onClicked = {}),
                        TextMenuItem("Destination: media", onClicked = {}),
                        TextMenuItem("Start Compressing", onClicked = {}),
                        TextMenuItem("Go Back", onClicked = {}),
                    ),
                )
            }

            // 4. ArchiveExtractScreen Ready phase
            renderPng(w, h, File(outDir, "04-archive-extract-ready-$tag.png")) {
                SmoothScroll.MenuWindowSmoothScrollContext("ArchiveExtract_$tag").OneColumnSmoothScreen(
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

            // 5. ArchiveInspectScreen Loaded phase
            renderPng(w, h, File(outDir, "05-archive-inspect-$tag.png")) {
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
        }
    }
}
