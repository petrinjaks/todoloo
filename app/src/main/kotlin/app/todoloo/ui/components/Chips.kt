package app.todoloo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/** Where a chip sits, which decides its resting colour. */
enum class ChipSurface {
    /** On the housing (the quick-add rows): chips are panel-coloured. */
    Housing,

    /** Inside a panel or sheet: chips are housing-coloured. */
    Panel,
}

/**
 * A pill chip. Selected is ink with panel-coloured text, wherever it sits. [dot] puts
 * the yellow reminder dot before the label (the detail sheet's chosen reminder).
 * [cross] puts a small cross after the label, for a chosen chip that a tap takes back.
 * A chosen chip that can still be tapped needs a [tapLabel], which TalkBack reads as what
 * the tap does: it offers no tap on a radio button that is already chosen.
 */
@Composable
fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    surface: ChipSurface = ChipSurface.Housing,
    dot: Boolean = false,
    cross: Boolean = false,
    tapLabel: String? = null,
) {
    val shape = RoundedCornerShape(DialDimens.ChipRadius)
    val fill = when {
        selected -> DialColors.Ink
        surface == ChipSurface.Housing -> DialColors.Panel
        else -> DialColors.Housing
    }
    val color = if (selected) DialColors.Panel else DialColors.Ink
    val role = if (tapLabel == null) Role.RadioButton else Role.Button
    Row(
        modifier = modifier
            .clip(shape)
            .background(fill, shape)
            .dialClickable(role = role, onClickLabel = tapLabel, onClick = onClick)
            .semantics { this.selected = selected }
            // The cross has space of its own around it.
            .padding(start = 12.dp, end = if (cross) 8.dp else 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            ReminderDot()
            Spacer(Modifier.width(6.dp))
        }
        DialText(label, DialType.Chip, color = color)
        if (cross) Glyph(KeyGlyph.Close, color, Modifier.padding(start = 2.dp))
    }
}

/** Chips that wrap onto further lines, 6 dp apart both ways. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipRow(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(DialDimens.ChipGap),
        verticalArrangement = Arrangement.spacedBy(DialDimens.ChipGap),
    ) {
        content()
    }
}
