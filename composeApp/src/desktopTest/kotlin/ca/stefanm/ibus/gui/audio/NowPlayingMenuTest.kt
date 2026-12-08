package ca.stefanm.ibus.gui.audio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import ca.stefanm.ibus.car.audio.nowPlayingReader.RadioTextFields
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.apps.music.repo.MpdPlaybackState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdPlayState
import ca.stefanm.mpd.MpdSong
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import javax.inject.Provider

@OptIn(ExperimentalTestApi::class)
class NowPlayingMenuTest {

    private val silentLogger = object : Logger {
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) {}
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    private fun testKnobState(): KnobObserverBuilderState {
        val events = MutableSharedFlow<InputEvent>()
        lateinit var service: KnobListenerService
        val id = KnobListenerServiceIdentifier(
            Provider { service },
            Provider { service },
            Provider { service },
        )
        service = KnobListenerService(events, id, silentLogger)
        return KnobObserverBuilderState(service, silentLogger)
    }

    @Test
    fun `formatDuration and seekSliderProgression handle edge cases`() {
        assertEquals("00:00", NowPlayingMenu.formatDuration(0.0))
        assertEquals("01:12", NowPlayingMenu.formatDuration(72.4))
        assertEquals("1:05:09", NowPlayingMenu.formatDuration(3909.0))

        assertNull(NowPlayingMenu.seekSliderProgression(0.0))
        assertEquals(0..45 step 1, NowPlayingMenu.seekSliderProgression(45.0))
        assertEquals(0..320 step 5, NowPlayingMenu.seekSliderProgression(320.0))
        assertEquals(0..1360 step 10, NowPlayingMenu.seekSliderProgression(1363.0))
    }

    @Test
    fun `hides middle MPD controls when MPD is stopped and keeps bottom menu`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlueDoubledPixels) {
                NowPlayingMenuContent(
                    knobState = testKnobState(),
                    radioHeader = RadioTextFields(t0 = "FM1", t5 = "CBC RADIO"),
                    mpdState = MpdPlaybackState(playState = MpdPlayState.STOP),
                    onOpenSeekSlider = {},
                    onPrev = {},
                    onTogglePlayPause = {},
                    onStop = {},
                    onNext = {},
                    onGoBack = {},
                    onOpenMusicPlayer = {},
                    onSetAudioFocus = {},
                )
            }
        }

        onNodeWithText("NOW PLAYING").assertIsDisplayed()
        onNodeWithText("Go Back").assertIsDisplayed()
        onNodeWithText("Music Player").assertIsDisplayed()
        onNodeWithText("Set Audio Focus").assertIsDisplayed()
        onNodeWithContentDescription("Prev").assertDoesNotExist()
        onNodeWithContentDescription("Pause").assertDoesNotExist()
        onNodeWithContentDescription("Next").assertDoesNotExist()
    }

    @Test
    fun `shows seek bar and MPD controls when MPD is playing and invokes callbacks`() = runComposeUiTest {
        val actions = mutableListOf<String>()
        setContent {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlueDoubledPixels) {
                NowPlayingMenuContent(
                    knobState = testKnobState(),
                    radioHeader = RadioTextFields(t0 = "AUX", t5 = "One More Time", t6 = "Daft Punk"),
                    mpdState = MpdPlaybackState(
                        playState = MpdPlayState.PLAY,
                        currentSong = MpdSong(file = "USB/01.flac", title = "One More Time", artist = "Daft Punk", durationSeconds = 320.0),
                        elapsedSeconds = 72.0,
                        durationSeconds = 320.0,
                    ),
                    onOpenSeekSlider = { actions.add("seek") },
                    onPrev = { actions.add("prev") },
                    onTogglePlayPause = { actions.add("toggle") },
                    onStop = { actions.add("stop") },
                    onNext = { actions.add("next") },
                    onGoBack = { actions.add("back") },
                    onOpenMusicPlayer = { actions.add("music") },
                    onSetAudioFocus = { actions.add("focus") },
                )
            }
        }

        onNodeWithText("01:12").assertIsDisplayed().performClick()
        onNodeWithText("05:20").assertIsDisplayed()
        onNodeWithContentDescription("Prev").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Pause").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Stop").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Next").assertIsDisplayed().performClick()
        onNodeWithText("Music Player").assertIsDisplayed().performClick()
        onNodeWithText("Set Audio Focus").assertIsDisplayed().performClick()
        onNodeWithText("Go Back").assertIsDisplayed().performClick()

        assertEquals(listOf("seek", "prev", "toggle", "stop", "next", "music", "focus", "back"), actions)
    }
}
