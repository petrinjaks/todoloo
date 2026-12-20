package app.todoloo.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * A 44 dp row inside a [DialPanel] that is not a task: a list on the Lists screen, a
 * line of Settings. [title] on the left in the row style, [trailing] on the right, the
 * same hairline as a task row under it. With [onClick] the whole row is the touch target.
 * The title wraps onto a second line rather than being cut when [titleLines] allows it.
 */
@Composable
fun PanelRow(
    title: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    showDivider: Boolean = true,
    titleColor: Color = DialColors.Ink,
    titleLines: Int = 1,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DialDimens.RowHeight)
            .then(if (showDivider) Modifier.divider() else Modifier)
            .then(if (onClick != null) Modifier.dialClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = if (titleLines > 1) 12.dp else 0.dp)) {
            DialText(title, if (titleLines > 1) DialType.Input else DialType.Row, color = titleColor, maxLines = titleLines)
        }
        Spacer(Modifier.width(DialDimens.Gap))
        trailing()
    }
}
