package ca.stefanm.ibus.gui.apps.fileManager.impl.fileType

import ca.stefanm.ibus.lib.logging.Logger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.overviewproject.mime_types.MimeTypeDetector
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
class MimeToolsTest {

    private object SilentLogger : Logger {
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) {}
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    private lateinit var tempDir: File
    private lateinit var mimeTools: MimeTools

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("mime-tools-test").toFile()
        mimeTools = MimeTools(SilentLogger, MimeTypeDetector())
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `directories with file-like extensions containing nested files do not crash`() {
        val dirNames = listOf(".java", "photos.png", "clips.mp4", "docs.pdf")
        for (name in dirNames) {
            val dir = File(tempDir, name).apply { mkdirs() }
            File(dir, "nested.txt").writeText("non-empty nested content")

            assertEquals("Expected Unknown for directory $name", FileType.Unknown, mimeTools.getFileTypeForFile(dir))
            assertEquals(
                "Expected Unknown + empty metadata for directory $name",
                FileType.Unknown to emptyMap<String, String>(),
                mimeTools.getFileTypeAndMetaDataForFile(dir, allData = false)
            )
            assertEquals(
                "Expected lastModified for directory $name",
                Instant.fromEpochMilliseconds(dir.lastModified()),
                mimeTools.getDateForSortation(dir)
            )
        }
    }

    @Test
    fun `empty directories with file-like extensions return Unknown`() {
        val dirNames = listOf(".java", "empty.png", "empty.mp4", "empty.pdf", "plainDir")
        for (name in dirNames) {
            val dir = File(tempDir, name).apply { mkdirs() }

            assertEquals(FileType.Unknown, mimeTools.getFileTypeForFile(dir))
            assertEquals(
                FileType.Unknown to emptyMap<String, String>(),
                mimeTools.getFileTypeAndMetaDataForFile(dir, allData = true)
            )
            assertEquals(
                Instant.fromEpochMilliseconds(dir.lastModified()),
                mimeTools.getDateForSortation(dir)
            )
        }
    }

    @Test
    fun `symlink to directory with file-like extension returns Unknown`() {
        val realDir = File(tempDir, "targetDir").apply { mkdirs() }
        File(realDir, "nested.dat").writeBytes(ByteArray(128) { 1 })
        val dirLink = File(tempDir, "linked.java")
        Files.createSymbolicLink(dirLink.toPath(), realDir.toPath())

        assertEquals(FileType.Unknown, mimeTools.getFileTypeForFile(dirLink))
        assertEquals(
            FileType.Unknown to emptyMap<String, String>(),
            mimeTools.getFileTypeAndMetaDataForFile(dirLink, allData = false)
        )
    }

    @Test
    fun `non-existent file returns Unknown and epoch 0 date`() {
        val missing = File(tempDir, "does-not-exist.png")

        assertEquals(FileType.Unknown, mimeTools.getFileTypeForFile(missing))
        assertEquals(
            FileType.Unknown to emptyMap<String, String>(),
            mimeTools.getFileTypeAndMetaDataForFile(missing, allData = false)
        )
        assertEquals(Instant.fromEpochMilliseconds(0L), mimeTools.getDateForSortation(missing))
    }

    @Test
    fun `broken symlink returns Unknown and epoch 0 date`() {
        val brokenLink = File(tempDir, "broken.mp4")
        Files.createSymbolicLink(brokenLink.toPath(), File(tempDir, "missing-target.mp4").toPath())

        assertEquals(FileType.Unknown, mimeTools.getFileTypeForFile(brokenLink))
        assertEquals(
            FileType.Unknown to emptyMap<String, String>(),
            mimeTools.getFileTypeAndMetaDataForFile(brokenLink, allData = false)
        )
        assertEquals(Instant.fromEpochMilliseconds(0L), mimeTools.getDateForSortation(brokenLink))
    }

