package ca.stefanm.ibus.gui.chat.screens.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Card
import androidx.compose.material.Divider
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import ca.stefanm.ibus.gui.chat.service.MatrixLoginResult
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Multi-account Matrix debug window (registered in DebugLaunchpad & LoadingWindow) (#187).
 * Displays all configured accounts with live login/sync states and per-account controls.
 */
class MatrixServiceDebugWindow @Inject constructor(
    private val logger: Logger,
    private val matrixService: MatrixService
) : WindowManager.E39Window {

    override val tag: Any
        get() = this

    override val defaultPosition = WindowManager.E39Window.DefaultPosition.ANYWHERE
    override val size = DpSize(720.dp, 560.dp)
    override val title = "Matrix Service Debug Window"

    override fun content(): @Composable WindowScope.() -> Unit = {
        val accounts by matrixService.accounts.collectAsState()
        val running by matrixService.serviceRunning.collectAsState()
        val scope = rememberCoroutineScope()

        var serverUrl by remember { mutableStateOf("https://matrix.org") }
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var statusMessage by remember { mutableStateOf("Ready") }
        var busy by remember { mutableStateOf(false) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Matrix Service (${accounts.size} account(s), running=$running)",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(text = "Status: $statusMessage", fontSize = 12.sp)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            statusMessage = "Starting all accounts..."
                            matrixService.startAll()
                            statusMessage = "Started all accounts (${matrixService.accounts.value.count { it.isLoggedIn }} logged in)"
                            busy = false
                        }
                    }
                ) { Text("Start All") }

                Button(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            statusMessage = "Stopping all accounts..."
                            matrixService.stopAllSuspending()
                            statusMessage = "Stopped all accounts"
                            busy = false
                        }
                    }
                ) { Text("Stop All") }
            }

            Divider()

            Text("Configured Accounts", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (accounts.isEmpty()) {
                Text("No accounts configured yet.", fontSize = 13.sp)
            } else {
                accounts.forEach { summary ->
                    Card(elevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "${summary.identityLabel}  [${summary.id.value}]",
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Homeserver: ${summary.homeserverUrl.ifBlank { "(unknown)" }}",
                                fontSize = 12.sp,
                            )
                            Text(
                                text = "Login: ${summary.loginState ?: "OFFLINE"}  ·  Sync: ${summary.syncState ?: "STOPPED"}  ·  Running: ${summary.running}",
                                fontSize = 12.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    enabled = !busy && !summary.running,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            statusMessage = "Starting ${summary.id}..."
                                            matrixService.start(summary.id)
                                            statusMessage = "Started ${summary.id}"
                                            busy = false
                                        }
                                    }
                                ) { Text("Start") }
                                Button(
                                    enabled = !busy && summary.running,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            statusMessage = "Stopping ${summary.id}..."
                                            matrixService.stop(summary.id)
                                            statusMessage = "Stopped ${summary.id}"
                                            busy = false
                                        }
                                    }
                                ) { Text("Stop") }
                                Button(
                                    enabled = !busy,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            matrixService.clearCache(summary.id)
                                            statusMessage = "Cleared DB cache for ${summary.id}"
                                            busy = false
                                        }
                                    }
                                ) { Text("Clear DB") }
                                Button(
                                    enabled = !busy,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            matrixService.clearMediaCache(summary.id)
                                            statusMessage = "Cleared media for ${summary.id}"
                                            busy = false
                                        }
                                    }
                                ) { Text("Clear Media") }
                                Button(
                                    enabled = !busy,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            matrixService.logout(summary.id)
                                            statusMessage = "Logged out ${summary.id}"
                                            busy = false
                                        }
                                    }
                                ) { Text("Logout") }
                            }
                        }
                    }
                }
            }

            Divider()

            Text("Add / Login Account", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("Homeserver URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(2.dp))
            Button(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        statusMessage = "Logging into $serverUrl as $username..."
                        when (val res = matrixService.loginSuspending(serverUrl, username, password)) {
                            is MatrixLoginResult.Success -> {
                                password = ""
                                statusMessage = "Logged in as ${res.accountId}"
                                logger.i("MatrixDebugWindow", "Logged in as ${res.accountId}")
                            }
                            is MatrixLoginResult.Failure -> {
                                statusMessage = "Login failed: ${res.message}"
                            }
                        }
                        busy = false
                    }
                }
            ) { Text("Add & Login Account") }
        }
    }
}
