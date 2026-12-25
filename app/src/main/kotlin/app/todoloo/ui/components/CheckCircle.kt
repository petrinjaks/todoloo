package app.todoloo.ui.components

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import kotlin.math.PI
import kotlin.math.sin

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
 * A check circle: an ink ring when open; filled with the done colour, with a check mark, when
 * finished. When it is ticked it fills, swells for a moment while the mark is drawn, and that of
 * a task sends out a ring. All of this is only drawn, never laid out anew, and it does not
 * move at all when the phone's animations are off.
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
    val ticked = animateFloatAsState(if (checked) 1f else 0f, if (checked) tickSpec(reduce) else dialTween(reduce), label = "check")
    // How far it was ticked when it was unticked: from there all parts go straight back together.
    val from = remember(checked) { Snapshot.withoutReadObservation { ticked.value } }
    Canvas(modifier.size(size.diameter)) {
        val radius = this.size.minDimension / 2f
        val reached = if (checked) ticked.value else from
        val left = if (checked || from == 0f) 1f else ticked.value / from
        val fill = part(reached, 0f, 0.45f) * left
        val mark = part(reached, 0.25f, 0.65f) * left
        val swell = sin(PI.toFloat() * part(reached, 0.1f, 0.8f)) * left
        val ring = if (checked && size == CheckSize.Row) part(reached, 0.3f, 1f) else 0f

        if (ring > 0f && ring < 1f) {
            drawCircle(DialColors.Done, radius * (1f + 0.9f * ring), alpha = 1f - ring, style = Stroke(DialDimens.CheckStroke.toPx()))
        }
        scale(1f + 0.18f * swell) {
            val stroke = DialDimens.CheckStroke.toPx()
            if (fill > 0f) drawCircle(DialColors.Done, radius * fill)
            drawCircle(lerp(DialColors.Ink, DialColors.Done, fill), radius - stroke / 2f, style = Stroke(stroke))
            checkMark(mark)
        }
    }
}

/** The movement of [DialMotion.TICK] at an even speed; [part] gives each piece of it its own time. */
internal fun tickSpec(reduce: Boolean): FiniteAnimationSpec<Float> = if (reduce) snap() else tween(DialMotion.TICK, easing = LinearEasing)

/**
 * How far something is that goes on while the whole goes from [start] to [end]: 0 before that and
 * 1 after it. It sets out at full speed, so that a tap is answered at once.
 */
internal fun part(whole: Float, start: Float, end: Float): Float =
    LinearOutSlowInEasing.transform(((whole - start) / (end - start)).coerceIn(0f, 1f))

/** The check mark in the circle, [drawn] so far: a short line down and a long one up. */
private fun DrawScope.checkMark(drawn: Float) {
    if (drawn == 0f) return
    fun at(x: Float, y: Float) = Offset(size.width * x, size.height * y)
    val start = at(0.29f, 0.52f)
    val corner = at(0.44f, 0.67f)
    val end = at(0.72f, 0.36f)
    val turn = 0.33f
    val stroke = size.minDimension * 0.09f
    drawLine(DialColors.Panel, start, lerp(start, corner, (drawn / turn).coerceAtMost(1f)), stroke, StrokeCap.Round)
    if (drawn > turn) drawLine(DialColors.Panel, corner, lerp(corner, end, (drawn - turn) / (1f - turn)), stroke, StrokeCap.Round)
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