    @Test
    fun `regular plain text file is detected as TextFile`() {
        val txt = File(tempDir, "notes.txt").apply { writeText("Hello E39 HMI\nSecond line\n") }

        assertEquals(FileType.TextFile, mimeTools.getFileTypeForFile(txt))
        assertEquals(
            FileType.TextFile to emptyMap<String, String>(),
            mimeTools.getFileTypeAndMetaDataForFile(txt, allData = false)
        )
        assertEquals(Instant.fromEpochMilliseconds(txt.lastModified()), mimeTools.getDateForSortation(txt))
    }

    @Test
    fun `empty regular files do not crash`() {
        val emptyTxt = File(tempDir, "empty.txt").apply { createNewFile() }
        val emptyBin = File(tempDir, "empty.unknownext").apply { createNewFile() }

        assertEquals(FileType.TextFile, mimeTools.getFileTypeForFile(emptyTxt))
        assertEquals(
            FileType.TextFile to emptyMap<String, String>(),
            mimeTools.getFileTypeAndMetaDataForFile(emptyTxt, allData = false)
        )

        val binType = mimeTools.getFileTypeForFile(emptyBin)
        assertTrue(binType == FileType.Other || binType == FileType.Unknown)
        assertEquals(Instant.fromEpochMilliseconds(emptyBin.lastModified()), mimeTools.getDateForSortation(emptyBin))
    }

    @Test
    fun `valid PNG and JPEG files are detected as Picture`() {
        val img = BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB)

        val png = File(tempDir, "sample.png")
        ImageIO.write(img, "png", png)
        assertEquals(FileType.Picture, mimeTools.getFileTypeForFile(png))
        val (pngType, pngMeta) = mimeTools.getFileTypeAndMetaDataForFile(png, allData = false)
        assertEquals(FileType.Picture, pngType)
        assertEquals(emptyMap<String, String>(), pngMeta)
        assertEquals(Instant.fromEpochMilliseconds(png.lastModified()), mimeTools.getDateForSortation(png))

