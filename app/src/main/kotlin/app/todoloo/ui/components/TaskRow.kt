package app.todoloo.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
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
import kotlin.math.roundToInt

/**
 * What a task row shows, already worked out by the screen's view model from the
 * domain rules. Null items are left out. The order on screen is fixed: carried-over tag,
 * repeat word, step count, list name, day, reminder time.
 */
data class TaskRowModel(
    val id: Long,
    val title: String,
    val done: Boolean = false,
    /** "from Fri": the yellow carried-over tag. */
    val carriedTag: String? = null,
    /** "weekly" */
    val repeatLabel: String? = null,
    /** "2 of 4" */
    val stepsLabel: String? = null,
    /** The list name; null when the task is in no list, or where the screen already names it. */
    val listName: String? = null,
    /** "Mon 21": the task's day, on a list screen's Scheduled section. Null on day screens. */
    val dayLabel: String? = null,
    /** "14:00" */
    val time: String? = null,
    /** Whether the time gets the yellow reminder dot (its reminder is still ahead). */
    val reminderLive: Boolean = false,
)

/**
 * A 44 dp task row inside a [DialPanel]. The whole row opens the task ([onOpen]); the
 * check circle on the left finishes or reopens it ([onToggle]).
 *
 * When [finishing] is true the row already draws the finished look (filled circle,
 * struck-through title) while it waits to move to Done.
 *
 * With [onSwipe] set, dragging the row to the left reveals [swipeLabel] ("Move to
 * tomorrow") behind it; letting go past a third of the width calls [onSwipe]. The same
 * action is offered to TalkBack as a custom action.
 */
@Composable
fun TaskRow(
    model: TaskRowModel,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
    finishing: Boolean = false,
    swipeLabel: String? = null,
    onSwipe: (() -> Unit)? = null,
) {
    val looksDone = model.done || finishing
    val reduce = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(0) }
    var committed by remember { mutableStateOf(false) }
    val threshold = width / 3f

    // If the row is still here a while after it was swiped away (the move failed or
    // was not possible), bring it back.
    LaunchedEffect(committed) {
        if (committed) {
            delay(1_000)
            offset.snapTo(0f)
            committed = false
        }
    }

    val swipe = if (onSwipe != null && !looksDone) {
        Modifier.pointerInput(onSwipe) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    scope.launch {
                        if (-offset.value > threshold) {
                            if (!reduce) offset.animateTo(-width.toFloat(), dialTween(false))
                            committed = true
                            onSwipe()
                        } else {
                            offset.animateTo(0f, dialTween(reduce))
                        }
                    }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f, dialTween(reduce)) } },
            ) { change, dx ->
                change.consume()
                scope.launch { offset.snapTo((offset.value + dx).coerceIn(-width.toFloat(), 0f)) }
            }
        }
    } else {
        Modifier
    }

    val actions = if (onSwipe != null && swipeLabel != null && !looksDone) {
        Modifier.semantics {
            customActions = listOf(CustomAccessibilityAction(swipeLabel) { onSwipe(); true })
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(DialDimens.RowHeight)
            .onSizeChanged { width = it.width }
            .then(swipe),
    ) {
        if (offset.value != 0f && swipeLabel != null) {
            val past = -offset.value > threshold
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(if (past) DialColors.Ink else DialColors.Hair)
                    .padding(horizontal = DialDimens.PanelPadding),
                contentAlignment = Alignment.CenterEnd,
            ) {
                DialText(swipeLabel, DialType.Key, color = if (past) DialColors.Panel else DialColors.Ink)
            }
        }
        Row(
            modifier = Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .fillMaxWidth()
                .height(DialDimens.RowHeight)
                .background(DialColors.Panel)
                .then(if (showDivider) Modifier.divider() else Modifier)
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
            TitleAndMeta(model, looksDone, Modifier.weight(1f))
        }
    }
}

/** One item after the title, and whether it gives way when the row is too narrow. */
private class MetaItem(val content: @Composable () -> Unit, val dropOrder: Int?)

/**
 * The title and the items after it. When everything fits it is the familiar layout: the
 * title takes the room that is left and the items sit at the end. When it does not fit,
 * the title is the last thing to be cut: items give way first, each whole, least
 * important first: the list name, then the step count, then the repeat word. The
 * carried-over tag, the day and the time always stay. Only then is the title shortened.
 */
@Composable
private fun TitleAndMeta(model: TaskRowModel, looksDone: Boolean, modifier: Modifier = Modifier) {
    val metaColor = if (looksDone) DialColors.Done else DialColors.Muted
    val items = buildList {
        if (!looksDone) model.carriedTag?.let { add(MetaItem({ CarriedTag(it) }, dropOrder = null)) }
        model.repeatLabel?.let { add(MetaItem({ DialText(it, DialType.Meta, color = metaColor) }, dropOrder = 2)) }
        if (!looksDone) model.stepsLabel?.let { add(MetaItem({ DialText(it, DialType.Meta, color = metaColor) }, dropOrder = 1)) }
        model.listName?.let { add(MetaItem({ DialText(it, DialType.Meta, color = metaColor) }, dropOrder = 0)) }
        model.dayLabel?.let { add(MetaItem({ DialText(it, DialType.Meta, color = metaColor) }, dropOrder = null)) }
        model.time?.let { add(MetaItem({ ReminderTime(it, live = model.reminderLive && !looksDone, done = looksDone) }, dropOrder = null)) }
    }
    Layout(
        modifier = modifier,
        content = {
            DialText(
                text = model.title,
                style = if (looksDone) DialType.Input else DialType.Row,
                color = if (looksDone) DialColors.Done else DialColors.Ink,
                decoration = if (looksDone) TextDecoration.LineThrough else null,
            )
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
