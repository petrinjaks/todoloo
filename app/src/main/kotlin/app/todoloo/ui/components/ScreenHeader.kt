package app.todoloo.ui.components

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * The header of every screen below Today, in the same place and type as the day header:
 * a round back key, then a muted [caption] over the [title] in the date style, then
 * [trailing] keys on the right. The caption names where the back key goes ("Today",
 * "Lists"), so the two read together.
 */
@Composable
fun ScreenHeader(
    caption: String,
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = DialDimens.Gap),
        verticalAlignment = Alignment.Bottom,
    ) {
        GlyphKey(KeyGlyph.Previous, "Back to $caption", onClick = onBack)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            DialText(caption, DialType.Caption)
            DialText(title, DialType.Date)
        }
        // As tall as a round key, so a lone caption ("2 open") sits where it does beside one.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 8.dp).heightIn(min = DialDimens.RoundKey),
        ) {
            trailing()
        }
    }
}
