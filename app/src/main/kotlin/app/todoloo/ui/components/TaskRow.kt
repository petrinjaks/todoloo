package app.todoloo.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * What a task row shows, already worked out by the screen's view model from the
 * domain rules. Null items are left out. The order on screen is fixed: carried-over tag,
 * repeat word, list name, day, reminder time; then the steps, one to a line.
 */
@Immutable
data class TaskRowModel(
    val id: Long,
    val title: String,
    val done: Boolean = false,
    /** "from Fri": the yellow carried-over tag. */
    val carriedTag: String? = null,
    /** "weekly" */
    val repeatLabel: String? = null,
    /** The list name; null when the task is in no list, or where the screen already names it. */
    val listName: String? = null,
    /** "Mon 21": the task's day, on a list screen's Scheduled section. Null on day screens. */
    val dayLabel: String? = null,
    /** "14:00" */
    val time: String? = null,
    /** Whether the time gets the yellow reminder dot (its reminder is still ahead). */
    val reminderLive: Boolean = false,
    /** Each step followed by the ones under it. Empty for a finished task. */
    override val steps: List<StepUi> = emptyList(),
) : DragRow {
    override val key: RowKey get() = RowKey(id, done, dayLabel)
}

/**
 * A task inside a panel: a 44 dp row, and a [StepRow] under it for each step. The whole row
 * opens the task ([onOpen]); the check circle on the left finishes or reopens it
 * ([onToggle]), and the one of a step ticks that step ([onStepDone], with its id).
 *
 * When [finishing] is true the row changes to the finished look (filled circle,
 * struck-through title) while it waits to move to Done.
 *
 * Dragging the row to the left deletes it ([onDelete]), and to the right does what
 * [moveLabel] says ("Move to tomorrow", [onMove]): the words show behind the row, and
 * letting go past a third of the width does it. The row does not move to a side that has
 * nothing to do. The steps go along, but a drag that starts on one of them does nothing, so
 * reaching for a step never deletes its task. TalkBack offers the same as custom actions, and
 * with them [onMoveUp] and [onMoveDown] for a row that can be dragged to another place.
 *
 * [stepDrag] is the step of this task that is being dragged. With [onReorderStep] TalkBack can
 * move a step to the place of another one.
 */
