package app.todoloo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * The undo bar: an ink pill, the height of a row, saying what just happened, with an
 * "Undo" key at its end. It stays until the caller takes it away. TalkBack announces it.
 *
 * With [onUndo] null it is a plain notice with no key ("Added to Sun 20"), in the same
 * place and shape, so the screen has one way of saying what just happened.
 *
 * It is always a whole row high: where an open keyboard leaves less room than that, it
 * reaches up over what is above it.
 */
@Composable
fun UndoBar(
    message: String,
    onUndo: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actionLabel: String = "Undo",
) {
    val shape = RoundedCornerShape(DialDimens.RowHeight / 2)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(Alignment.Bottom, unbounded = true)
            .height(DialDimens.RowHeight)
            .clip(shape)
            .background(DialColors.Ink, shape)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DialText(
            text = message,
            style = DialType.Input,
            color = DialColors.Panel,
            modifier = Modifier
                .weight(1f)
                .padding(start = 18.dp, end = 8.dp),
        )
        if (onUndo != null) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .dialClickable(onClick = onUndo)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                DialText(actionLabel, DialType.Row.copy(fontWeight = FontWeight.SemiBold), color = DialColors.Panel)
            }
        }
    }
}
