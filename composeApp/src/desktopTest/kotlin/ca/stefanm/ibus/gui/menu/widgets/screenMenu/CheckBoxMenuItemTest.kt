@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.menu.widgets.screenMenu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.inject.Provider

internal class CheckBoxMenuItemTest {

    @Test
    fun checkBoxMenuItemUsesCheckMarkGlyphsAndRendersCleanly() {
        val checked = CheckBoxMenuItem("Notify About New Mail", isChecked = true, onCheckChanged = {})
        val unchecked = CheckBoxMenuItem("Notify About New Mail", isChecked = false, onCheckChanged = {})

        assertEquals(" ${TextMenuItem.CHECKBOX_CHECKED} Notify About New Mail", checked.getLabel())
        assertEquals(" ${TextMenuItem.CHECKBOX_UNCHECKED} Notify About New Mail", unchecked.getLabel())

        lateinit var knob: KnobListenerService
        val id = KnobListenerServiceIdentifier(Provider { knob }, Provider { knob }, Provider { knob })
        knob = KnobListenerService(MutableSharedFlow(), id, SilentLogger)

        val outDir = File("build/ui-screenshots/pr-92")
        for ((tag, size) in listOf("e39-400x234" to (400 to 234), "cardputer-320x170" to (320 to 170))) {
            val (w, h) = size
            val outFile = File(outDir, "checkbox-menu-$tag.png")
            val bytes = ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) {
                CompositionLocalProvider(
                    ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                    MenuWindow.MenuWindowKnobListener provides knob,
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
                    ) {
                        SmoothScroll.MenuWindowSmoothScrollContext("CheckBoxTest_$tag").OneColumnSmoothScreen(
                            header = "Mail Settings",
                            prependGoBackEntry = true,
                            items = listOf(
                                checked,
                                CheckBoxMenuItem("Notify When Mail Is Sent or Fails", isChecked = true, onCheckChanged = {}),
                                unchecked,
                                CheckBoxMenuItem("Show completed", isChecked = false, onCheckChanged = {}),
                            ),
                        )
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
