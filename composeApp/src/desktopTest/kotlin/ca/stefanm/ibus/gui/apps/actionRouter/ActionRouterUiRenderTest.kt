@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlin.time.ExperimentalTime::class)

package ca.stefanm.ibus.gui.apps.actionRouter

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.ChatMessage
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.GeoLocationMessageView
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.MediaMessageView
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.MessageAuthor
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.MessageMetadata
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.TextMessageView
import ca.stefanm.ibus.gui.chat.service.MatrixAccountFormatting
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.javadocmd.simplelatlng.LatLng
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.UserId
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.inject.Provider
import kotlin.time.Instant

/**
 * Headless Compose render verification for Matrix Chat shareable media/location views
 * and ActionRouter room/message action side panes (#236) at E39 (400x234) and
 * CardputerZero (320x170).
 */
internal class ActionRouterUiRenderTest {

    private val fakeKnob: KnobListenerService by lazy {
        lateinit var service: KnobListenerService
        val id = KnobListenerServiceIdentifier(
            Provider { service },
            Provider { service },
            Provider { service },
        )
        service = KnobListenerService(MutableSharedFlow(), id, SilentLogger)
        service
    }

    private fun renderPng(
        logicalW: Int,
        logicalH: Int,
        outFile: File,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val bytes = ImageComposeScene(width = logicalW * 2, height = logicalH * 2, density = Density(2f)) {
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
        assertTrue("PNG ${outFile.name} should be non-empty", bytes.size > 512)
        outFile.parentFile?.mkdirs()
        outFile.writeBytes(bytes)
    }

    @Test
    fun rendersMatrixChatMediaMessagesAndActionSidePanes() {
        val outDir = File("build/ui-screenshots/pr-245")
        val alice = MessageAuthor(name = "Alice", userId = UserId("@alice:home"))
        val t0 = Instant.fromEpochMilliseconds(1_766_765_000_000L)

        val textMsg = ChatMessage.TextChat(
            contents = "Check out the dashcam clip and our meetup spot!",
            author = alice,
            metadata = MessageMetadata(time = t0, eventId = EventId("\$ev1")),
        )
        val videoMsg = ChatMessage.MediaMessage(
            body = "dashcam_clip.mp4",
            fileName = "dashcam_clip.mp4",
            mimeType = "video/mp4",
            fileSize = 14_820_000L,
            encryptedFile = null,
            url = "mxc://home/vid1",
            isVideo = true,
            author = alice,
            metadata = MessageMetadata(time = t0, eventId = EventId("\$ev2")),
        )
        val pdfMsg = ChatMessage.MediaMessage(
            body = "route_notes.pdf",
            fileName = "route_notes.pdf",
            mimeType = "application/pdf",
            fileSize = 420_000L,
            encryptedFile = null,
            url = "mxc://home/pdf1",
            isVideo = false,
            author = alice,
            metadata = MessageMetadata(time = t0, eventId = EventId("\$ev3")),
        )
        val locMsg = ChatMessage.GeoLocation(
            latLng = LatLng(45.423594, -75.700929),
            author = alice,
            metadata = MessageMetadata(time = t0, eventId = EventId("\$ev4")),
            label = "Parliament Hill (45.42359, -75.70093)",
        )

        val resolutions = listOf(
            "e39-400x234" to (400 to 234),
            "cardputer-320x170" to (320 to 170),
        )

        for ((tag, size) in resolutions) {
            val (w, h) = size

            // 1. Matrix Chat room rendering Video, File, and Location messages
            renderPng(w, h, File(outDir, "06-matrix-chat-media-messages-$tag.png")) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
                ) {
                    BmwSingleLineHeader("Road Trip Chat")
                    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        TextMessageView(textMsg, isSelected = false) {}
                        MediaMessageView(videoMsg, isSelected = true) {}
                        MediaMessageView(pdfMsg, isSelected = false) {}
                        GeoLocationMessageView(locMsg, isSelected = false) {}
                    }
                }
            }

            // 2. ChatRoomScreen Video Actions side pane (powered by ActionRouter.availableActions)
            renderPng(w, h, File(outDir, "07-matrix-chat-video-actions-$tag.png")) {
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
                    ) {
                        BmwSingleLineHeader("Road Trip Chat")
                        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
                            TextMessageView(textMsg, isSelected = false) {}
                            MediaMessageView(videoMsg, isSelected = true) {}
                            MediaMessageView(pdfMsg, isSelected = false) {}
                            GeoLocationMessageView(locMsg, isSelected = false) {}
                        }
                    }
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(0.55f).fillMaxHeight())
                        Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                            SidePanelMenu.SmoothScrollSidePanelMenu(
                                title = "Video Actions",
                                tag = "ChatVideoActions_$tag",
                                onGoBack = {},
                                text = {
                                    InfoLabel("dashcam_clip.mp4")
                                    InfoLabel("From: Alice")
                                },
                                buttons = listOf(
                                    TextMenuItem("Open...", onClicked = {}),
                                    TextMenuItem("Upload to Immich...", onClicked = {}),
                                    TextMenuItem("Send Video to Chat...", onClicked = {}),
                                    TextMenuItem("Save to Folder...", onClicked = {}),
                                ),
                            )
                        }
                    }
                }
            }

            // 3. MatrixSendFileActionHandler room picker side pane
            renderPng(w, h, File(outDir, "08-matrix-send-room-picker-$tag.png")) {
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground),
                    ) {
                        BmwSingleLineHeader("BROWSE : /MEDIA")
                    }
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(0.55f).fillMaxHeight())
                        Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                            SidePanelMenu.SmoothScrollSidePanelMenu(
                                title = "Send to Matrix Room",
                                tag = "MatrixRoomPicker_$tag",
                                onGoBack = {},
                                text = {
                                    InfoLabel("dashcam_clip.mp4")
                                },
                                buttons = listOf(
                                    TextMenuItem(
                                        MatrixAccountFormatting.formatRoomRowLabel("Road Trip Chat", "home", true),
                                        onClicked = {},
                                    ),
                                    TextMenuItem(
                                        MatrixAccountFormatting.formatRoomRowLabel("E39 Wrenching", "matrix.org", true),
                                        onClicked = {},
                                    ),
                                    TextMenuItem(
                                        MatrixAccountFormatting.formatRoomRowLabel("Family", "home", true),
                                        onClicked = {},
                                    ),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
