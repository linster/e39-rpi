package ca.stefanm.ibus.gui.apps.fileManager.impl.repo

import ca.stefanm.ibus.gui.apps.fileManager.FilerPickerParameters.Filter
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.overviewproject.mime_types.MimeTypeDetector
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.time.Duration.Companion.seconds

class DirectoryRepoTest {

    private object SilentLogger : Logger {
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) {}
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    private lateinit var tempDir: File
    private lateinit var directoryRepo: DirectoryRepo

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("directory-repo-test").toFile()
        val mimeTools = MimeTools(SilentLogger, MimeTypeDetector())
        directoryRepo = DirectoryRepo(
            logger = SilentLogger,
            backStackManager = CurrentDirectoryBackStackManager(SilentLogger),
            mimeTools = mimeTools
        )
        directoryRepo.setBaseDirectory(tempDir)
        directoryRepo.requestNavigateToDirectory(tempDir)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `filtered directory listing succeeds when directories have file-like extensions`() = runBlocking {
        // Reproduce issue #126: /home/hmi/.java (and other file-extension dirs) with nested content
        val dotJavaDir = File(tempDir, ".java").apply { mkdirs() }
        File(dotJavaDir, "prefs.xml").writeText("<preferences/>")

        val mp4Dir = File(tempDir, "clips.mp4").apply { mkdirs() }
        File(mp4Dir, "readme.txt").writeText("nested")

        val brokenLink = File(tempDir, "broken.mp4")
        Files.createSymbolicLink(brokenLink.toPath(), File(tempDir, "missing.mp4").toPath())

        val picture = File(tempDir, "photo.png")
        ImageIO.write(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", picture)

        val videoEntries = withTimeout(5.seconds) {
            directoryRepo.getDirectoryFlow(
                showFakeSelectThisDirectoryEntry = false,
                filter = Filter.Videos,
                showHiddenFiles = true,
                showHiddenFolders = true
            ).first()
        }

        val dirNames = videoEntries
            .filterIsInstance<DirectoryRepo.DirectoryEntry.Directory>()
            .map { it.path.name }
            .toSet()
        assertEquals(setOf(".java", "clips.mp4"), dirNames)
        assertTrue(videoEntries.filterIsInstance<DirectoryRepo.DirectoryEntry.DirectoryFile>().isEmpty())

        val pictureEntries = withTimeout(5.seconds) {
            directoryRepo.getDirectoryFlow(
                showFakeSelectThisDirectoryEntry = false,
                filter = Filter.MatchingFileTypes(listOf(FileType.Picture)),
                showHiddenFiles = false,
                showHiddenFolders = false
            ).first()
        }

        assertEquals(
            setOf("clips.mp4"),
            pictureEntries.filterIsInstance<DirectoryRepo.DirectoryEntry.Directory>().map { it.path.name }.toSet()
        )
        assertEquals(
            setOf("photo.png"),
            pictureEntries.filterIsInstance<DirectoryRepo.DirectoryEntry.DirectoryFile>().map { it.file.name }.toSet()
        )
    }
}