@Composable
fun TaskRow(
    model: TaskRowModel,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
    finishing: Boolean = false,
    moveLabel: String? = null,
    onMove: () -> Unit = {},
    onDelete: (() -> Unit)? = null,
    onStepDone: (stepId: Long, done: Boolean) -> Unit = { _, _ -> },
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    stepDrag: StepDrag? = null,
    onReorderStep: ((stepId: Long, toId: Long) -> Unit)? = null,
) {
    val looksDone = model.done || finishing
    val reduce = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(0) }
    // Which way the row is off its place, and whether it is far enough. Derived, so that a
    // drag recomposes the row only when one of the two changes, not with every pixel.
    val side by remember { derivedStateOf { sign(offset.value) } }
    val past by remember { derivedStateOf { abs(offset.value) > width / 3f } }

    // What the row showed when it was swiped away. The row is gone after that: a task that moved
    // to another day has a new one there. It only comes back when it shows a change, or after a
    // while if nothing changed because it could not be done.
    var swipedAway by remember { mutableStateOf<TaskRowModel?>(null) }
    LaunchedEffect(swipedAway, model) {
        val before = swipedAway ?: return@LaunchedEffect
        if (model == before) delay(1_000)
        offset.snapTo(0f)
        swipedAway = null
    }

    // A row that was just ticked stays in its place until it has moved to Done.
    val move = onMove.takeIf { moveLabel != null && !looksDone }
    val delete = onDelete.takeIf { !finishing }
    val latestModel by rememberUpdatedState(model)
    val latestMove by rememberUpdatedState(move)
    val latestDelete by rememberUpdatedState(delete)

    // Whether the finger came down on a step. A drag is only known as one some way from there.
    var downOnStep by remember { mutableStateOf(false) }
    val swipe = if (moveLabel != null || onDelete != null) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                downOnStep = down.position.y >= DialDimens.RowHeight.toPx()
            }
        }.pointerInput(Unit) {
            // Where the finger has taken the row, also past where the row can go: on its way back
            // the finger first undoes that part. Null in a drag that does nothing: of a row that is
            // swiped away, or from a step.
            var dragged: Float? = null
            // Each step is in a coroutine, so that they come one after the other.
            detectHorizontalDragGestures(
                onDragStart = { scope.launch { dragged = if (swipedAway == null && !downOnStep) offset.value else null } },
                onDragEnd = {
                    scope.launch {
                        if (dragged == null) return@launch
                        val action = if (offset.value < 0f) latestDelete else latestMove
                        if (past && action != null) {
                            if (!reduce) offset.animateTo(sign(offset.value) * width, dialTween(false))
                            swipedAway = latestModel
                            action()
                        } else {
                            offset.animateTo(0f, dialTween(reduce))
                        }
                    }
                },
                onDragCancel = { scope.launch { if (dragged != null) offset.animateTo(0f, dialTween(reduce)) } },
            ) { change, dx ->
                change.consume()
                scope.launch {
                    val to = (dragged ?: return@launch) + dx
                    dragged = to
                    val left = if (latestDelete != null) -width.toFloat() else 0f
                    val right = if (latestMove != null) width.toFloat() else 0f
                    offset.snapTo(to.coerceIn(left, right))
                }
            }
        }
    } else {
        Modifier
    }

    val spoken = buildList {
        if (move != null && moveLabel != null) add(CustomAccessibilityAction(moveLabel) { move(); true })
        if (delete != null) add(CustomAccessibilityAction(DELETE_LABEL) { delete(); true })
        addAll(moveActions(onMoveUp, onMoveDown))
    }
    val actions = if (spoken.isEmpty()) Modifier else Modifier.semantics { customActions = spoken }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width }
            .then(swipe),
    ) {
        if (side != 0f) {
            Box(Modifier.matchParentSize().background(if (past) DialColors.Ink else DialColors.Hair)) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(DialDimens.RowHeight).padding(horizontal = DialDimens.PanelPadding),
                    contentAlignment = if (side < 0f) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    DialText(if (side < 0f) DELETE_LABEL else moveLabel.orEmpty(), DialType.Key, color = if (past) DialColors.Panel else DialColors.Ink)
                }
            }
        }
        Column(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .fillMaxWidth()
                .background(DialColors.Panel)
                .then(if (showDivider) Modifier.divider() else Modifier)
                .padding(bottom = if (model.steps.isEmpty()) 0.dp else 6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DialDimens.RowHeight)
                    .dialClickable(onClick = onOpen)
                    .then(actions)
                    .padding(end = DialDimens.PanelPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CheckTarget(
                    checked = looksDone,
                    label = model.title,
                    onToggle = onToggle,
                    targetSize = DialDimens.RowHeight,
                )
                TitleAndMeta(model, looksDone, finishing, Modifier.weight(1f))
            }
            val beside = remember(model.steps) { model.steps.beside() }
            model.steps.forEachIndexed { line, step ->
                key(step.id) {
                    StepRow(
                        step = step,
                        onToggle = { onStepDone(step.id, !step.done) },
                        onOpen = onOpen,
                        modifier = Modifier
                            .draggedLine(stepDrag, line, outline = 6.dp)
                            .then(if (onReorderStep == null) Modifier else Modifier.stepMoves(step.id, beside[step.id], onReorderStep)),
                    )
                }
            }
        }
    }
}

private const val DELETE_LABEL = "Delete"

/** One item after the title, and whether it gives way when the row is too narrow. */
private class MetaItem(val content: @Composable () -> Unit, val dropOrder: Int?)

/**
 * The title and the items after it. When everything fits it is the familiar layout: the
 * title takes the room that is left and the items sit at the end. When it does not fit,
 * the title is the last thing to be cut: items give way first, each whole: the list name,
 * then the repeat word. The carried-over tag, the day and the time always stay. Only then
 * is the title shortened.
 */
