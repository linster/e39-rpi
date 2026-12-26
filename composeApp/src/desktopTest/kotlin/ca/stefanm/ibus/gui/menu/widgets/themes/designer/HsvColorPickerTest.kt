@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.menu.widgets.themes.designer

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
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeRepository
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeScheme
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.inject.Provider

internal class HsvColorPickerTest {

    @Test
    fun hsvRoundTripsRgbAndAlphaAccurately() {
        val samples = listOf(
            Color(0xFF1F3864),
            Color(0xFF522964),
            Color(0xFFAD6500),
            Color(0xFF005229),
            Color(0x80FFFFFF),
            Color(0xFF000000),
            Color(0xFFFFFFFF),
            Color(0xFF808080),
        )
        for (c in samples) {
            val hsv = Hsv.of(c)
            val back = hsv.toColor()
            assertEquals("red for $c", c.red, back.red, 1e-3F)
            assertEquals("green for $c", c.green, back.green, 1e-3F)
            assertEquals("blue for $c", c.blue, back.blue, 1e-3F)
            assertEquals("alpha for $c", c.alpha, back.alpha, 1e-3F)
        }

        // Negative / wrapped hue wraps into [0, 360)
        val wrapped = Hsv(-30F, 1F, 1F).toColor()
        val canonical = Hsv(330F, 1F, 1F).toColor()
        assertEquals(canonical.red, wrapped.red, 1e-4F)
        assertEquals(canonical.green, wrapped.green, 1e-4F)
        assertEquals(canonical.blue, wrapped.blue, 1e-4F)
    }

    @Test
    fun themeRepositoryHasAndDeletesCustomFileCleanly() {
        val dir = Files.createTempDirectory("theme-repo-delete").toFile()
        try {
            val repo = ThemeRepository(dir, SilentLogger, watch = false)
            assertFalse(repo.hasCustomFile("MyCustom"))

            val scheme = ThemeScheme("MyCustom", "My Custom", Themes.BmwBlue.colors)
            repo.save(scheme)
            assertTrue(repo.hasCustomFile("MyCustom"))
            assertTrue(repo.themes.value.any { it.configFileName == "MyCustom" })

            assertTrue(repo.deleteCustomFile("MyCustom"))
            assertFalse(repo.hasCustomFile("MyCustom"))
            assertFalse(repo.themes.value.any { it.configFileName == "MyCustom" })
            assertFalse(repo.deleteCustomFile("MyCustom"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rendersInkscapeStyleHsvGradientPickerAtE39AndCardputerResolutions() {
        val events = MutableSharedFlow<ca.stefanm.ibus.car.bordmonitor.input.InputEvent>()
        lateinit var mainKnob: KnobListenerService
        lateinit var mainAuxKnob: KnobListenerService
        lateinit var modalKnob: KnobListenerService
        val id = KnobListenerServiceIdentifier(
            main = Provider { mainKnob },
            mainAux = Provider { mainAuxKnob },
            modal = Provider { modalKnob },
        )
        mainKnob = KnobListenerService(events, id, SilentLogger)
        mainAuxKnob = KnobListenerService(events, id, SilentLogger)
        modalKnob = KnobListenerService(events, id, SilentLogger)

        val outDir = File("build/ui-screenshots/pr-87")
        for ((tag, size) in listOf("e39-400x234" to (400 to 234), "cardputer-320x170" to (320 to 170))) {
            val (w, h) = size
            val outFile = File(outDir, "hsv-picker-$tag.png")
            val bytes = ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) {
                CompositionLocalProvider(
                    ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                    MenuWindow.MenuWindowKnobListener provides modalKnob,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
                        ) {
                            BmwSingleLineHeader("THEME SELECTOR")
                        }
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(0.50f).fillMaxHeight())
                            Box(Modifier.weight(0.50f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                                HsvColorPickerPane(
                                    title = "Base Color",
                                    initialColor = Color(0xFF1F3864),
                                    currentColor = Color(0xFF522964),
                                    onColorChanged = {},
                                    onRequestHexKeyboard = { _, _ -> },
                                    onDone = {},
                                    contrastBackground = Color(0xFF1F3864),
                                    isLocked = false,
                                    onLockChanged = {},
                                )
                            }
                        }
                    }
                }
            }.use { scene ->
                scene.render()
                scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                    ?: error("Failed to render ${outFile.name}")
            }
            assertTrue(bytes.size > 512)
            outFile.parentFile?.mkdirs()
            outFile.writeBytes(bytes)
        }
    }
}
