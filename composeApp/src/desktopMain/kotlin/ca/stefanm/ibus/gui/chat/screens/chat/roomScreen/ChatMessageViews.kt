package ca.stefanm.ibus.gui.chat.screens.chat.roomScreen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.widgets.ArbitraryContentsMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.media
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format
import kotlinx.datetime.toLocalDateTime
import org.apache.commons.io.FileUtils
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap
import java.io.ByteArrayOutputStream

@Composable
fun TextMessageView(
    textMessage: ChatMessage.TextChat,
    isSelected: Boolean,
    onClick: (message: ChatMessage.TextChat) -> Unit,
) {
    ArbitraryContentsMenuItem(isSelected = isSelected, onClicked = { onClick(textMessage) }) {
        Column {
            MessageHeaderRow(textMessage.author.name.toString(), textMessage.metadata)
            Text(
                text = textMessage.contents,
                color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                fontSize = 9.sp,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}

@OptIn(ExperimentalResourceApi::class)
@Composable
fun ImageMessageView(
    matrixClient: MatrixClient,
    imageMessage: ChatMessage.ImageMessage,
    isSelected: Boolean,
    onClick: (message: ChatMessage.ImageMessage) -> Unit,
) {
    val bitmapState = remember(imageMessage.metadata.eventId) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(imageMessage.image, imageMessage.url) {
        val mediaResult = when {
            imageMessage.image != null -> matrixClient.media.getEncryptedMedia(
                encryptedFile = imageMessage.image,
                maxSize = imageMessage.imageFileSize?.takeIf { it > 0L },
                onProgress = null,
            )
            !imageMessage.url.isNullOrBlank() -> matrixClient.media.getMedia(
                uri = imageMessage.url,
                onProgress = null,
                maxSize = imageMessage.imageFileSize?.takeIf { it > 0L },
            )
            else -> null
        }
        mediaResult?.onSuccess { flow ->
            runCatching {
                val out = ByteArrayOutputStream()
                flow.collect { chunk -> out.write(chunk) }
                val bytes = out.toByteArray()
                if (bytes.isNotEmpty()) {
                    bitmapState.value = bytes.decodeToImageBitmap()
                }
            }
        }
    }

    ArbitraryContentsMenuItem(isSelected = isSelected, onClicked = { onClick(imageMessage) }) {
        Column {
            MessageHeaderRow(imageMessage.author.name.toString(), imageMessage.metadata)
            val bmp = bitmapState.value
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = imageMessage.displayName,
                    modifier = Modifier.fillMaxWidth(0.9f),
                )
            }
            Text(
                text = imageMessage.text.ifBlank { "[Image] ${imageMessage.displayName}" },
                color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                fontSize = 9.sp,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}

@Composable
fun MediaMessageView(
    mediaMessage: ChatMessage.MediaMessage,
    isSelected: Boolean,
    onClick: (message: ChatMessage.MediaMessage) -> Unit,
) {
    val prefix = if (mediaMessage.isVideo) "[Video]" else "[File]"
    val sizeSuffix = mediaMessage.fileSize
        ?.takeIf { it > 0L }
        ?.let { " (${FileUtils.byteCountToDisplaySize(it)})" }
        .orEmpty()

    ArbitraryContentsMenuItem(isSelected = isSelected, onClicked = { onClick(mediaMessage) }) {
        Column {
            MessageHeaderRow(mediaMessage.author.name.toString(), mediaMessage.metadata)
            Text(
                text = "$prefix ${mediaMessage.displayName}$sizeSuffix",
                color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                fontSize = 9.sp,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}

@Composable
fun GeoLocationMessageView(
    locationMessage: ChatMessage.GeoLocation,
    isSelected: Boolean,
    onClick: (message: ChatMessage.GeoLocation) -> Unit,
) {
    ArbitraryContentsMenuItem(isSelected = isSelected, onClicked = { onClick(locationMessage) }) {
        Column {
            MessageHeaderRow(locationMessage.author.name.toString(), locationMessage.metadata)
            Text(
                text = "[Location] ${locationMessage.label}",
                color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
                fontSize = 9.sp,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun MessageHeaderRow(authorName: String, metadata: MessageMetadata) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = authorName,
            color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = metadata.time.toLocalDateTime(TimeZone.currentSystemDefault())
                .format(LocalDateTime.Formats.ISO),
            color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
            fontSize = 9.sp,
            fontWeight = FontWeight.Normal,
        )
    }
}
