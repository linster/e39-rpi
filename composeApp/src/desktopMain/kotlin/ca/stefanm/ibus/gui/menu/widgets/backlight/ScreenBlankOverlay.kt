package ca.stefanm.ibus.gui.menu.widgets.backlight

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightRepository
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController

/**
 * Full-screen black scrim rendered while the hardware backlight is blanked
 * (`screenOn == false`) so desktop/QEMU previews visibly reflect screen-off
 * and consume the first wake tap cleanly (#145).
 */
@Composable
fun ScreenBlankOverlay(
    backlightRepository: BacklightRepository,
    screenTimeoutController: ScreenTimeoutController,
    modifier: Modifier = Modifier,
) {
    val backlightState by backlightRepository.state.collectAsState()
    if (backlightState?.screenOn != false) return

    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = interactionSource, indication = null) {
                screenTimeoutController.onUserKeyOrPointerActivity()
            },
    )
}
