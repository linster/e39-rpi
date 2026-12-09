package ca.stefanm.ibus.gui.menu.widgets.bottombar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.menu.widgets.CenterGradientWithEdgeHighlight
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

/**
 * Full-width HMI bottom bar:
 *
 * ```
 * [ Time ]   [ centerContent (MapPoiSelection / SlideShow / empty) ]   [ statusChips | Date ]
 * ```
 *
 * [statusChips] lives in its own right-aligned slot outside [centerContent] and
 * immediately to the left of [date], so system chips (battery, keyboard modifiers,
 * HDMI, mute, etc.) coexist cleanly with transient center content (#142).
 */
@Composable
fun BmwFullScreenBottomBar(
    date: String = "--/--/--",
    time: String = "00:00",
    statusChips: @Composable () -> Unit = {},
    showDate: Boolean = true,
    centerContent: @Composable () -> Unit = { Text("Hallo") }
) {
    val headerFooter = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter
    CenterGradientWithEdgeHighlight(highlightAlignment = Alignment.TopCenter) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = time,
                fontSize = headerFooter.fontSize,
                fontWeight = FontWeight.Bold,
                color = headerFooter.fontColor,
                maxLines = 1,
                softWrap = false,
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                centerContent()
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                statusChips()
                if (showDate) {
                    Text(
                        text = date,
                        fontSize = headerFooter.fontSize,
                        fontWeight = FontWeight.Bold,
                        color = headerFooter.fontColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
