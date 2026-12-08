package ca.stefanm.ibus.gui.apps.music.views

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.apps.music.repo.FakeMpdRepository
import ca.stefanm.ibus.gui.apps.music.repo.MpdConnectionState
import ca.stefanm.ibus.gui.apps.music.repo.MpdPlaybackState
import ca.stefanm.ibus.gui.apps.music.repo.MpdSettings
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.inject.Provider

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class MusicLibraryAndSettingsTest {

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
    fun `loadLocation drills down Artists to Albums to Tracks using FakeMpdRepository`() = runBlocking {
        val repo = FakeMpdRepository()

        val artists = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Artists)
        val artistLabels = artists.rows.map { it.label }
        assertEquals(listOf("Boards of Canada", "Daft Punk", "Kraftwerk"), artistLabels)

        val albums = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Albums(artist = "Daft Punk"))
        assertEquals(listOf("Discovery", "Random Access Memories"), albums.rows.map { it.label })

        val tracks = MusicLibraryScreen.loadLocation(
            repo,
            LibraryLocation.AlbumTracks(artist = "Daft Punk", album = "Discovery"),
        )
        assertEquals(
            listOf("1. One More Time", "2. Aerodynamic", "3. Digital Love"),
            tracks.rows.map { it.label },
        )
        assertEquals(3, tracks.playableUris.size)
    }

    @Test
    fun `loadLocation browses folders and saved playlists using FakeMpdRepository`() = runBlocking {
        val repo = FakeMpdRepository()

        val rootFolder = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Folder(""))
        assertEquals(listOf("[DIR] USB"), rootFolder.rows.map { it.label })

        val discoveryFolder = MusicLibraryScreen.loadLocation(
            repo,
            LibraryLocation.Folder("USB/Daft Punk/Discovery"),
        )
        assertEquals(3, discoveryFolder.rows.size)
        assertTrue(discoveryFolder.rows.all { it is LibraryRow.SongRow })
        assertEquals("1. One More Time — Daft Punk", discoveryFolder.rows.first().label)

        // Save a playlist and verify Playlists -> PlaylistTracks loading
        repo.replaceQueueAndPlay(discoveryFolder.playableUris)
        repo.savePlaylist("Autobahn Mix")

        val playlists = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Playlists)
        assertTrue(playlists.rows.any { it.label == "Autobahn Mix" })

        val playlistTracks = MusicLibraryScreen.loadLocation(repo, LibraryLocation.PlaylistTracks("Autobahn Mix"))
        assertEquals(3, playlistTracks.rows.size)
        assertEquals(discoveryFolder.playableUris, playlistTracks.playableUris)
    }

    @Test
    fun `MusicLibraryScreenContent renders root modes, Play All toolbar, and disconnected banner`() = runComposeUiTest {
        val actions = mutableListOf<String>()
        val selectedRows = mutableListOf<LibraryRow>()
        val tracks = FakeMpdRepository.SAMPLE_LIBRARY.take(2)
        val songRows = tracks.mapIndexed { i, song ->
            LibraryRow.SongRow(
                label = MusicLibraryScreen.formatTrackRow(song, includeArtist = false),
                song = song,
                contextSongs = tracks,
                indexInContext = i,
            )
        }

        setContent {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlueDoubledPixels) {
                MusicLibraryScreenContent(
                    knobState = testKnobState(),
                    logger = silentLogger,
                    connectionState = MpdConnectionState.Disconnected("Connection refused"),
                    location = LibraryLocation.AlbumTracks("Daft Punk", "Discovery"),
                    loadState = LibraryLoadResult(rows = songRows, playableUris = tracks.map { it.file }),
                    onBack = { actions.add("back") },
                    onPlayAll = { actions.add("playAll") },
                    onAddAll = { actions.add("addAll") },
                    onRefresh = { actions.add("refresh") },
                    onRescan = { actions.add("rescan") },
                    onRowSelected = { selectedRows.add(it) },
                )
            }
        }

        onNodeWithText("DISCOVERY").assertIsDisplayed()
        onNodeWithText("MPD disconnected: Connection refused").assertIsDisplayed()
        onNodeWithText("Back").assertIsDisplayed().performClick()
        onNodeWithText("Play All").assertIsDisplayed().performClick()
        onNodeWithText("+ Queue").assertIsDisplayed().performClick()
        onNodeWithText("1. One More Time").assertIsDisplayed().performClick()

        assertEquals(listOf("back", "playAll", "addAll"), actions)
        assertEquals(listOf(songRows.first()), selectedRows)
    }

    @Test
    fun `MusicSettingsScreenContent shows connection state and triggers all settings callbacks`() = runComposeUiTest {
        val actions = mutableListOf<String>()
        setContent {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlueDoubledPixels) {
                MusicSettingsScreenContent(
                    knobState = testKnobState(),
                    settings = MpdSettings(host = "192.168.1.50", port = 6600, password = "secret"),
                    connectionState = MpdConnectionState.Connected("0.23.5"),
                    playbackState = MpdPlaybackState(updatingDb = true),
                    onGoBack = { actions.add("back") },
                    onSetHost = { actions.add("host") },
                    onSetPort = { actions.add("port") },
                    onSetPassword = { actions.add("password") },
                    onRescanLibrary = { actions.add("rescan") },
                    onReconnect = { actions.add("reconnect") },
                    onAudioFocus = { actions.add("audioFocus") },
                    onResetDefaults = { actions.add("reset") },
                )
            }
        }

        onNodeWithText("MUSIC SETTINGS").assertIsDisplayed()
        onNodeWithText("Server: 192.168.1.50:6600 (password set)").assertIsDisplayed()
        onNodeWithText("Status: connected (MPD 0.23.5) (scanning...)").assertIsDisplayed()

        onNodeWithText("Go Back").assertIsDisplayed().performClick()
        onNodeWithText("Set Host...").assertIsDisplayed().performClick()
        onNodeWithText("Set Port...").assertIsDisplayed().performClick()
        onNodeWithText("Set Password...").assertIsDisplayed().performClick()
        onNodeWithText("Rescan Library").assertIsDisplayed().performClick()
        onNodeWithText("Reconnect").assertIsDisplayed().performClick()
        onNodeWithText("Set Audio Focus").assertIsDisplayed().performClick()
        onNodeWithText("Reset Defaults").assertIsDisplayed().performClick()

        assertEquals(
            listOf("back", "host", "port", "password", "rescan", "reconnect", "audioFocus", "reset"),
            actions,
        )
    }
}
