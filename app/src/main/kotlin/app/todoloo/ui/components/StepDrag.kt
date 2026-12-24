package app.todoloo.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A line among the steps of a task: a step, or with no [id] the field for a new one. */
data class StepLine(val id: Long?, val parentId: Long?)

fun List<StepUi>.toLines(): List<StepLine> = map { StepLine(it.id, it.parentId) }

/**
 * The lines that move as one when a step is dragged among the ones beside it, those under the
 * same parent as [stepId]: each of these with the steps under it. The field for a new step goes with
 * the step it is right before, and otherwise stays last where it is.
 */
fun List<StepLine>.blocksBeside(stepId: Long): List<IntRange> {
    val parent = first { it.id == stepId }.parentId
    val steps = indices.filter { this[it].id != null && this[it].parentId == parent }
    val starts = steps.map { i -> if (i > 0 && this[i - 1] == StepLine(null, parent)) i - 1 else i }
    val end = when {
        parent != null -> steps.last() + 1
        last() == StepLine(null, null) -> lastIndex
        else -> size
    }
    return starts.mapIndexed { i, start -> start until (starts.getOrNull(i + 1) ?: end) }
}

/**
 * A step that is held and dragged among the ones beside it, with the steps under it. Its
 * [lines] stay where they are laid out and are only drawn elsewhere, until the task has them in
 * their new order: then they are no longer the ones shown, and this is over.
 */
@Stable
class StepDrag private constructor(
    val stepId: Long,
    val lines: List<StepLine>,
    private val blocks: List<IntRange>,
    private val lineHeight: Float,
) {
    private val from = blocks.indexOfFirst { block -> block.any { lines[it].id == stepId } }
    private var to by mutableIntStateOf(from)

    /** How far the held lines are from their place. */
    private var moved by mutableFloatStateOf(0f)

    /** Where all lines that can change their place start and end. */
    val top: Float = blocks.first().first * lineHeight
    val bottom: Float = (blocks.last().last + 1) * lineHeight

    /** The step whose place the held one takes when it is dropped now, or null in its own place. */
    val toId: Long?
        get() = if (to == from) null else blocks[to].firstNotNullOf { line -> lines[line].id }

    /** The finger is [by] pixels further down than where it was held. */
    fun dragTo(by: Float) {
        val held = blocks[from]
        moved = by.coerceIn(top - held.first * lineHeight, bottom - (held.last + 1) * lineHeight)
        val start = held.first * lineHeight + moved
        val end = (held.last + 1) * lineHeight + moved
        fun middle(block: IntRange) = (block.first + block.last + 1) * lineHeight / 2
        to = (blocks.lastIndex downTo from + 1).firstOrNull { end > middle(blocks[it]) }
            ?: (0 until from).firstOrNull { start < middle(blocks[it]) }
            ?: from
    }

    /** Takes the held lines the rest of the way to their new place, or back unless they were [dropped]. */
    internal suspend fun settle(dropped: Boolean, reduce: Boolean) {
        if (!dropped) to = from
        val passed = if (to > from) from + 1..to else to until from
        val lines = passed.sumOf { blocks[it].count() } * (if (to > from) 1 else -1)
        animate(moved, lines * lineHeight, animationSpec = dialTween(reduce)) { value, _ -> moved = value }
    }

    /** Where to draw the [line], from its place. */
    internal fun shift(line: Int, aside: Float): Float = if (line in blocks[from]) moved else aside

    internal fun isHeld(line: Int): Boolean = line in blocks[from]

    /** How far a line that is not held makes room. */
    internal fun aside(line: Int): Float {
        val block = blocks.indexOfFirst { line in it }
        return when {
            block < 0 || block == from -> 0f
            block in from + 1..to -> -blocks[from].count() * lineHeight
            block in to until from -> blocks[from].count() * lineHeight
            else -> 0f
        }
    }

    /** The height of all held lines when this [line] is the first of them, otherwise null. */
    internal fun heldHeight(line: Int): Float? =
        blocks[from].count().takeIf { line == blocks[from].first }?.let { it * lineHeight }

    companion object {
        /** Null when [stepId] has none beside it. */
        fun of(stepId: Long, lines: List<StepLine>, lineHeight: Float): StepDrag? =
            lines.blocksBeside(stepId).takeIf { it.size > 1 }?.let { StepDrag(stepId, lines, it, lineHeight) }
    }
}

