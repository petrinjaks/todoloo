package app.todoloo.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * A step of a task, as the detail sheet lists it: a 16 dp check circle and the title,
 * 36 dp tall. A finished step is struck through in the done colour. Tapping the circle
 * calls [onToggle].
 */
@Composable
fun StepRow(
    title: String,
    done: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().height(DialDimens.StepRowHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The target is as tall as the row; shifted left so the circle lines up with
        // the labels above it.
        CheckTarget(
            checked = done,
            label = title,
            onToggle = onToggle,
            targetSize = DialDimens.StepRowHeight,
            size = CheckSize.Step,
            modifier = Modifier.offset(x = (-10).dp),
        )
        DialText(
            text = title,
            style = DialType.Step,
            color = if (done) DialColors.Done else DialColors.Ink,
            decoration = if (done) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f).offset(x = (-10).dp),
        )
    }
}
