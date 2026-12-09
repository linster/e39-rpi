package ca.stefanm.ibus.gui.menu.widgets.modalMenu.volume

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.audio.HardwareVolumeController
import ca.stefanm.ibus.lib.audio.VolumeOsdState

/**
 * Compact, non-focus-stealing transient Volume OSD shown at the top-center of
 * `MenuWindow` when hardware `Vol+` / `Vol-` / `Mute` keys are pressed (#146).
 */
@Composable
fun VolumeOsdOverlay(
    hardwareVolumeController: HardwareVolumeController,
    modifier: Modifier = Modifier,
) {
    val state by hardwareVolumeController.osdState.collectAsState()
    val osd = state ?: return
    VolumeOsdBanner(osd = osd, modifier = modifier)
}

@Composable
internal fun VolumeOsdBanner(
    osd: VolumeOsdState,
    modifier: Modifier = Modifier,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val bg = theme.colors.menuBackground.copy(alpha = 0.94f)
    val borderColor = if (osd.muted) theme.statusChipColors.warningBg else theme.colors.sideMenuBorder
    val fillColor = if (osd.muted) theme.statusChipColors.warningBg else theme.colors.selectedColor
    val trackColor = theme.colors.TEXT_WHITE.copy(alpha = 0.22f)
    val valueText = if (osd.muted) "Muted" else "${osd.volumePercent}%"
    val fraction = (osd.volumePercent.coerceIn(0, 100) / 100f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 18.dp, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 180.dp, max = 260.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(bg)
                .border(1.5.dp, borderColor, RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${osd.outputKind.label}: ${osd.outputName}",
                    color = theme.colors.TEXT_WHITE,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(end = 6.dp),
                )
                Text(
                    text = valueText,
                    color = if (osd.muted) theme.statusChipColors.warningBg else theme.colors.TEXT_WHITE,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(trackColor),
            ) {
                if (fraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(6.dp)
                            .background(fillColor),
                    )
                }
            }
        }
    }
}
