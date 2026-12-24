package app.todoloo.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.todoloo.domain.Step
import app.todoloo.domain.outline
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/** A step as the screens draw it. */
data class StepUi(
    val id: Long,
    val title: String,
    val done: Boolean,
    /** The step this one is under, or null when it is directly under the task. */
    val parentId: Long? = null,
) {
    val nested: Boolean get() = parentId != null
}

/** The steps of a task, in position order, as they are listed: each one followed by the steps under it. */
fun List<Step>.toUi(): List<StepUi> = outline().map { StepUi(it.id, it.title, it.done, it.parentId) }

/**
 * A step under its task's row: a check circle in line with the task's title, or one level
 * further in when it is under another step, and its own title. The circle ticks it
 * ([onToggle]); the rest of the line opens the task ([onOpen]).
 */
@Composable
fun StepRow(step: StepUi, onToggle: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(DialDimens.StepRowHeight)
            .dialClickable(onClick = onOpen)
            .padding(start = stepIndent(DialDimens.RowHeight, step.nested), end = DialDimens.PanelPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepCheck(step, onToggle)
        DialText(
            text = step.title,
            style = stepStyle(step.nested),
            color = if (step.done) DialColors.Done else DialColors.Ink,
            decoration = if (step.done) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The check circle of a step, in a target as tall as its line. */
@Composable
fun StepCheck(step: StepUi, onToggle: () -> Unit, modifier: Modifier = Modifier) = CheckTarget(
    checked = step.done,
    label = step.title,
    onToggle = onToggle,
    targetSize = DialDimens.StepRowHeight,
    modifier = modifier,
    size = if (step.nested) CheckSize.NestedStep else CheckSize.Step,
)

/** Where the target of a step's circle starts, so that the circle of a step directly under the task is at [edge]. */
fun stepIndent(edge: Dp, nested: Boolean): Dp =
    edge - (DialDimens.StepRowHeight - DialDimens.StepCheckSize) / 2 + (if (nested) DialDimens.StepIndent else 0.dp)

/** The text of a step, a little smaller when it is under another step. */
fun stepStyle(nested: Boolean): TextStyle = if (nested) DialType.Step else DialType.Input
