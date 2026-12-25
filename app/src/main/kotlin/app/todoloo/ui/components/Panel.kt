package app.todoloo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * The white panel: the one bright surface on the housing. Task rows sit in it edge to
 * edge (each row brings its own inner padding, so a swiped row can slide out fully).
 * No shadow, no border: the contrast with the housing is the whole effect.
 */
@Composable
fun DialPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(DialDimens.PanelRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DialColors.Panel, shape),
        content = content,
    )
}

/**
 * A panel in a lazy column, for rows without a limit to their number: each of its [count] rows
 * is made only as it scrolls into view. [row] draws the row at an index with the modifier it is
 * given, and with a divider if told so. [key] is its own for every row of the column. While one
 * is held with [drag] its place is empty, and the others move aside.
 */
fun LazyListScope.panelRows(
    count: Int,
    key: (Int) -> Any,
    drag: RowDrag? = null,
    row: @Composable (index: Int, modifier: Modifier, showDivider: Boolean) -> Unit,
) = items(count, key, contentType = { "row" }) { i ->
    val last = i == count - 1
    val place = when (drag?.lifted) {
        null -> Modifier
        key(i) -> drag.away
        else -> Modifier.animateItem(fadeInSpec = null, placementSpec = dialTween(rememberReduceMotion()), fadeOutSpec = null)
    }
    // Around the row, which is not made anew when only this changes.
    Box(place) { row(i, Modifier.clip(panelRowShape(first = i == 0, last)), !last) }
}

/** The shape of one row of a panel whose rows are laid out one by one: round only at the panel's ends. */
private fun panelRowShape(first: Boolean, last: Boolean): Shape {
    val top = if (first) DialDimens.PanelRadius else 0.dp
    val bottom = if (last) DialDimens.PanelRadius else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** A quiet label above a panel, such as "Done today". */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    DialText(
        text = text,
        style = DialType.Meta,
        modifier = modifier.padding(start = 4.dp, end = 4.dp, top = DialDimens.Gap, bottom = 6.dp),
    )
}
