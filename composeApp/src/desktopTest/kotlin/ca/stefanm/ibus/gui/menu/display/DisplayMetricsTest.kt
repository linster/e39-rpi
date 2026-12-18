package ca.stefanm.ibus.gui.menu.display

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.configuration.E39Config
import com.uchuhimo.konf.Config
import com.uchuhimo.konf.source.hocon
import com.uchuhimo.konf.source.hocon.toHocon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

internal class DisplayMetricsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveAllTargetPresetsOnDesktopWithDevZoom() {
        val e39 = DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234, devZoom = 2.0f, isKiosk = false)
        assertEquals(400, e39.targetWidthPx)
        assertEquals(234, e39.targetHeightPx)
        assertEquals(1.0f, e39.uiScale, 0.001f)
        assertEquals(2.0f, e39.devZoom, 0.001f)
        assertEquals(DpSize(800.dp, 468.dp), e39.windowSize)
        assertEquals(DpSize(400.dp, 234.dp), e39.logicalSize)
        assertEquals(2.0f, e39.effectiveDensityScale, 0.001f)
        assertEquals(DisplayLayoutClass.STANDARD, e39.layoutClass)

        val volvo = DisplayMetrics.resolve(DisplayProfile.VOLVO_P2, 400 to 234, devZoom = 1.0f, isKiosk = false)
        assertEquals(800, volvo.targetWidthPx)
        assertEquals(480, volvo.targetHeightPx)
        assertEquals(2.0f, volvo.uiScale, 0.001f)
        assertEquals(DpSize(800.dp, 480.dp), volvo.windowSize)
        assertEquals(DpSize(400.dp, 240.dp), volvo.logicalSize)
        assertEquals(DisplayLayoutClass.STANDARD, volvo.layoutClass)

        val cardputer = DisplayMetrics.resolve(DisplayProfile.CARDPUTER_ZERO, 400 to 234, devZoom = 2.0f, isKiosk = false)
        assertEquals(320, cardputer.targetWidthPx)
        assertEquals(170, cardputer.targetHeightPx)
        assertEquals(0.75f, cardputer.uiScale, 0.001f)
        assertEquals(DpSize(640.dp, 340.dp), cardputer.windowSize)
        assertEquals(1.5f, cardputer.effectiveDensityScale, 0.001f)
        assertEquals(DisplayLayoutClass.COMPACT, cardputer.layoutClass)

        val hdmi720 = DisplayMetrics.resolve(DisplayProfile.HDMI_720P, 400 to 234, devZoom = 1.0f, isKiosk = false)
        assertEquals(1280, hdmi720.targetWidthPx)
        assertEquals(720, hdmi720.targetHeightPx)
        assertEquals(2.5f, hdmi720.uiScale, 0.001f)
        assertEquals(DisplayLayoutClass.WIDE, hdmi720.layoutClass)

        val hdmi1080 = DisplayMetrics.resolve(DisplayProfile.HDMI_1080P, 400 to 234, devZoom = 1.0f, isKiosk = false)
        assertEquals(1920, hdmi1080.targetWidthPx)
        assertEquals(1080, hdmi1080.targetHeightPx)
        assertEquals(3.0f, hdmi1080.uiScale, 0.001f)
        assertEquals(DisplayLayoutClass.WIDE, hdmi1080.layoutClass)

        val surfaceRt = DisplayMetrics.resolve(DisplayProfile.SURFACE_RT, 400 to 234, devZoom = 0.75f, isKiosk = false)
        assertEquals(1366, surfaceRt.targetWidthPx)
        assertEquals(768, surfaceRt.targetHeightPx)
        assertEquals(2.5f, surfaceRt.uiScale, 0.001f)
        assertEquals(0.75f, surfaceRt.devZoom, 0.001f)
        assertEquals(DisplayLayoutClass.WIDE, surfaceRt.layoutClass)
    }

    @Test
    fun kioskModeIgnoresDevZoomAndAutoScalesFromActualScreen() {
        // CardputerZero on its 320x170 LCD
        val lcd = DisplayMetrics.resolve(
            profile = DisplayProfile.CARDPUTER_ZERO,
            customSize = 320 to 170,
            devZoom = 2.0f,
            isKiosk = true,
            actualScreenPx = 320 to 170,
        )
        assertEquals(1.0f, lcd.devZoom, 0.001f)
        assertEquals(0.75f, lcd.uiScale, 0.001f)
        assertEquals(DisplayLayoutClass.COMPACT, lcd.layoutClass)

        // Same CardputerZero after HDMI hotplug restarts X at 1920x1080
        val hdmi = DisplayMetrics.resolve(
            profile = DisplayProfile.CARDPUTER_ZERO,
            customSize = 320 to 170,
            devZoom = 2.0f,
            isKiosk = true,
            actualScreenPx = 1920 to 1080,
        )
        assertEquals(1920, hdmi.targetWidthPx)
        assertEquals(1080, hdmi.targetHeightPx)
        assertEquals(1.0f, hdmi.devZoom, 0.001f)
        assertEquals(4.0f, hdmi.uiScale, 0.001f)
        assertEquals(DisplayLayoutClass.WIDE, hdmi.layoutClass)

        // Existing E39 400x234 Pi/QEMU and VolvoP2 800x480
        assertEquals(1.0f, DisplayMetrics.autoUiScale(400, 234), 0.001f)
        assertEquals(2.0f, DisplayMetrics.autoUiScale(800, 480), 0.001f)
        assertEquals(3.0f, DisplayMetrics.autoUiScale(1280, 720), 0.001f)
    }

    @Test
    fun legacyConfigDefaultsPreserveCustomHmiWindowSize() {
        val file = File(tempFolder.root, "config.conf")
        file.writeText(
            """
            e39Config {
                windowManagerConfig {
                    HmiWindowSize {
                        first = 800
                        second = 468
                    }
                }
            }
            """.trimIndent()
        )
        val config = Config { addSpec(E39Config) }.from.hocon.file(file)
        val repo = DisplayMetricsRepository(config, file) { false }

        assertEquals(DisplayProfile.CUSTOM, repo.metrics.value.profile)
        assertEquals(DpSize(800.dp, 468.dp), repo.metrics.value.windowSize)
        assertEquals(1.0f, repo.metrics.value.devZoom, 0.001f)
        assertFalse(repo.hasUnsavedPreview)
    }

    @Test
    fun previewRevertAndSaveToConfigRoundTripsThroughHoconFile() {
        val file = File(tempFolder.root, "config.conf")
        val config = Config { addSpec(E39Config) }.from.hocon.file(file, optional = true)
        config.toHocon.toFile(file)
        config.afterSet { _, _ -> config.toHocon.toFile(file) }

        val repo = DisplayMetricsRepository(config, file) { false }

        // Preview does not write to config.conf.
        repo.setPreview(profile = DisplayProfile.CARDPUTER_ZERO, devZoom = 2.0f)
        assertTrue(repo.hasUnsavedPreview)
        assertEquals(DpSize(640.dp, 340.dp), repo.metrics.value.windowSize)
        val onDiskBeforeSave = Config { addSpec(E39Config) }.from.hocon.file(file)
        assertEquals("CUSTOM", onDiskBeforeSave[E39Config.WindowManagerConfig.displayProfile])
        assertEquals(1.0f, onDiskBeforeSave[E39Config.WindowManagerConfig.devZoom], 0.001f)

        // Revert restores saved config.
        repo.clearPreview()
        assertFalse(repo.hasUnsavedPreview)
        assertEquals(DisplayProfile.CUSTOM, repo.metrics.value.profile)

        // Preview again and click "Save to config" -> persists to disk and reloads cleanly.
        repo.setPreview(profile = DisplayProfile.VOLVO_P2, devZoom = 1.5f)
        repo.saveCurrentToConfig()
        assertFalse(repo.hasUnsavedPreview)
        assertEquals(DpSize(1200.dp, 720.dp), repo.metrics.value.windowSize)

        val reloadedConfig = Config { addSpec(E39Config) }.from.hocon.file(file)
        val reloadedRepo = DisplayMetricsRepository(reloadedConfig, file) { false }
        assertEquals(DisplayProfile.VOLVO_P2, reloadedRepo.savedSettings.value.profile)
        assertEquals(800 to 480, reloadedRepo.savedSettings.value.customSize)
        assertEquals(1.5f, reloadedRepo.savedSettings.value.devZoom, 0.001f)
        assertEquals(DpSize(1200.dp, 720.dp), reloadedRepo.metrics.value.windowSize)
    }
}
