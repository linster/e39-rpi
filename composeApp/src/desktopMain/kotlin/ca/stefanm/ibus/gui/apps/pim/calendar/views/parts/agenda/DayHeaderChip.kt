package ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.menu.widgets.halveIfNotPixelDoubled
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

@Composable
fun DayHeaderChip(
    modifier: Modifier = Modifier,
    label : String
) {
    val theme = ThemeWrapper.ThemeHandle.current

    Row(
        modifier = modifier
            .background(theme.colors.sideMenuBorder, RoundedCornerShape(4.dp))
            .border(2.dp.halveIfNotPixelDoubled(), theme.colors.chipHighlights, RoundedCornerShape(4.dp))
            .padding(
                horizontal = 6.dp.halveIfNotPixelDoubled(),
                vertical = 3.dp.halveIfNotPixelDoubled(),
            ),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            color = theme.colors.TEXT_WHITE,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = (theme.smallItem.fontSize.value * 0.75).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