/**
 * Draws a [line] of a task's steps where [drag] has it. What is held is outlined, from [outline]
 * inside the line's ends, and further in for a step under another one.
 */
@Composable
fun Modifier.draggedLine(drag: StepDrag?, line: Int, outline: Dp): Modifier {
    if (drag == null) return this
    val aside by key(drag) { animateFloatAsState(drag.aside(line), dialTween(rememberReduceMotion()), label = "aside") }
    val height = drag.heldHeight(line)
    val nested = drag.lines[line].parentId != null
    return this
        .zIndex(if (drag.isHeld(line)) 1f else 0f)
        .graphicsLayer { translationY = drag.shift(line, aside) }
        .then(if (height == null) Modifier else Modifier.drawWithContent { heldOutline(height, outline + (if (nested) DialDimens.StepIndent else 0.dp), outline) })
}

/** Around this line and the held ones after it, [height] in all, which are drawn after this one. */
private fun ContentDrawScope.heldOutline(height: Float, start: Dp, end: Dp) {
    val stroke = DialDimens.CheckStroke.toPx()
    val from = Offset(start.toPx() + stroke / 2, stroke / 2)
    val area = Size(size.width - start.toPx() - end.toPx() - stroke, height - stroke)
    val corner = CornerRadius(DialDimens.PanelRadius.toPx())
    drawRoundRect(DialColors.Panel, from, area, corner)
    drawContent()
    drawRoundRect(DialColors.Ink, from, area, corner, style = Stroke(stroke))
}

/** The steps right before and after one that are beside it, or null where there is none. */
class StepsBeside(val before: Long?, val after: Long?)

/** For each of these steps by its id. */
fun List<StepUi>.beside(): Map<Long, StepsBeside> = buildMap {
    for (steps in this@beside.groupBy { it.parentId }.values) {
        steps.forEachIndexed { i, step -> put(step.id, StepsBeside(steps.getOrNull(i - 1)?.id, steps.getOrNull(i + 1)?.id)) }
    }
}

/** Lets TalkBack move the step [stepId] to the place of one [beside] it: [onReorder] gets that one. */
fun Modifier.stepMoves(stepId: Long, beside: StepsBeside?, onReorder: (stepId: Long, toId: Long) -> Unit): Modifier {
    fun moveTo(other: Long?): (() -> Unit)? = other?.let { { onReorder(stepId, it) } }
    val actions = moveActions(moveTo(beside?.before), moveTo(beside?.after))
    return if (actions.isEmpty()) this else semantics { customActions = actions }
}

/** What TalkBack offers for something that can be dragged up or down, or not when that is null. */
internal fun moveActions(up: (() -> Unit)?, down: (() -> Unit)?): List<CustomAccessibilityAction> = listOfNotNull(
    up?.let { CustomAccessibilityAction("Move up") { it(); true } },
    down?.let { CustomAccessibilityAction("Move down") { it(); true } },
)

/** The step of a task that is dragged, from when it is held until the task has its new order. */
@Stable
class StepHold(private val scope: CoroutineScope) {
    var drag: StepDrag? by mutableStateOf(null)
        private set
    internal var reduce = false
    internal var onReorder: (stepId: Long, toId: Long) -> Unit = { _, _ -> }
    private var ended = false

    /** The [drag] while the finger is down. */
    val held: StepDrag? get() = drag?.takeIf { !ended }

    /** False when the step has none beside it. */
    fun start(stepId: Long, lines: List<StepLine>, lineHeight: Float): Boolean {
        drag = StepDrag.of(stepId, lines, lineHeight)
        ended = false
        return drag != null
    }

    /** To be called with the [lines] of the task when they may have changed. A drag of other lines is over. */
    fun shown(lines: List<StepLine>) {
        if (drag?.lines != lines) drag = null
    }

    fun end(dropped: Boolean) {
        val drag = held ?: return
        ended = true
        val toId = drag.toId.takeIf { dropped }
        scope.launch {
            try {
                drag.settle(dropped, reduce)
            } finally {
                // After the last movement, which the new order would cut short; also when the screen goes.
                if (toId != null) onReorder(drag.stepId, toId)
            }
            // The task soon has it. If it never does, it is shown as it is stored.
            if (toId != null) delay(STORE_MILLIS)
            if (this@StepHold.drag === drag) this@StepHold.drag = null
        }
    }
}
