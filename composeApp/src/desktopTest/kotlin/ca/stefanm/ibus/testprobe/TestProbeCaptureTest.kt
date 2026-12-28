package ca.stefanm.ibus.testprobe

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorInfo
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class TestProbeCaptureTest {

    @Test
    fun parsesCaptureModeWithSkiaDefaultAndAliases() {
        assertEquals(TestProbe.CaptureMode.SKIA, TestProbe.CaptureMode.parse(null))
        assertEquals(TestProbe.CaptureMode.SKIA, TestProbe.CaptureMode.parse(""))
        assertEquals(TestProbe.CaptureMode.SKIA, TestProbe.CaptureMode.parse("   "))
        assertEquals(TestProbe.CaptureMode.SKIA, TestProbe.CaptureMode.parse("skia"))
        assertEquals(TestProbe.CaptureMode.SKIA, TestProbe.CaptureMode.parse("SKIA"))
        assertEquals(TestProbe.CaptureMode.SKIA, TestProbe.CaptureMode.parse("skiaLayer"))

        assertEquals(TestProbe.CaptureMode.X11, TestProbe.CaptureMode.parse("x11"))
        assertEquals(TestProbe.CaptureMode.X11, TestProbe.CaptureMode.parse("X11"))
        assertEquals(TestProbe.CaptureMode.X11, TestProbe.CaptureMode.parse("xvfb"))
        assertEquals(TestProbe.CaptureMode.X11, TestProbe.CaptureMode.parse("robot"))

        assertThrows(IllegalStateException::class.java) {
            TestProbe.CaptureMode.parse("wayland")
        }
    }

    private fun solidSkiaBitmap(width: Int, height: Int, argb: Int): Bitmap {
        val bmp = Bitmap()
        bmp.setImageInfo(
            ImageInfo(
                ColorInfo(ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB),
                width,
                height,
            )
        )
        bmp.allocN32Pixels(width, height)
        Canvas(bmp).clear(argb)
        bmp.setImmutable()
        return bmp
    }

    @Test
    fun bitmapToOwnedBufferedImageSurvivesBitmapCloseEncodesPngAndNormalizesHiDpi() {
        val argb = (0xFF shl 24) or (0x12 shl 16) or (0x34 shl 8) or 0x56

        // 1x display: 400x234 -> 400x234
        val oneX = TestProbe.bitmapToOwnedBufferedImage(
            bitmap = solidSkiaBitmap(400, 234, argb),
            targetWidth = 400,
            targetHeight = 234,
        )
        assertEquals(400, oneX.width)
        assertEquals(234, oneX.height)
        val png1 = ByteArrayOutputStream().also { assertTrue(ImageIO.write(oneX, "png", it)) }.toByteArray()
        assertTrue(png1.size > 100)
        val decoded1 = ImageIO.read(ByteArrayInputStream(png1))
        val c1 = Color(decoded1.getRGB(200, 117))
        assertEquals(0x12, c1.red)
        assertEquals(0x34, c1.green)
        assertEquals(0x56, c1.blue)

        // 2x HiDPI backing bitmap: 800x468 -> 400x234 logical
        val twoX = TestProbe.bitmapToOwnedBufferedImage(
            bitmap = solidSkiaBitmap(800, 468, argb),
            targetWidth = 400,
            targetHeight = 234,
        )
        assertEquals(400, twoX.width)
        assertEquals(234, twoX.height)
        val png2 = ByteArrayOutputStream().also { assertTrue(ImageIO.write(twoX, "png", it)) }.toByteArray()
        val decoded2 = ImageIO.read(ByteArrayInputStream(png2))
        val c2 = Color(decoded2.getRGB(200, 117))
        assertEquals(0x12, c2.red)
        assertEquals(0x34, c2.green)
        assertEquals(0x56, c2.blue)
    }
}
