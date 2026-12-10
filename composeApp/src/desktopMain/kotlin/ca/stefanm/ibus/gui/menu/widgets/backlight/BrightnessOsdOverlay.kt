package ca.stefanm.ibus.gui.menu.widgets.backlight

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightRepository
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BrightnessOsdState
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController

/**
 * Renders:
 * 1. The transient non-focus-stealing Brightness OSD pill when `KEY_BRIGHTNESSUP`/`DOWN` is pressed.
 * 2. A full-screen black scrim when the hardware backlight is blanked (`screenOn == false`) so
 *    desktop/QEMU previews visibly reflect screen-off and consume the first wake tap cleanly (#145).
 */
@Composable
fun BrightnessOsdAndBlankOverlay(
    backlightRepository: BacklightRepository,
    screenTimeoutController: ScreenTimeoutController,
    modifier: Modifier = Modifier,
) {
    val blState by backlightRepository.state.collectAsState()
    val osd by screenTimeoutController.osdState.collectAsState()

    if (blState?.screenOn == false) {
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(interactionSource = interactionSource, indication = null) {
                    screenTimeoutController.onUserKeyOrPointerActivity()
                },
        )
        return
    }

    val currentOsd = osd ?: return
    BrightnessOsdBanner(osd = currentOsd, modifier = modifier)
}

@Composable
internal fun BrightnessOsdBanner(
    osd: BrightnessOsdState,
    modifier: Modifier = Modifier,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val bg = theme.colors.menuBackground.copy(alpha = 0.94f)
    val borderColor = theme.colors.sideMenuBorder
    val fillColor = theme.colors.selectedColor
    val trackColor = theme.colors.TEXT_WHITE.copy(alpha = 0.22f)
    val fraction = (osd.percent.coerceIn(0, 100) / 100f)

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
                    text = "Backlight",
                    color = theme.colors.TEXT_WHITE,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                Text(
                    text = "${osd.percent}%",
                    color = theme.colors.TEXT_WHITE,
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