@Composable
private fun TitleAndMeta(model: TaskRowModel, looksDone: Boolean, finishing: Boolean, modifier: Modifier = Modifier) {
    val metaColor = if (looksDone) DialColors.Done else DialColors.Muted
    val items = buildList {
        if (!looksDone) model.carriedTag?.let { add(MetaItem({ CarriedTag(it) }, dropOrder = null)) }
        model.repeatLabel?.let { add(MetaItem({ DialText(it, DialType.Meta, color = metaColor) }, dropOrder = 1)) }
        model.listName?.let { add(MetaItem({ DialText(it, DialType.Meta, color = metaColor) }, dropOrder = 0)) }
        model.dayLabel?.let { add(MetaItem({ DialText(it, DialType.Meta, color = metaColor) }, dropOrder = null)) }
        model.time?.let { add(MetaItem({ ReminderTime(it, live = model.reminderLive && !looksDone, done = looksDone) }, dropOrder = null)) }
    }
    Layout(
        modifier = modifier,
        content = {
            if (finishing) {
                FinishingTitle(model.title)
            } else {
                DialText(
                    text = model.title,
                    style = if (looksDone) DialType.Input else DialType.Row,
                    color = if (looksDone) DialColors.Done else DialColors.Ink,
                    decoration = if (looksDone) TextDecoration.LineThrough else null,
                )
            }
            items.forEach { it.content() }
        },
    ) { measurables, constraints ->
        val gap = DialDimens.Gap.roundToPx()
        val width = constraints.maxWidth
        val title = measurables.first()
        val metas = measurables.drop(1).map { it.measure(Constraints()) }
        val titleNeeds = title.maxIntrinsicWidth(constraints.maxHeight)

        // Each meta item takes a gap before it; the first one's gap separates it from the title.
        val shown = metas.indices.toMutableSet()
        fun metaWidth() = shown.sumOf { metas[it].width + gap }
        val dropOrder = items.indices.filter { items[it].dropOrder != null }.sortedBy { items[it].dropOrder }
        for (i in dropOrder) {
            if (titleNeeds + metaWidth() <= width) break
            shown -= i
        }
        val titleWidth = (width - metaWidth()).coerceAtLeast(0)
        val titlePlaceable = title.measure(Constraints.fixedWidth(titleWidth))
        val height = constraints.constrainHeight(maxOf(titlePlaceable.height, metas.maxOfOrNull { it.height } ?: 0))

        layout(width, height) {
            titlePlaceable.place(0, (height - titlePlaceable.height) / 2)
            var x = titleWidth
            metas.forEachIndexed { i, placeable ->
                if (i in shown) {
                    x += gap
                    placeable.place(x, (height - placeable.height) / 2)
                    x += placeable.width
                }
            }
        }
    }
}

/** The title of a task that was just ticked off: it is struck through in the direction it is read, and fades on the way. */
@Composable
private fun FinishingTitle(title: String) {
    val reduce = rememberReduceMotion()
    val struck = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(struck) { struck.animateTo(1f, tickSpec(reduce)) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    DialText(
        text = title,
        style = DialType.Row,
        onTextLayout = { layout = it },
        modifier = Modifier.drawWithContent {
            val text = layout ?: return@drawWithContent
            val left = text.getLineLeft(0)
            val right = text.getLineRight(0)
            val struckWidth = (right - left) * part(struck.value, 0f, 0.9f)
            if (text.getBidiRunDirection(0) == ResolvedTextDirection.Ltr) {
                clipRect(left = left + struckWidth) { this@drawWithContent.drawContent() }
                clipRect(right = left + struckWidth) { drawStruck(text) }
            } else {
                clipRect(right = right - struckWidth) { this@drawWithContent.drawContent() }
                clipRect(left = right - struckWidth) { drawStruck(text) }
            }
        },
    )
}

private fun DrawScope.drawStruck(text: TextLayoutResult) =
    drawText(text, DialColors.Done, textDecoration = TextDecoration.LineThrough)

/** The hairline under a row, inset to the panel padding. */
internal fun Modifier.divider(): Modifier = drawBehind {
    val inset = DialDimens.PanelPadding.toPx()
    val y = size.height - DialDimens.HairThickness.toPx() / 2f
    drawLine(
        color = DialColors.Hair,
        start = Offset(inset, y),
        end = Offset(size.width - inset, y),
        strokeWidth = DialDimens.HairThickness.toPx(),
    )
}

/** The yellow "from Fri" tag: one of yellow's four uses. */
@Composable
fun CarriedTag(text: String, modifier: Modifier = Modifier) {
    DialText(
        text = text,
        style = DialType.Tag,
        modifier = modifier
            .background(DialColors.Signal, RoundedCornerShape(9.dp))
            .padding(horizontal = 8.dp, vertical = 1.dp),
    )
}

/** A reminder time; with the yellow dot only while the reminder is still ahead. */
@Composable
fun ReminderTime(text: String, live: Boolean, modifier: Modifier = Modifier, done: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (live) {
            ReminderDot()
            Spacer(Modifier.width(5.dp))
        }
        DialText(text, DialType.Time, color = if (done) DialColors.Done else DialColors.Ink)
    }
}

/** The yellow reminder dot. */
@Composable
fun ReminderDot(modifier: Modifier = Modifier) {
    Box(modifier.size(DialDimens.ReminderDot).background(DialColors.Signal, CircleShape))
}
