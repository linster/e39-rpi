package ca.stefanm.ibus.gui.apps.archiver

import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveCollisionPolicy
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveFormat
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveOperationEvent
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchivePaths
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchivePreflightResult
import ca.stefanm.ibus.gui.apps.archiver.engine.ArchiveService
import ca.stefanm.ibus.gui.apps.archiver.engine.DetectedArchiveKind
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream

class ArchiveServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val service = ArchiveService(SilentLogger)

    @Test
    fun detectsCompoundAndSingleArchiveFormatsAndStripsExtensions() {
        assertEquals(DetectedArchiveKind.ZIP, ArchivePaths.detectArchiveKind("photos.zip"))
        assertEquals(DetectedArchiveKind.TAR, ArchivePaths.detectArchiveKind("backup.tar"))
        assertEquals(DetectedArchiveKind.TAR_GZ, ArchivePaths.detectArchiveKind("backup.tar.gz"))
        assertEquals(DetectedArchiveKind.TAR_GZ, ArchivePaths.detectArchiveKind("backup.tgz"))
        assertEquals(DetectedArchiveKind.TAR_BZ2, ArchivePaths.detectArchiveKind("backup.tar.bz2"))
        assertEquals(DetectedArchiveKind.TAR_BZ2, ArchivePaths.detectArchiveKind("backup.tbz2"))
        assertEquals(DetectedArchiveKind.TAR_XZ, ArchivePaths.detectArchiveKind("backup.tar.xz"))
        assertEquals(DetectedArchiveKind.TAR_XZ, ArchivePaths.detectArchiveKind("backup.txz"))
        assertEquals(DetectedArchiveKind.GZIP_SINGLE, ArchivePaths.detectArchiveKind("notes.txt.gz"))
        assertEquals(DetectedArchiveKind.BZIP2_SINGLE, ArchivePaths.detectArchiveKind("notes.txt.bz2"))
        assertEquals(DetectedArchiveKind.XZ_SINGLE, ArchivePaths.detectArchiveKind("notes.txt.xz"))
        assertNull(ArchivePaths.detectArchiveKind("manual.pdf"))

        assertEquals("backup", ArchivePaths.stripArchiveExtension("backup.tar.gz"))
        assertEquals("backup", ArchivePaths.stripArchiveExtension("backup.tar.bz2"))
        assertEquals("backup", ArchivePaths.stripArchiveExtension("backup.tar.xz"))
        assertEquals("backup", ArchivePaths.stripArchiveExtension("backup.tgz"))
        assertEquals("notes.txt", ArchivePaths.stripArchiveExtension("notes.txt.gz"))
        assertEquals("photos", ArchivePaths.stripArchiveExtension("photos.zip"))
    }

    @Test
    fun roundTripsDirectoryTreeAcrossAllSupportedArchiveFormats() = runBlocking {
        val sourceRoot = tempFolder.newFolder("RoadTrip")
        File(sourceRoot, "readme.txt").writeText("BMW E39 road trip notes\n")
        val sub = File(sourceRoot, "routes/day1").apply { mkdirs() }
        File(sub, "waypoints.json").writeText("""{"stops":["Ottawa","Banff"]}""")
        val emptyDir = File(sourceRoot, "empty_folder").apply { mkdirs() }
        assertTrue(emptyDir.isDirectory)

        val scan = service.scanSource(sourceRoot).getOrThrow()
        assertTrue(scan.isDirectory)
        assertEquals(2, scan.fileCount)
        assertEquals(1, scan.directoryCount) // empty_folder preserved as directory entry
        assertTrue(scan.totalBytes > 0L)

        for (format in ArchiveFormat.entries) {
            val outDir = tempFolder.newFolder("out-${format.name}")
            val compressEvents = service.compress(
                source = sourceRoot,
                destinationDir = outDir,
                baseName = "RoadTrip",
                format = format,
                collisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
            ).toList()

            val completed = compressEvents.filterIsInstance<ArchiveOperationEvent.Completed>().single()
            assertTrue("Archive should exist for $format", completed.outputTarget.isFile)
            assertTrue("Archive filename should end with .${format.extension}", completed.outputTarget.name.endsWith(".${format.extension}"))
            assertFalse("No leftover .part file for $format", ArchivePaths.tempPartFileFor(completed.outputTarget).exists())

            val inspection = service.inspect(completed.outputTarget).getOrThrow()
            assertEquals(2, inspection.fileCount)
            assertEquals(setOf("RoadTrip"), inspection.topLevelRoots)
            assertTrue("No unsafe paths expected for $format", inspection.unsafeEntryPaths.isEmpty())

            val extractDest = tempFolder.newFolder("extract-${format.name}")
            val extractEvents = service.extract(
                archiveFile = completed.outputTarget,
                destinationDir = extractDest,
                extractIntoSubfolder = false,
                collisionPolicy = ArchiveCollisionPolicy.OVERWRITE,
            ).toList()
            val extractDone = extractEvents.filterIsInstance<ArchiveOperationEvent.Completed>().single()
            assertEquals(extractDest, extractDone.outputTarget)

            assertEquals(
                "BMW E39 road trip notes\n",
                File(extractDest, "RoadTrip/readme.txt").readText(),
            )
            assertEquals(
                """{"stops":["Ottawa","Banff"]}""",
                File(extractDest, "RoadTrip/routes/day1/waypoints.json").readText(),
            )
            assertTrue(
                "Empty directory should survive round-trip for $format",
                File(extractDest, "RoadTrip/empty_folder").isDirectory,
            )
        }
    }

    @Test
    fun compressesAndExtractsSingleFileAndHandlesCompoundExtensionCollisions() = runBlocking {
        val workDir = tempFolder.newFolder("single-file")
        val payload = ByteArray(16_384) { (it % 97).toByte() }
        val srcFile = File(workDir, "telemetry.bin").apply { writeBytes(payload) }

        val first = service.compress(
            source = srcFile,
            destinationDir = workDir,
            baseName = "telemetry",
            format = ArchiveFormat.TAR_GZ,
            collisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
        ).toList().filterIsInstance<ArchiveOperationEvent.Completed>().single()
        assertEquals("telemetry.tar.gz", first.outputTarget.name)

        // Second run with FIND_UNIQUE must keep compound extension intact -> telemetry (1).tar.gz
        val second = service.compress(
            source = srcFile,
            destinationDir = workDir,
            baseName = "telemetry",
            format = ArchiveFormat.TAR_GZ,
            collisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
        ).toList().filterIsInstance<ArchiveOperationEvent.Completed>().single()
        assertEquals("telemetry (1).tar.gz", second.outputTarget.name)

        // Extract into subfolder
        val extractBase = tempFolder.newFolder("extract-single")
        val extracted = service.extract(
            archiveFile = first.outputTarget,
            destinationDir = extractBase,
            extractIntoSubfolder = true,
            collisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
        ).toList().filterIsInstance<ArchiveOperationEvent.Completed>().single()
        assertEquals(File(extractBase, "telemetry"), extracted.outputTarget)
        assertArrayEquals(payload, File(extracted.outputTarget, "telemetry.bin").readBytes())
    }

    @Test
    fun extractsSingleFileGzipBzip2AndXzStreams() = runBlocking {
        val dir = tempFolder.newFolder("single-streams")
        val expected = "Diagnostics log entry line 1\nDiagnostics log entry line 2\n".repeat(40)

        val gzFile = File(dir, "diag.log.gz")
        GzipCompressorOutputStream(FileOutputStream(gzFile)).use { it.write(expected.toByteArray()) }

        val bz2File = File(dir, "diag.log.bz2")
        BZip2CompressorOutputStream(FileOutputStream(bz2File)).use { it.write(expected.toByteArray()) }

        val xzFile = File(dir, "diag.log.xz")
        XZCompressorOutputStream(FileOutputStream(xzFile)).use { it.write(expected.toByteArray()) }

        for (archive in listOf(gzFile, bz2File, xzFile)) {
            val insp = service.inspect(archive).getOrThrow()
            assertTrue(insp.kind.isSingleFileStream)
            assertEquals(1, insp.fileCount)
            assertEquals("diag.log", insp.entries.single().path)

            val outDir = tempFolder.newFolder("out-${archive.extension}")
            val done = service.extract(
                archiveFile = archive,
                destinationDir = outDir,
                extractIntoSubfolder = true,
                collisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
            ).toList().filterIsInstance<ArchiveOperationEvent.Completed>().single()

            assertEquals(File(outDir, "diag.log"), done.outputTarget)
            assertEquals(expected, done.outputTarget.readText())
        }
    }

    @Test
    fun blocksZipSlipPathTraversalDuringInspectionAndExtraction() = runBlocking {
        val dir = tempFolder.newFolder("zip-slip")
        val evilZip = File(dir, "evil.zip")
        ZipArchiveOutputStream(FileOutputStream(evilZip)).use { zipOut ->
            zipOut.putArchiveEntry(ZipArchiveEntry("../../escaped.txt"))
            zipOut.write("pwned".toByteArray())
            zipOut.closeArchiveEntry()

            zipOut.putArchiveEntry(ZipArchiveEntry("/etc/evil.txt"))
            zipOut.write("nope".toByteArray())
            zipOut.closeArchiveEntry()
        }

        // Pure helper checks
        assertNull(ArchivePaths.resolveSafeExtractionTarget(dir, "../escape.txt"))
        assertNull(ArchivePaths.resolveSafeExtractionTarget(dir, "/abs/path.txt"))
        assertNull(ArchivePaths.resolveSafeExtractionTarget(dir, "sub/../../escape.txt"))
        assertNotNull(ArchivePaths.resolveSafeExtractionTarget(dir, "safe/nested/file.txt"))

        val inspection = service.inspect(evilZip).getOrThrow()
        assertEquals(2, inspection.unsafeEntryPaths.size)

        val extractDir = tempFolder.newFolder("safe-dest")
        val preflight = service.preflightExtract(
            archiveFile = evilZip,
            destinationDir = extractDir,
            extractIntoSubfolder = true,
            inspection = inspection,
        )
        assertTrue(preflight is ArchivePreflightResult.Failed)

        val events = service.extract(
            archiveFile = evilZip,
            destinationDir = extractDir,
            extractIntoSubfolder = true,
        ).toList()
        assertTrue(events.any { it is ArchiveOperationEvent.Failed })
        assertFalse(File(extractDir.parentFile, "escaped.txt").exists())
    }

    @Test
    fun skipsOutputAndPartFileWhenCompressingFolderIntoItself() = runBlocking {
        val folder = tempFolder.newFolder("SelfContained")
        File(folder, "alpha.txt").writeText("hello")

        val done = service.compress(
            source = folder,
            destinationDir = folder,
            baseName = "SelfContained",
            format = ArchiveFormat.ZIP,
            collisionPolicy = ArchiveCollisionPolicy.OVERWRITE,
        ).toList().filterIsInstance<ArchiveOperationEvent.Completed>().single()

        assertEquals(File(folder, "SelfContained.zip"), done.outputTarget)
        val insp = service.inspect(done.outputTarget).getOrThrow()
        assertEquals(listOf("SelfContained/alpha.txt"), insp.entries.map { it.path })
    }

    @Test
    fun extractCollisionPolicyHandlesKeepBothSkipAndOverwrite() = runBlocking {
        val srcDir = tempFolder.newFolder("collision-src")
        File(srcDir, "note.txt").writeText("new-content")
        val zipDir = tempFolder.newFolder("collision-zip")
        val zip = service.compress(
            source = File(srcDir, "note.txt"),
            destinationDir = zipDir,
            baseName = "note",
            format = ArchiveFormat.ZIP,
        ).toList().filterIsInstance<ArchiveOperationEvent.Completed>().single().outputTarget

        // SKIP keeps original
        val skipDest = tempFolder.newFolder("skip-dest")
        File(skipDest, "note.txt").writeText("original")
        service.extract(
            archiveFile = zip,
            destinationDir = skipDest,
            extractIntoSubfolder = false,
            collisionPolicy = ArchiveCollisionPolicy.SKIP,
        ).toList()
        assertEquals("original", File(skipDest, "note.txt").readText())

        // FIND_UNIQUE keeps original and creates note (1).txt
        val uniqueDest = tempFolder.newFolder("unique-dest")
        File(uniqueDest, "note.txt").writeText("original")
        service.extract(
            archiveFile = zip,
            destinationDir = uniqueDest,
            extractIntoSubfolder = false,
            collisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
        ).toList()
        assertEquals("original", File(uniqueDest, "note.txt").readText())
        assertEquals("new-content", File(uniqueDest, "note (1).txt").readText())

        // OVERWRITE replaces original
        val overwriteDest = tempFolder.newFolder("overwrite-dest")
        File(overwriteDest, "note.txt").writeText("original")
        service.extract(
            archiveFile = zip,
            destinationDir = overwriteDest,
            extractIntoSubfolder = false,
            collisionPolicy = ArchiveCollisionPolicy.OVERWRITE,
        ).toList()
        assertEquals("new-content", File(overwriteDest, "note.txt").readText())
    }

    @Test
    fun cancellingCompressionRemovesTemporaryPartFile() = runBlocking {
        val srcDir = tempFolder.newFolder("cancel-src")
        val bigData = ByteArray(1024 * 1024) { (it * 31).toByte() }
        repeat(6) { idx ->
            File(srcDir, "chunk_$idx.bin").writeBytes(bigData)
        }
        val outDir = tempFolder.newFolder("cancel-out")
        val expectedOutput = File(outDir, "cancel.tar.xz")
        val expectedPart = ArchivePaths.tempPartFileFor(expectedOutput)

        val job = launch {
            service.compress(
                source = srcDir,
                destinationDir = outDir,
                baseName = "cancel",
                format = ArchiveFormat.TAR_XZ,
            ).collect { event ->
                if (event is ArchiveOperationEvent.Progress && event.progress.processedBytes > 0L) {
                    throw CancellationException("user cancelled")
                }
            }
        }
        job.join()
        assertFalse("Temp .part file must be removed on cancellation", expectedPart.exists())
        assertFalse("Final output file must not be published on cancellation", expectedOutput.exists())
    }
}
