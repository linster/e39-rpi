package ca.stefanm.ibus.gui.apps.music.views

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.apps.music.repo.MpdConnectionState
import ca.stefanm.ibus.gui.apps.music.repo.MpdPlaybackState
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.mpd.MpdPlayState
import ca.stefanm.mpd.MpdSingleMode
import ca.stefanm.mpd.MpdSong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import javax.inject.Provider

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class MusicPlayerScreensTest {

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
    fun `MusicPlayerScreen displays track info, badges, transport pictograms, and fires callbacks`() = runComposeUiTest {
        val actions = mutableListOf<String>()
        setContent {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlueDoubledPixels) {
                MusicPlayerScreenContent(
                    knobState = testKnobState(),
                    connectionState = MpdConnectionState.Connected("0.23.5"),
                    playbackState = MpdPlaybackState(
                        playState = MpdPlayState.PLAY,
                        currentSong = MpdSong(
                            file = "USB/01.flac",
                            title = "One More Time",
                            artist = "Daft Punk",
                            album = "Discovery",
                            durationSeconds = 320.0,
                        ),
                        elapsedSeconds = 72.0,
                        durationSeconds = 320.0,
                        volume = 75,
                        repeat = true,
                        random = true,
                        single = MpdSingleMode.OFF,
                    ),
                    queueSize = 4,
                    albumArt = null,
                    onOpenSeekSlider = { actions.add("seek") },
                    onPrev = { actions.add("prev") },
                    onTogglePlayPause = { actions.add("toggle") },
                    onStop = { actions.add("stop") },
                    onNext = { actions.add("next") },
                    onGoBack = { actions.add("back") },
                    onOpenQueue = { actions.add("queue") },
                    onOpenLibrary = { actions.add("library") },
                    onOpenOptions = { actions.add("options") },
                )
            }
        }

        onNodeWithText("MUSIC PLAYER").assertIsDisplayed()
        onNodeWithText("One More Time").assertIsDisplayed()
        onNodeWithText("Daft Punk").assertIsDisplayed()
        onNodeWithText("Discovery").assertIsDisplayed()
        onNodeWithText("VOL 75%  ·  RPT  ·  RND").assertIsDisplayed()
        onNodeWithText("01:12").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Prev").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Pause").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Stop").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Next").assertIsDisplayed().performClick()
        onNodeWithText("Go Back").assertIsDisplayed().performClick()
        onNodeWithText("Queue (4)").assertIsDisplayed().performClick()
        onNodeWithText("Library").assertIsDisplayed().performClick()
        onNodeWithText("Options...").assertIsDisplayed().performClick()

        assertEquals(
            listOf("seek", "prev", "toggle", "stop", "next", "back", "queue", "library", "options"),
            actions,
        )
    }

    @Test
    fun `MusicPlayerScreen displays disconnected status banner`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlueDoubledPixels) {
                MusicPlayerScreenContent(
                    knobState = testKnobState(),
                    connectionState = MpdConnectionState.Disconnected("Connection refused"),
                    playbackState = MpdPlaybackState(),
                    queueSize = 0,
                    albumArt = null,
                    onOpenSeekSlider = {},
                    onPrev = {},
                    onTogglePlayPause = {},
                    onStop = {},
                    onNext = {},
                    onGoBack = {},
                    onOpenQueue = {},
                    onOpenLibrary = {},
                    onOpenOptions = {},
                )
            }
        }

        onNodeWithText("MPD disconnected: Connection refused").assertIsDisplayed()
        onNodeWithText("Nothing Playing").assertIsDisplayed()
    }

    @Test
    fun `MusicQueueScreen displays empty state and highlights playing track`() = runComposeUiTest {
        val selected = mutableListOf<MpdSong>()
        val tracks = listOf(
            MpdSong(file = "USB/01.flac", title = "One More Time", artist = "Daft Punk", pos = 0, id = 10),
            MpdSong(file = "USB/02.flac", title = "Aerodynamic", artist = "Daft Punk", pos = 1, id = 11),
        )
        setContent {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlueDoubledPixels) {
                MusicQueueScreenContent(
                    knobState = testKnobState(),
                    logger = silentLogger,
                    queue = tracks,
                    currentSongId = 11,
                    onGoBack = {},
                    onClearQueue = {},
                    onSavePlaylist = {},
                    onSongSelected = { selected.add(it) },
                )
            }
        }

        onNodeWithText("QUEUE (2)").assertIsDisplayed()
        onNodeWithText("1. One More Time — Daft Punk").assertIsDisplayed()
        onNodeWithText("> 2. Aerodynamic — Daft Punk").assertIsDisplayed().performClick()
        assertEquals(listOf(tracks[1]), selected)
    }
}