        val jpg = File(tempDir, "sample.jpg")
        ImageIO.write(img, "jpg", jpg)
        assertEquals(FileType.Picture, mimeTools.getFileTypeForFile(jpg))
        val (jpgType, jpgMeta) = mimeTools.getFileTypeAndMetaDataForFile(jpg, allData = false)
        assertEquals(FileType.Picture, jpgType)
        assertEquals(emptyMap<String, String>(), jpgMeta)
        assertEquals(Instant.fromEpochMilliseconds(jpg.lastModified()), mimeTools.getDateForSortation(jpg))
    }

    @Test
    fun `truncated PNG header does not crash metadata extraction`() {
        // Valid 16-byte PNG + IHDR header with truncated chunk payload so Drew detects PNG
        // while ImageMetadataReader.readMetadata fails and must return empty metadata safely.
        val corruptPng = File(tempDir, "corrupt.png").apply {
            writeBytes(
                byteArrayOf(
                    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
                )
            )
        }

        assertEquals(FileType.Picture, mimeTools.getFileTypeForFile(corruptPng))
        val (type, meta) = mimeTools.getFileTypeAndMetaDataForFile(corruptPng, allData = false)
        assertEquals(FileType.Picture, type)
        assertEquals(emptyMap<String, String>(), meta)
        assertEquals(Instant.fromEpochMilliseconds(corruptPng.lastModified()), mimeTools.getDateForSortation(corruptPng))
    }

    @Test
    fun `regular PDF file is detected as PDF`() {
        val pdf = File(tempDir, "manual.pdf").apply {
            writeBytes("%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF\n".toByteArray(Charsets.US_ASCII))
        }

        assertEquals(FileType.PDF, mimeTools.getFileTypeForFile(pdf))
        assertEquals(
            FileType.PDF to emptyMap<String, String>(),
            mimeTools.getFileTypeAndMetaDataForFile(pdf, allData = false)
        )
    }

    @Test
    fun `non-Canon JPEG with EXIF SubIFD does not crash on null CanonMakernoteDirectory`() {
        val jpegWithExif = File(tempDir, "non-canon-exif.jpg").apply {
            writeBytes(buildMinimalJpegWithExifSubIfd(iso = 400, dateTimeOriginal = "2024:06:15 12:30:00"))
        }

        assertEquals(FileType.Picture, mimeTools.getFileTypeForFile(jpegWithExif))
        val (type, meta) = mimeTools.getFileTypeAndMetaDataForFile(jpegWithExif, allData = false)
        assertEquals(FileType.Picture, type)
        assertEquals("400", meta["iso"])
        assertTrue("Expected Date Taken in metadata, got $meta", meta.containsKey("Date Taken"))
        // Sortation date should come from EXIF rather than file.lastModified()
        jpegWithExif.setLastModified(1_000_000L)
        assertTrue(mimeTools.getDateForSortation(jpegWithExif).toEpochMilliseconds() > 1_000_000L)
    }

    @Test
    fun `symlink to regular file resolves file type`() {
        val target = File(tempDir, "real.png")
        ImageIO.write(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", target)
        val link = File(tempDir, "alias.png")
        Files.createSymbolicLink(link.toPath(), target.toPath())

        assertEquals(FileType.Picture, mimeTools.getFileTypeForFile(link))
    }

    /**
     * Builds a minimal valid JPEG containing an APP1 EXIF segment with an ExifSubIFD
     * (ISO Speed Ratings + DateTimeOriginal) and no Canon Makernote directory.
     */
    private fun buildMinimalJpegWithExifSubIfd(iso: Int, dateTimeOriginal: String): ByteArray {
        val dateBytes = (dateTimeOriginal + "\u0000").toByteArray(Charsets.US_ASCII)
        // TIFF header (big-endian): "MM", 0x002A, offset to IFD0 = 8
        // IFD0 at offset 8: 1 entry (ExifIFDPointer tag 0x8769 -> offset 26), next IFD = 0
        // ExifSubIFD at offset 26: 2 entries:
        //   - ISO (tag 0x8827, SHORT=3, count=1, value=iso)
        //   - DateTimeOriginal (tag 0x9003, ASCII=2, count=20, offset=56)
        //   next IFD = 0 (at offset 52..55)
        // Date string at offset 56..75
        val tiff = ByteBuffer.allocate(56 + dateBytes.size).order(ByteOrder.BIG_ENDIAN).apply {
            // TIFF header (8 bytes)
            put('M'.code.toByte())
            put('M'.code.toByte())
            putShort(42)
            putInt(8)
            // IFD0 (offset 8, 2 + 12 + 4 = 18 bytes -> ends at 26)
            putShort(1) // entry count
            putShort(0x8769.toShort()) // ExifIFDPointer
            putShort(4) // LONG
            putInt(1) // count
            putInt(26) // offset to ExifSubIFD
            putInt(0) // next IFD
            // ExifSubIFD (offset 26, 2 + 24 + 4 = 30 bytes -> ends at 56)
            putShort(2) // entry count
            // Entry 1: ISOSpeedRatings (0x8827)
            putShort(0x8827.toShort())
            putShort(3) // SHORT
            putInt(1)
            putShort(iso.toShort())
            putShort(0) // padding
            // Entry 2: DateTimeOriginal (0x9003)
            putShort(0x9003.toShort())
            putShort(2) // ASCII
            putInt(dateBytes.size)
            putInt(56) // offset to string
            putInt(0) // next IFD
            // DateTimeOriginal bytes at offset 56
            put(dateBytes)
        }.array()

        val exifHeader = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII)
        val app1PayloadSize = 2 + exifHeader.size + tiff.size

        // Generate a tiny real JPEG body and insert APP1 right after SOI (FF D8)
        val rawJpeg = ByteArrayOutputStream().also {
            ImageIO.write(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "jpg", it)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            // SOI
            write(rawJpeg, 0, 2)
            // APP1 marker + length + Exif header + TIFF
            write(0xFF)
            write(0xE1)
            write((app1PayloadSize shr 8) and 0xFF)
            write(app1PayloadSize and 0xFF)
            write(exifHeader)
            write(tiff)
            // Remainder of JPEG after SOI
            write(rawJpeg, 2, rawJpeg.size - 2)
        }.toByteArray()
    }
}
