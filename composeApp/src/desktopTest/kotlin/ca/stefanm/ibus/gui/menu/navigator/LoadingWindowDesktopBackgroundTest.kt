package ca.stefanm.ibus.gui.menu.navigator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory

class LoadingWindowDesktopBackgroundTest {

    private fun writeTempPng(dir: File, name: String, width: Int = 8, height: Int = 6): File {
        val file = File(dir, name)
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        ImageIO.write(img, "png", file)
        return file
    }

    @Test
    fun returnsNullOnDevLaptopEvenWhenEnabledAndFileExists() {
        val dir = createTempDirectory("loading-bg-test").toFile()
        try {
            val png = writeTempPng(dir, "splash.png")
            assertNull(
                loadKioskDesktopBackground(
                    isKiosk = false,
                    useDesktopBackground = true,
                    path = png.absolutePath,
                )
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun returnsNullWhenDisabledInKioskMode() {
        val dir = createTempDirectory("loading-bg-test").toFile()
        try {
            val png = writeTempPng(dir, "splash.png")
            assertNull(
                loadKioskDesktopBackground(
                    isKiosk = true,
                    useDesktopBackground = false,
                    path = png.absolutePath,
                )
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun loadsImageInKioskModeWhenEnabledAndFileExists() {
        val dir = createTempDirectory("loading-bg-test").toFile()
        try {
            val png = writeTempPng(dir, "splash.png", width = 16, height = 10)
            val bitmap = loadKioskDesktopBackground(
                isKiosk = true,
                useDesktopBackground = true,
                path = png.absolutePath,
            )
            assertNotNull(bitmap)
            assertEquals(16, bitmap!!.width)
            assertEquals(10, bitmap.height)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun returnsNullWhenFileMissingOrCorrupt() {
        val dir = createTempDirectory("loading-bg-test").toFile()
        try {
            assertNull(
                loadKioskDesktopBackground(
                    isKiosk = true,
                    useDesktopBackground = true,
                    path = File(dir, "does-not-exist.png").absolutePath,
                )
            )
            val corrupt = File(dir, "bad.png").apply { writeText("not a png") }
            assertNull(
                loadKioskDesktopBackground(
                    isKiosk = true,
                    useDesktopBackground = true,
                    path = corrupt.absolutePath,
                )
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}
