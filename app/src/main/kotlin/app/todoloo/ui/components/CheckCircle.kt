package app.todoloo.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens

/** The sizes of check circle in the design. */
enum class CheckSize(val diameter: Dp) {
    /** In a task row. */
    Row(DialDimens.CheckSize),

    /** In a step. */
    Step(DialDimens.StepCheckSize),

    /** In a step under another step. */
    NestedStep(DialDimens.NestedStepCheckSize),
}

/**
 * A check circle: an ink ring when open; filled with the done colour when finished. The
 * fill is the only motion (it answers the tap), and it does not move at all when the
 * phone's animations are off.
 *
 * This draws only the circle. Use [CheckTarget] to give it a touch target.
 */
@Composable
fun CheckCircle(
    checked: Boolean,
    modifier: Modifier = Modifier,
    size: CheckSize = CheckSize.Row,
) {
    val reduce = rememberReduceMotion()
    val fill by animateFloatAsState(if (checked) 1f else 0f, dialTween(reduce), label = "check")
    Canvas(modifier.size(size.diameter)) {
        val stroke = DialDimens.CheckStroke.toPx()
        val ring = lerp(DialColors.Ink, DialColors.Done, fill)
        if (fill > 0f) {
            drawCircle(DialColors.Done, radius = this.size.minDimension / 2f * fill)
        }
        drawCircle(ring, radius = (this.size.minDimension - stroke) / 2f, style = Stroke(stroke))
    }
}

/**
 * A check circle inside a square touch target of [targetSize], toggled by a tap.
 * [label] names the task for TalkBack ("Call the supplier"); the state is read out as
 * checked or not checked.
 */
@Composable
fun CheckTarget(
    checked: Boolean,
    label: String,
    onToggle: () -> Unit,
    targetSize: Dp,
    modifier: Modifier = Modifier,
    size: CheckSize = CheckSize.Row,
) {
    Box(
        modifier = modifier
            .size(targetSize)
            .toggleable(
                value = checked,
                interactionSource = null,
                indication = null,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        CheckCircle(checked = checked, size = size)
    }
}
