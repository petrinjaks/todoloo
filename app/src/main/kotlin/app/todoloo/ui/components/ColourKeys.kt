package app.todoloo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.ListColors

/**
 * The fixed list colours as one row of round keys. The colour number [selected] has an ink
 * ring, as the shown list has among the list keys.
 */
@Composable
fun ColourKeys(selected: Int, onChoose: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().selectableGroup()) {
        ListColors.All.forEachIndexed { number, colour ->
            Box(
                modifier = Modifier
                    // As wide as a list key, or narrower where the eight would not fit.
                    .weight(1f, fill = false)
                    .widthIn(max = DialDimens.ListKey)
                    .fillMaxWidth()
                    .height(DialDimens.ListKey)
                    .clip(CircleShape)
                    .dialClickable(role = Role.RadioButton, onClick = { onChoose(number) })
                    .semantics {
                        contentDescription = ListColors.Names[number]
                        this.selected = number == selected
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (number == selected) Box(Modifier.size(32.dp).border(2.dp, DialColors.Ink, CircleShape))
                Box(Modifier.size(24.dp).background(colour, CircleShape))
            }
        }
    }
}
