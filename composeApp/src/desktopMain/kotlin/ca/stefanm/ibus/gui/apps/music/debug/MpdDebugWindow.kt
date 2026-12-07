package ca.stefanm.ibus.gui.apps.music.debug

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.gui.apps.music.repo.MpdConnectionState
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.gui.apps.music.repo.MpdSettings
import ca.stefanm.ibus.gui.apps.music.repo.MpdSettingsRepository
import ca.stefanm.ibus.gui.debug.windows.NestingCard
import ca.stefanm.ibus.gui.debug.windows.NestingCardHeader
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.mpd.MpdDirectoryEntry
import ca.stefanm.mpd.MpdPlaylistSummary
import ca.stefanm.mpd.MpdSong
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug window for inspecting and exercising [MpdRepository] live against QEMU's or the Pi's MPD:
 * connection settings, playback & mixer controls, queue, directory/library/playlist browsing,
 * and a raw MPD command runner.
 */
class MpdDebugWindow @Inject constructor(
    private val settingsRepository: MpdSettingsRepository,
    private val mpdRepository: MpdRepository,
) : WindowManager.E39Window {

    override val tag: Any get() = this
    override val title: String = "Music (MPD) Debug"
    override val size: DpSize = DpSize(1400.dp, 950.dp)
    override val defaultPosition: WindowManager.E39Window.DefaultPosition
        get() = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable WindowScope.() -> Unit = {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(0.45f).verticalScroll(rememberScrollState())) {
                ConnectionPane()
                PlaybackPane()
                RawCommandPane()
            }
            Column(Modifier.weight(0.55f).verticalScroll(rememberScrollState())) {
                QueuePane()
                LibraryPane()
            }
        }
    }

    @Composable
    private fun ConnectionPane() {
        val settings = settingsRepository.settings.collectAsState().value
        val connState = mpdRepository.connectionState.collectAsState().value
        val scope = rememberCoroutineScope()

        var hostInput by remember(settings) { mutableStateOf(settings.host) }
        var portInput by remember(settings) { mutableStateOf(settings.port.toString()) }
        var passwordInput by remember(settings) { mutableStateOf(settings.password) }
        var statusMsg by remember { mutableStateOf<String?>(null) }

        NestingCard {
            NestingCardHeader("MPD Connection & Settings")
            val (stateText, stateColor) = when (connState) {
                is MpdConnectionState.Connected -> "Connected (MPD ${connState.serverVersion})" to Color(0xFF1B7A2B)
                is MpdConnectionState.Connecting -> "Connecting to ${settings.target}..." to Color(0xFFB56B00)
                is MpdConnectionState.Disconnected -> "Disconnected: ${connState.reason}" to Color.Red
            }
            Text(stateText, color = stateColor, fontWeight = FontWeight.Bold)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { hostInput = it },
                    label = { Text("Host") },
                    singleLine = true,
                    modifier = Modifier.weight(0.45f),
                )
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it },
                    label = { Text("Port") },
                    singleLine = true,
                    modifier = Modifier.weight(0.25f),
                )
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it },
                    label = { Text("Password") },
                    singleLine = true,
                    modifier = Modifier.weight(0.30f),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val port = portInput.toIntOrNull()
                    if (port == null || port !in 1..65535) {
                        statusMsg = "Invalid port: $portInput"
                    } else {
                        runCatching {
                            settingsRepository.update(MpdSettings(hostInput, port, passwordInput))
                        }.onSuccess {
                            statusMsg = "Saved ${hostInput.trim()}:$port"
                        }.onFailure {
                            statusMsg = "Error: ${it.message}"
                        }
                    }
                }) { Text("Save & Reconnect") }

                Button(onClick = {
                    settingsRepository.resetToDefaults()
                    statusMsg = "Reset to defaults"
                }) { Text("Reset") }

                Button(onClick = {
                    scope.launch {
                        statusMsg = mpdRepository.refresh().fold(
                            onSuccess = { "Refreshed" },
                            onFailure = { "Refresh failed: ${it.message}" },
                        )
                    }
                }) { Text("Refresh") }

                Button(onClick = {
                    scope.launch {
                        statusMsg = mpdRepository.updateDatabase().fold(
                            onSuccess = { "DB update job #$it started" },
                            onFailure = { "Update failed: ${it.message}" },
                        )
                    }
                }) { Text("Rescan DB") }
            }

            statusMsg?.let { Text(it, fontSize = 12.sp) }
        }
    }

    @Composable
    private fun PlaybackPane() {
        val pb = mpdRepository.playbackState.collectAsState().value
        val scope = rememberCoroutineScope()
        var lastError by remember { mutableStateOf<String?>(null) }

        fun runAction(block: suspend () -> Result<*>) {
            scope.launch {
                lastError = block().exceptionOrNull()?.message
            }
        }

        NestingCard {
            NestingCardHeader("Playback & Mixer")
            val song = pb.currentSong
            Text("State: ${pb.playState}  |  Elapsed: ${formatSeconds(pb.elapsedSeconds)} / ${formatSeconds(pb.durationSeconds)}")
            Text("Track: ${song?.displayTitle ?: "(none)"}")
            Text("Artist: ${song?.artist ?: "-"}  |  Album: ${song?.album ?: "-"}")
            song?.file?.let { Text("URI: $it", fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
            Text("Volume: ${pb.volume?.let { "$it%" } ?: "n/a"}  |  Repeat=${pb.repeat}  Random=${pb.random}  Single=${pb.single}  Consume=${pb.consume}")
            if (pb.updatingDb) Text("Updating database...", color = Color(0xFFB56B00))
            pb.error?.let { Text("MPD error: $it", color = Color.Red) }
            lastError?.let { Text("Action error: $it", color = Color.Red) }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { runAction { mpdRepository.previous() } }) { Text("Prev") }
                Button(onClick = { runAction { mpdRepository.togglePlayPause() } }) {
                    Text(if (pb.isPlaying) "Pause" else "Play")
                }
                Button(onClick = { runAction { mpdRepository.stop() } }) { Text("Stop") }
                Button(onClick = { runAction { mpdRepository.next() } }) { Text("Next") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { runAction { mpdRepository.adjustVolume(-10) } }) { Text("Vol -10") }
                Button(onClick = { runAction { mpdRepository.adjustVolume(+10) } }) { Text("Vol +10") }
                Button(onClick = { runAction { mpdRepository.toggleRepeat() } }) { Text("Repeat") }
                Button(onClick = { runAction { mpdRepository.toggleRandom() } }) { Text("Random") }
                Button(onClick = { runAction { mpdRepository.cycleSingle() } }) { Text("Single") }
                Button(onClick = { runAction { mpdRepository.toggleConsume() } }) { Text("Consume") }
            }
        }
    }

    @Composable
    private fun QueuePane() {
        val queue = mpdRepository.queue.collectAsState().value
        val currentId = mpdRepository.playbackState.collectAsState().value.currentSong?.id
        val scope = rememberCoroutineScope()

        NestingCard {
            NestingCardHeader("Queue (${queue.size} tracks)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch { mpdRepository.clearQueue() } }) { Text("Clear Queue") }
            }
            if (queue.isEmpty()) {
                Text("(queue is empty)")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    queue.forEach { song ->
                        val isCurrent = song.id != null && song.id == currentId
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                song.id?.let { id -> scope.launch { mpdRepository.playId(id) } }
                            },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${if (isCurrent) "▶ " else ""}${song.pos ?: "-"}. ${song.displayTitle}" +
                                    (song.artist?.let { " — $it" } ?: ""),
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            song.id?.let { id ->
                                Button(onClick = { scope.launch { mpdRepository.removeFromQueue(id) } }) {
                                    Text("Del")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun LibraryPane() {
        val scope = rememberCoroutineScope()
        var currentPath by remember { mutableStateOf("") }
        var entries by remember { mutableStateOf<List<MpdDirectoryEntry>>(emptyList()) }
        var playlists by remember { mutableStateOf<List<MpdPlaylistSummary>>(emptyList()) }
        var statusMsg by remember { mutableStateOf<String?>(null) }

        fun loadDir(path: String) {
            scope.launch {
                currentPath = path
                mpdRepository.listDirectory(path).fold(
                    onSuccess = { entries = it; statusMsg = "Loaded ${it.size} items in '/$path'" },
                    onFailure = { statusMsg = "lsinfo failed: ${it.message}" },
                )
            }
        }

        fun loadPlaylists() {
            scope.launch {
                mpdRepository.listPlaylists().fold(
                    onSuccess = { playlists = it; statusMsg = "Loaded ${it.size} playlists" },
                    onFailure = { statusMsg = "listPlaylists failed: ${it.message}" },
                )
            }
        }

        LaunchedEffect(Unit) {
            loadDir("")
            loadPlaylists()
        }

        NestingCard {
            NestingCardHeader("Library Browser (/$currentPath)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { loadDir("") }) { Text("Root") }
                if (currentPath.isNotEmpty()) {
                    Button(onClick = {
                        val parent = currentPath.substringBeforeLast('/', "")
                        loadDir(parent)
                    }) { Text("Up") }
                }
                Button(onClick = {
                    scope.launch {
                        mpdRepository.listAllSongs(currentPath).onSuccess { songs ->
                            val uris = songs.map { it.file }
                            statusMsg = mpdRepository.replaceQueueAndPlay(uris).fold(
                                onSuccess = { "Playing ${uris.size} tracks from '/$currentPath'" },
                                onFailure = { "Play folder failed: ${it.message}" },
                            )
                        }.onFailure { statusMsg = "listAllSongs failed: ${it.message}" }
                    }
                }) { Text("Play Folder") }
                Button(onClick = { loadPlaylists() }) { Text("Refresh Playlists") }
            }
            statusMsg?.let { Text(it, fontSize = 12.sp) }

            entries.forEach { entry ->
                when (entry) {
                    is MpdDirectoryEntry.Directory -> {
                        Row(
                            Modifier.fillMaxWidth().clickable { loadDir(entry.path) },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("[DIR] ${entry.path}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Button(onClick = {
                                scope.launch {
                                    mpdRepository.listAllSongs(entry.path).onSuccess { songs ->
                                        mpdRepository.addAll(songs.map { it.file })
                                    }
                                }
                            }) { Text("+Queue") }
                        }
                    }
                    is MpdDirectoryEntry.Song -> {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${entry.song.displayTitle}${entry.song.artist?.let { " — $it" } ?: ""}",
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = { scope.launch { mpdRepository.add(entry.song.file) } }) { Text("+Add") }
                        }
                    }
                    is MpdDirectoryEntry.Playlist -> {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("[PL] ${entry.name}", modifier = Modifier.weight(1f))
                            Button(onClick = { scope.launch { mpdRepository.loadPlaylist(entry.name) } }) { Text("Load") }
                        }
                    }
                }
            }

            if (playlists.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Stored Playlists:", fontWeight = FontWeight.Bold)
                playlists.forEach { pl ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(pl.name, modifier = Modifier.weight(1f))
                        Button(onClick = { scope.launch { mpdRepository.loadPlaylist(pl.name) } }) { Text("Load") }
                    }
                }
            }
        }
    }

    @Composable
    private fun RawCommandPane() {
        val scope = rememberCoroutineScope()
        var cmdText by remember { mutableStateOf("status") }
        var output by remember { mutableStateOf("") }

        NestingCard {
            NestingCardHeader("Raw MPD Command")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = cmdText,
                    onValueChange = { cmdText = it },
                    label = { Text("Command (space-separated)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    val parts = cmdText.trim().split(' ').filter { it.isNotEmpty() }
                    if (parts.isEmpty()) return@Button
                    scope.launch {
                        output = mpdRepository.rawCommand(parts.first(), *parts.drop(1).toTypedArray()).fold(
                            onSuccess = { resp ->
                                if (resp.fields.isEmpty()) "OK" else resp.fields.joinToString("\n") { "${it.first}: ${it.second}" }
                            },
                            onFailure = { "ERROR: ${it.message}" },
                        )
                    }
                }) { Text("Send") }
            }
            if (output.isNotEmpty()) {
                SelectionContainer {
                    Text(output, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        }
    }

    private fun formatSeconds(seconds: Double): String {
        val total = seconds.toInt().coerceAtLeast(0)
        val mins = total / 60
        val secs = total % 60
        return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
    }
}
