package ca.stefanm.ibus.gui.networkSetup.debug.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.gui.debug.windows.NestingCard
import ca.stefanm.ibus.gui.debug.windows.NestingCardHeader
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.gui.networkSetup.editConnection.dbus.NmSettingsCodec
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionProfile
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionType
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.FakeNetworkConnectionsRepository
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.NetworkConnectionsRepository
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Desktop debug window for inspecting and seeding [NetworkConnectionsRepository] profiles
 * and viewing their encoded NetworkManager D-Bus Variant maps (#166).
 */
class NetworkConnectionsDebugWindow @Inject constructor(
    private val repository: NetworkConnectionsRepository,
) : WindowManager.E39Window {

    companion object {
        const val WINDOW_TITLE = "Network Connections Debug"
    }

    override val title: String = WINDOW_TITLE
    override val size: DpSize = DpSize(1020.dp, 720.dp)
    override val tag: Any = this
    override val defaultPosition = WindowManager.E39Window.DefaultPosition.ANYWHERE

    override fun content(): @Composable (WindowScope.() -> Unit) = {
        val profiles by repository.profiles.collectAsState()
        val devices by repository.devices.collectAsState()
        val fakeRepo = repository as? FakeNetworkConnectionsRepository
        val scope = rememberCoroutineScope()
        var selectedPath by remember { mutableStateOf<String?>(null) }
        var statusMsg by remember { mutableStateOf<String?>(null) }

        val activeProfile = profiles.firstOrNull { it.path == selectedPath } ?: profiles.firstOrNull()

        Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NestingCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val mode = if (repository.isFake) "FakeNetworkConnectionsRepository (Simulated)" else "DbusNetworkConnectionsRepository (Live D-Bus)"
                        Text("Mode: $mode  |  Profiles: ${profiles.size}  |  Devices: ${devices.size}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        if (fakeRepo != null) {
                            Text("Reapply count: ${fakeRepo.reapplyCount}  |  Last reapplied: ${fakeRepo.lastReappliedPath ?: "none"}", fontSize = 11.sp, color = Color.DarkGray)
                        }
                        if (statusMsg != null) {
                            Text(statusMsg!!, fontSize = 11.sp, color = Color(0xFF1565C0))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            scope.launch {
                                repository.refresh().fold(
                                    onSuccess = { statusMsg = "Refreshed ${it.size} profile(s)" },
                                    onFailure = { statusMsg = "Refresh failed: ${it.message}" },
                                )
                            }
                        }) { Text("Refresh") }
                        if (fakeRepo != null) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    val created = ConnectionProfile.createDefault(
                                        ConnectionType.ETHERNET,
                                        profiles.map { it.general.id }.toSet(),
                                    )
                                    fakeRepo.addProfile(created)
                                    statusMsg = "Seeded ${created.general.id}"
                                }
                            }) { Text("Seed Ethernet") }
                            OutlinedButton(onClick = {
                                fakeRepo.reset()
                                selectedPath = null
                                statusMsg = "Reset sample NetworkManager connections"
                            }) { Text("Reset Fake Connections") }
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Left column: Profile list
                Column(
                    modifier = Modifier.weight(0.38f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NestingCard {
                        NestingCardHeader("Saved Connections (${profiles.size})")
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            profiles.forEach { profile ->
                                val selected = profile.path == activeProfile?.path
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (selected) Color(0xFF14284B) else Color(0xFFE8EEF5))
                                        .clickable { selectedPath = profile.path }
                                        .padding(8.dp),
                                ) {
                                    Text(
                                        text = "${profile.general.id} (${profile.prettyType})",
                                        color = if (selected) Color.White else Color.Black,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                    )
                                    Text(
                                        text = "IPv4: ${profile.ipv4.summaryLabel()} | IPv6: ${profile.ipv6.summaryLabel()}",
                                        color = if (selected) Color(0xFFCFD8DC) else Color.DarkGray,
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                        }
                    }
                }

                // Right column: Encoded D-Bus settings inspector
                Column(
                    modifier = Modifier.weight(0.62f).fillMaxHeight().verticalScroll(rememberScrollState()),
                ) {
                    NestingCard {
                        NestingCardHeader("Encoded NetworkManager D-Bus Settings")
                        if (activeProfile == null) {
                            Text("No connection profile selected.", fontSize = 12.sp, color = Color.Gray)
                        } else {
                            val encoded = NmSettingsCodec.encode(activeProfile)
                            encoded.forEach { (section, map) ->
                                Text("[$section]", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF1565C0))
                                map.forEach { (k, v) ->
                                    Text(
                                        text = "  $k = ${v.value}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
