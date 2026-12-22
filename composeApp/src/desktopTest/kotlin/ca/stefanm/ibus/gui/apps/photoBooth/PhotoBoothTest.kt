package ca.stefanm.ibus.gui.apps.photoBooth

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.photoBooth.repo.BurstModeOption
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CameraResolutionPreset
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CameraSessionState
import ca.stefanm.ibus.gui.apps.photoBooth.repo.CountdownTimerOption
import ca.stefanm.ibus.gui.apps.photoBooth.repo.FakeCameraRepository
import ca.stefanm.ibus.gui.apps.photoBooth.repo.KameraCameraRepository
import ca.stefanm.ibus.gui.apps.photoBooth.repo.V4l2CameraTools
import ca.stefanm.ibus.gui.docs.PhotoBoothScreenDocPartition
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import javax.imageio.ImageIO

internal class PhotoBoothTest {

    @Test
    fun `enumerateCaptureDevices filters out V4L2 metadata nodes and cleans UVC duplicate names`() {
        val root = Files.createTempDirectory("v4l2-enum-test").toFile()
        try {
            val sysDir = File(root, "sys").apply { mkdirs() }
            val devDir = File(root, "dev").apply { mkdirs() }

            fun addNode(num: Int, name: String, index: Int) {
                File(devDir, "video$num").writeText("")
                val sysNode = File(sysDir, "video$num").apply { mkdirs() }
                File(sysNode, "name").writeText("$name\n")
                File(sysNode, "index").writeText("$index\n")
            }

            addNode(0, "Integrated Camera: Integrated C", index = 0)
            addNode(1, "Integrated Camera: Integrated C", index = 1) // metadata node
            addNode(2, "Integrated Camera: Integrated I", index = 0)
            addNode(3, "Integrated Camera: Integrated I", index = 1) // metadata node

            val devices = V4l2CameraTools.enumerateCaptureDevices(sysVideoDir = sysDir, devDir = devDir)
            assertEquals(2, devices.size)
            assertEquals(File(devDir, "video0").absolutePath, devices[0].path)
            assertEquals("Integrated Camera", devices[0].name)
            assertEquals(File(devDir, "video2").absolutePath, devices[1].path)
            assertEquals("Integrated Camera (video2)", devices[1].name)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `generatePhotoFile avoids collisions and latestPhotoInDirectory picks newest image`() {
        val dir = Files.createTempDirectory("photobooth-files-test").toFile()
        try {
            assertNull(V4l2CameraTools.latestPhotoInDirectory(dir))

            val ts = LocalDateTime.of(2026, 12, 22, 14, 30, 5)
            val first = V4l2CameraTools.generatePhotoFile(dir, now = ts)
            assertEquals("IMG_20261222_143005.jpg", first.name)
            first.writeBytes(byteArrayOf(1, 2, 3))
            first.setLastModified(1_000L)

            val second = V4l2CameraTools.generatePhotoFile(dir, now = ts)
            assertEquals("IMG_20261222_143005_2.jpg", second.name)
            second.writeBytes(byteArrayOf(4, 5, 6))
            second.setLastModified(2_000L)

            val burst = V4l2CameraTools.generatePhotoFile(dir, now = ts, burstIndex = 3)
            assertEquals("IMG_20261222_143005_3.jpg", burst.name)

            // Non-image files are ignored by latestPhotoInDirectory.
            File(dir, "notes.txt").apply {
                writeText("ignore")
                setLastModified(9_999L)
            }
            assertEquals(second, V4l2CameraTools.latestPhotoInDirectory(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `applyAutoFocusAndExposure and triggerRefocus handle v4l2-ctl present and missing`() {
        val missingRes = V4l2CameraTools.applyAutoFocusAndExposure("/dev/video0") { -1 }
        assertFalse(missingRes.toolAvailable)
        assertFalse(missingRes.autoFocusApplied)
        assertFalse(V4l2CameraTools.triggerRefocus("/dev/video0") { -1 })

        val invoked = mutableListOf<String>()
        val okRes = V4l2CameraTools.applyAutoFocusAndExposure("/dev/video0") { cmd ->
            invoked.add(cmd.joinToString(" "))
            when {
                cmd.contains("--version") -> 0
                cmd.any { it.contains("focus_automatic_continuous=1") } -> 0
                cmd.any { it.contains("auto_exposure=3") } -> 0
                cmd.any { it.contains("white_balance_automatic=1") } -> 0
                else -> 1
            }
        }
        assertTrue(okRes.toolAvailable)
        assertTrue(okRes.autoFocusApplied)
        assertTrue(okRes.autoExposureApplied)
        assertTrue(okRes.autoWhiteBalanceApplied)

        assertTrue(
            V4l2CameraTools.triggerRefocus("/dev/video0") { cmd ->
                if (cmd.contains("--version") || cmd.any { it.contains("auto_focus_start=1") }) 0 else 1
            }
        )
    }

    @Test
    fun `FakeCameraRepository streams preview captures valid JPEG and handles NoCamera`() = runBlocking {
        val tempDir = Files.createTempDirectory("fake-camera-test").toFile()
        val repo = FakeCameraRepository(SilentLogger)
        try {
            assertTrue(repo.hasAnyCamera())
            assertEquals(2, repo.listDevices().size)

            repo.startPreview(resolution = CameraResolutionPreset.SD_640X480, mirror = true)
            assertTrue(repo.sessionState.value is CameraSessionState.Streaming)
            assertNotNull(repo.previewFrame.value)
            assertTrue(repo.mirrorPreview.value)

            val outFile = File(tempDir, "shot.jpg")
            val result = repo.capturePhoto(outFile)
            assertTrue(result.isSuccess)
            assertTrue(outFile.isFile && outFile.length() > 1_000L)
            val decoded = ImageIO.read(outFile)
            assertNotNull(decoded)
            assertEquals(640, decoded.width)
            assertEquals(480, decoded.height)

            repo.stopPreview()
            assertEquals(CameraSessionState.Idle, repo.sessionState.value)
            assertNull(repo.previewFrame.value)

            repo.simulatedNoCamera = true
            assertFalse(repo.hasAnyCamera())
            repo.startPreview()
            assertTrue(repo.sessionState.value is CameraSessionState.NoCamera)
        } finally {
            repo.stopPreview()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `timer burst and resolution options cycle cleanly and PhotoBoothScreen is AutoDiscovered`() {
        assertEquals(CountdownTimerOption.SEC_3, CountdownTimerOption.OFF.next())
        assertEquals(CountdownTimerOption.OFF, CountdownTimerOption.SEC_10.next())
        assertEquals(BurstModeOption.BURST_3, BurstModeOption.SINGLE.next())
        assertEquals(BurstModeOption.SINGLE, BurstModeOption.BURST_4.next())
        assertEquals(CameraResolutionPreset.HD_1280X720, CameraResolutionPreset.SD_640X480.next())

        val clazz = PhotoBoothScreen::class.java
        assertNotNull(clazz.getAnnotation(ScreenDoc::class.java))
        assertNotNull(clazz.getAnnotation(ScreenDoc.AllowsGoBack::class.java))
        assertNotNull(clazz.getAnnotation(PhotoBoothScreenDocPartition::class.java))
        assertTrue(clazz in AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses())
    }

    @Test
    fun `KameraCameraRepository live webcam smoke test when PHOTO_BOOTH_TEST_REAL_CAMERA=1`() = runBlocking {
        assumeTrue(
            "Set PHOTO_BOOTH_TEST_REAL_CAMERA=1 to run hardware V4L2 webcam test",
            System.getenv("PHOTO_BOOTH_TEST_REAL_CAMERA") == "1",
        )
        val devices = V4l2CameraTools.enumerateCaptureDevices()
        assertTrue("Expected at least one /dev/video* capture device", devices.isNotEmpty())

        val tempDir = Files.createTempDirectory("kamera-live-test").toFile()
        val repo = KameraCameraRepository(
            initialResolution = CameraResolutionPreset.SD_640X480,
            initialMirror = false,
            preferredDevicePathProvider = { "" },
            logger = SilentLogger,
        )
        try {
            repo.startPreview(
                devicePath = devices.first().path,
                resolution = CameraResolutionPreset.SD_640X480,
                mirror = false,
            )
            assertTrue(
                "Expected Streaming state, got ${repo.sessionState.value}",
                repo.sessionState.value is CameraSessionState.Streaming,
            )

            // Wait up to 6 seconds for the webcam to deliver its first decoded preview frame.
            val deadline = System.currentTimeMillis() + 6_000L
            while (repo.previewFrame.value == null && System.currentTimeMillis() < deadline) {
                delay(100L)
            }
            assertNotNull("Expected live webcam preview frame from ${devices.first().path}", repo.previewFrame.value)

            val outFile = File(tempDir, "live_webcam_capture.jpg")
            val cap = repo.capturePhoto(outFile)
            assertTrue("Expected capturePhoto success, got $cap", cap.isSuccess)
            assertTrue("Expected non-empty JPEG", outFile.isFile && outFile.length() > 1_000L)
            val img = ImageIO.read(outFile)
            assertNotNull("Expected ImageIO-decodable JPEG", img)
            assertTrue("Expected positive dimensions, got ${img.width}x${img.height}", img.width > 0 && img.height > 0)

            assertTrue(repo.triggerRefocus().isSuccess)
        } finally {
            repo.stopPreview()
            tempDir.deleteRecursively()
        }
        assertEquals(CameraSessionState.Idle, repo.sessionState.value)
        assertNull(repo.previewFrame.value)
    }
}
