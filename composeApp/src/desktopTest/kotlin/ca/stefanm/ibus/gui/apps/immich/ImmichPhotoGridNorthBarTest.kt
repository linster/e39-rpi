package ca.stefanm.ibus.gui.apps.immich

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import javax.inject.Provider

@OptIn(ExperimentalTestApi::class)
class ImmichPhotoGridNorthBarTest {

    private fun newKnobService(inputFlow: MutableSharedFlow<InputEvent>): KnobListenerService {
        lateinit var knobService: KnobListenerService
        val identifier = KnobListenerServiceIdentifier(
            Provider { knobService },
            Provider { knobService },
            Provider { knobService },
        )
        knobService = KnobListenerService(inputFlow, identifier, SilentLogger)
        return knobService
    }

    @Test
    fun `ImmichGridNorthBar places Next at index 0 so repeated knob presses always advance pages`() = runComposeUiTest {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        val knobService = newKnobService(inputFlow)

        var page by mutableIntStateOf(1)
        var menuClicks = 0

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                // Mirrors ImmichPhotoGridScreen's key(params, page, loadState) which resets knob focus to index 0
                key(page) {
                    val knobState = KnobObserverBuilderState.setupListener(knobService, SilentLogger, "immichGridTest")
                    ImmichGridNorthBar(
                        knobState = knobState,
                        titleLabel = "Photos · Pg $page",
                        showPaging = true,
                        onPreviousClicked = { page = (page - 1).coerceAtLeast(1) },
                        onNextClicked = { page += 1 },
                        onMenuClicked = { menuClicks += 1 },
                    )
                }
            }
        }

        waitForIdle()
        // Knob index 0 is Next (⏵): clicking advances 1 -> 2 -> 3 without turning the knob
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(2, page)

        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(3, page)

        // Knob index 1 is Previous (⏴): turning right once and pressing steps back 3 -> 2
        inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(2, page)

        // After page change reset focus back to 0, turning right twice reaches Menu (index 2)
        repeat(2) {
            inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        }
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(1, menuClicks)
    }

    @Test
    fun `ImmichGridNorthBar without paging places Menu at knob index 0`() = runComposeUiTest {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        val knobService = newKnobService(inputFlow)

        var menuClicks = 0

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                val knobState = KnobObserverBuilderState.setupListener(knobService, SilentLogger, "immichAlbumTest")
                ImmichGridNorthBar(
                    knobState = knobState,
                    titleLabel = "Road Trip",
                    showPaging = false,
                    onPreviousClicked = {},
                    onNextClicked = {},
                    onMenuClicked = { menuClicks += 1 },
                )
            }
        }

        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(1, menuClicks)
    }
}
