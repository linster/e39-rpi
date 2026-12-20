package ca.stefanm.ibus.gui.chat.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.gui.chat.service.MatrixAccountFormatting
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixAccountSummary
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.clientserverapi.client.SyncState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.inject.Provider

/**
 * Headless Compose UI render verification for multi-server Matrix screens (#187)
 * at both 400×234 (E39) and 320×170 (CardputerZero).
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class MatrixMultiAccountRenderTest {

    private val fakeKnob: KnobListenerService by lazy {
        lateinit var service: KnobListenerService
        val identifier = KnobListenerServiceIdentifier(
            Provider { service },
            Provider { service },
            Provider { service },
        )
        service = KnobListenerService(MutableSharedFlow(), identifier, SilentLogger)
        service
    }

    private val sampleAccounts = listOf(
        MatrixAccountSummary(
            id = MatrixAccountId("alice_matrix.org"),
            homeserverUrl = "https://matrix.org",
            userId = "@alice:matrix.org",
            displayLabel = "@alice:matrix.org",
            loginState = MatrixClient.LoginState.LOGGED_IN,
            syncState = SyncState.RUNNING,
            running = true,
        ),
        MatrixAccountSummary(
            id = MatrixAccountId("stefan_dripfeed.local"),
            homeserverUrl = "https://dripfeed.local",
            userId = "@stefan:dripfeed.local",
            displayLabel = "@stefan:dripfeed.local",
            loginState = MatrixClient.LoginState.LOGGED_IN,
            syncState = SyncState.INITIAL_SYNC,
            running = true,
        ),
    )

    private fun renderPng(
        width: Int,
        height: Int,
        outFile: File,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val bytes = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                MenuWindow.MenuWindowKnobListener provides fakeKnob,
            ) {
                content()
            }
        }.use { scene ->
            scene.render()
            scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                ?: error("Failed to encode PNG for ${outFile.name}")
        }
        assertTrue("PNG for ${outFile.name} should be non-empty", bytes.size > 512)
        outFile.parentFile?.mkdirs()
        outFile.writeBytes(bytes)
    }

    @Test
    fun rendersMultiAccountMenuAndDisambiguatedRoomsAtE39AndCardputerResolutions() {
        val outDir = File("build/ui-screenshots/matrix-multi-account")
        val resolutions = listOf(
            "e39-400x234" to (400 to 234),
            "cardputer-320x170" to (320 to 170),
        )

        for ((tag, size) in resolutions) {
            val (w, h) = size

            // 1. Multi-server Accounts screen
            renderPng(w, h, File(outDir, "accounts-$tag.png")) {
                val items = listOf(
                    TextMenuItem("Add Server / Account...", onClicked = {}),
                ) + sampleAccounts.map { acct ->
                    TextMenuItem(MatrixAccountFormatting.formatAccountRow(acct), onClicked = {})
                }
                SmoothScroll.MenuWindowSmoothScrollContext("AccountsRender_$tag").OneColumnSmoothScreen(
                    header = "Matrix Accounts (${sampleAccounts.size})",
                    prependGoBackEntry = true,
                    items = items,
                )
            }

            // 2. Disambiguated multi-server Room Selector screen
            renderPng(w, h, File(outDir, "rooms-$tag.png")) {
                val items = listOf(
                    TextMenuItem("Cancel Selection", onClicked = {}),
                    TextMenuItem("Server: All (2)", onClicked = {}),
                    TextMenuItem(MatrixAccountFormatting.formatRoomRowLabel("General", "matrix.org", true), onClicked = {}),
                    TextMenuItem(MatrixAccountFormatting.formatRoomRowLabel("General", "dripfeed.local", true), onClicked = {}),
                    TextMenuItem(MatrixAccountFormatting.formatRoomRowLabel("RSS Digest", "dripfeed.local", true), onClicked = {}),
                )
                SmoothScroll.MenuWindowSmoothScrollContext("RoomsRender_$tag").OneColumnSmoothScreen(
                    header = "Select a Room",
                    prependGoBackEntry = false,
                    items = items,
                )
            }

            // 3. Multi-server Room header
            renderPng(w, h, File(outDir, "room-header-$tag.png")) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                ) {
                    BmwSingleLineHeader(
                        MatrixAccountFormatting.formatRoomHeader("General", "dripfeed.local", multiAccount = true)
                    )
                }
            }
        }
    }
}
