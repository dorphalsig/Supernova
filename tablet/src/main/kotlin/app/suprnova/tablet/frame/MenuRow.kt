package app.suprnova.tablet.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * A row of a menu, or of the topics of Live TV. It grows with a text that is too long for one line.
 *
 * @param isMarked a selected row has a check mark, as in the menu of the regions, instead of a box around it
 */
@Composable
internal fun MenuRow(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier, value: String? = null, isMarked: Boolean = false) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected && !isMarked) AppColors.High else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.Button)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = AppColors.Text, style = AppText.Row)
        if (value != null) Text(value, color = AppColors.SecondText, style = AppText.Label, maxLines = 1)
        if (selected && isMarked) Icon(AppIcons.Check, contentDescription = null, Modifier.size(24.dp), tint = AppColors.Text)
    }
}
