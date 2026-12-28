package app.todoloo.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.Serializable

/**
 * The key of a task's row in a [SteadyColumn]. It changes when the task goes to another group:
 * to Done, or on a list's screen to another day. Within its group a row can be dragged to
 * another place, and is still the same row there.
 */
data class RowKey(val id: Long, val done: Boolean, val dayLabel: String?) : Serializable {
    fun isBeside(other: Any?): Boolean = other is RowKey && other.done == done && other.dayLabel == dayLabel
}

/** What a [RowDrag] needs to know of a row. */
interface DragRow {
    val key: RowKey
    val steps: List<StepUi>
}

/** Puts the task [id] right after the task [beside], or right before it, as long as they are in one group. */
private data class Move(val id: Long, val beside: Long, val after: Boolean) {
    fun <T : DragRow> on(rows: List<T>): List<T> {
        val from = rows.indexOfFirst { it.key.id == id }
        val other = rows.indexOfFirst { it.key.id == beside }
        if (from < 0 || other < 0 || !rows[from].key.isBeside(rows[other].key)) return rows
        val to = if (after) (if (other > from) other else other + 1) else (if (other > from) other - 1 else other)
        return if (to == from) rows else Moved(rows, from, to)
    }
}

/** [rows] with the one at [from] taken to [to]. Copies nothing: there can be many rows. */
private class Moved<T>(private val rows: List<T>, private val from: Int, private val to: Int) : AbstractList<T>() {
    override val size: Int get() = rows.size

    override fun get(index: Int): T = rows[
        when {
            index == to -> from
            index in from until to -> index + 1
            index in to + 1..from -> index - 1
            else -> index
        },
    ]
}

/**
 * Tasks in a [SteadyColumn] that are held and dragged into another order, and steps that are
 * dragged inside their task's row. While a task is held the rows already have their new order.
 * The held one is drawn over the column, at the finger, and its own place there stays empty.
 */
@Stable
class RowDrag internal constructor(
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val layer: GraphicsLayer,
    density: Density,
) {
    /** The rows as they are stored, one list for each panel whose rows can be dragged. */
    private var panels: List<List<DragRow>> = emptyList()
    internal var haptics: HapticFeedback? = null
    internal var reduce = false
    internal var onReorder: (taskId: Long, toId: Long) -> Unit = { _, _ -> }

    private val rowHeight = with(density) { DialDimens.RowHeight.roundToPx().toFloat() }
    private val stepHeight = with(density) { DialDimens.StepRowHeight.roundToPx().toFloat() }
    private val edge = EdgeScroll(list, scope, density)

    /** The row that is held, or on its way to its place after that. */
    var lifted: RowKey? by mutableStateOf(null)
        private set

    /** Where the top of the [lifted] row is in the column. */
    private var top by mutableFloatStateOf(0f)
    private var height = 0f

    internal val step = StepHold(scope)
    private var stepRow: RowKey? = null

    /** Where the held row is, and from when it is dropped until the stored rows have it there. */
    private var move: Move? by mutableStateOf(null)

    /** Whether the column is still laid out as it was before the last [move]. */
    private var layoutIsOld = false
    private var followLater = false

    /** Whether a finger holds the [lifted] row. */
    private var down = false

    /** Where the finger was put down in the column and where it is, and how far under the top of the row that was. */
    private var from = 0f
    private var finger = 0f
    private var grab = 0f

    /** The [rows] in the order to show them in. */
    fun <T : DragRow> arranged(rows: List<T>): List<T> = move?.on(rows) ?: rows

    /** The step that is dragged in this [row], if any. */
    fun stepIn(row: DragRow): StepDrag? =
        step.drag?.takeIf { stepRow == row.key && it.lines == row.steps.toLines() }

    /** To be called with the stored rows when they have changed, before the column is laid out with them. */
    internal fun show(panels: List<List<DragRow>>) {
        val held = lifted
        val before = if (down && held != null) arranged(panelOf(held).orEmpty()) else emptyList()
        this.panels = panels
        when {
            // The held task was finished, deleted or moved to another day.
            held != null && rowOf(held) == null -> {
                dropping?.cancel()
                down = false
                lifted = null
                move = null
            }
            down && held != null && move != null -> move = moveAmong(before, held)
            // They have what was dropped.
            panels.all { arranged(it) === it } -> move = null
        }
        if (step.drag != null) step.shown(rowOf(stepRow)?.steps.orEmpty().toLines())
    }

    /** What leaves the [held] row where it was in [before], next to one that is still there. */
    private fun moveAmong(before: List<DragRow>, held: RowKey): Move? {
        val there = panelOf(held).orEmpty().mapNotNullTo(HashSet()) { row -> row.key.takeIf { it != held && held.isBeside(it) } }
        val place = before.indexOfFirst { it.key == held }
        return before.take(place).lastOrNull { it.key in there }?.let { Move(held.id, it.key.id, after = true) }
            ?: before.drop(place + 1).firstOrNull { it.key in there }?.let { Move(held.id, it.key.id, after = false) }
    }

    /** For the [lifted] row: it is not drawn in its place, but kept to be drawn by [over]. */
    internal val away: Modifier = Modifier.drawWithContent { layer.record { this@drawWithContent.drawContent() } }

    /**
     * For something over the column: draws the [lifted] row where it is dragged, outlined. As
     * it moves nothing is drawn anew.
     */
    internal val over: Modifier = Modifier.graphicsLayer { translationY = top }.drawBehind {
        val stroke = DialDimens.CheckStroke.toPx()
        val corner = CornerRadius(DialDimens.PanelRadius.toPx())
        layer.setRoundRectOutline(cornerRadius = corner.x)
        layer.clip = true
        drawLayer(layer)
        val area = Size(size.width - stroke, height - stroke)
        drawRoundRect(DialColors.Ink, Offset(stroke / 2, stroke / 2), area, corner, style = Stroke(stroke))
    }

    private fun panelOf(key: RowKey): List<DragRow>? = panels.firstOrNull { rows -> rows.any { it.key == key } }

    private fun rowOf(key: RowKey?): DragRow? = panels.firstNotNullOfOrNull { rows -> rows.firstOrNull { it.key == key } }

    /** Starts to drag what is at [y] in the column, if that can be dragged. */
    internal fun hold(y: Float): Boolean {
        // What was dropped before is not stored yet. The finger does nothing then, also no tap.
        if (lifted != null || move != null || step.drag != null) return true
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return false
        val key = item.key as? RowKey ?: return false
        from = y
        finger = y
        grab = y - item.offset
        if (grab < rowHeight) {
            if (panelOf(key).orEmpty().count { key.isBeside(it.key) } < 2) return false
            top = item.offset.toFloat()
            height = item.size.toFloat()
            down = true
            lifted = key
        } else {
            val steps = rowOf(key)?.steps.orEmpty()
            val held = steps.getOrNull(((grab - rowHeight) / stepHeight).toInt()) ?: return false
            if (!step.start(held.id, steps.toLines(), stepHeight)) return false
            stepRow = key
        }
        haptics?.performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }

    internal fun dragTo(y: Float) {
        finger = y
        follow()
        edge.start(::edgeSpeed, ::follow)
    }

    internal fun end(dropped: Boolean) {
        edge.stop()
        step.end(dropped)
        val held = lifted?.takeIf { down } ?: return
        down = false
        val to = move?.let { placeTakenBy(it) }
        if (dropped && to != null) store(held.id, to) else if (move != null) arrange(null)
        dropping = scope.launch {
            // The last move is laid out at the end of a frame.
            repeat(2) { if (layoutIsOld) withFrameNanos {} }
            if (dropped) launch { bringIntoView(held) }
            val from = top
            animate(0f, 1f, animationSpec = dialTween(reduce)) { part, _ ->
                itemOf(held)?.let { top = from + (it.offset - from) * part }
            }
            lifted = null
        }
    }

    /** Takes the [lifted] row to its place after the finger let go of it. */
    private var dropping: Job? = null

    /** Scrolls as far as it takes to see all of a dropped row, whose place can be out of view beside a tall one. */
    private suspend fun bringIntoView(key: RowKey) {
        val items = list.layoutInfo.visibleItemsInfo
        val index = indexOf(key, items) ?: return
        val start = itemOf(key)?.offset?.toFloat()
            ?: if (index < items.first().index) items.first().offset - height else items.last().end
        val past = start + height - list.layoutInfo.viewportEndOffset
        val by = if (start < 0f) start else past.coerceIn(0f, start)
        if (by != 0f) list.animateScrollBy(by, dialTween(reduce))
    }

    /** Moves the row by one place, down when [down] and otherwise up, without a finger. */
    fun moveByOne(key: RowKey, down: Boolean) {
        val rows = panelOf(key) ?: return
        // Not again before the rows have the new order.
        if (rows === movedByOne) return
        val beside = rows.getOrNull(rows.indexOfFirst { it.key == key } + (if (down) 1 else -1))?.key
        if (beside == null || !key.isBeside(beside)) return
        movedByOne = rows
        onReorder(key.id, beside.id)
    }

    /** The rows when [moveByOne] was last used. */
    private var movedByOne: List<DragRow>? = null

    /** The task whose place the moved one takes, or null when that is its own. */
    private fun placeTakenBy(move: Move): Long? {
        val rows = panels.firstOrNull { rows -> rows.any { it.key.id == move.id } } ?: return null
        return rows[move.on(rows).indexOfFirst { it.key.id == move.id }].key.id.takeIf { it != move.id }
    }

    private fun store(taskId: Long, toId: Long) {
        val dropped = move
        onReorder(taskId, toId)
        // The rows soon have it. If they never do, they are shown as they are stored.
        scope.launch {
            delay(STORE_MILLIS)
            if (move === dropped) move = null
        }
    }

    /**
     * Shows the rows with this [move]. What is at the top of the column does not take the column
     * along. When the held row had its place above that, [fromAbove], there is one row less there now.
     */
    private fun arrange(move: Move?, fromAbove: Boolean = false) {
        this.move = move
        layoutIsOld = true
        list.requestScrollToItem(list.firstVisibleItemIndex - (if (fromAbove) 1 else 0), list.firstVisibleItemScrollOffset)
    }

    /** For the column, to know when it is laid out with the last [move]. */
    internal val laidOut: Modifier = Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layoutIsOld = false
        if (followLater) {
            followLater = false
            scope.launch { follow() }
        }
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    private val LazyListItemInfo.end: Float get() = (offset + size).toFloat()

    private fun itemOf(key: RowKey?): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /**
     * The index in the column of the row with this [key]. It can be out of view, which is told from
     * a row beside it among the [items] in view. Null when there is none.
     */
    private fun indexOf(key: RowKey, items: List<LazyListItemInfo>): Int? {
        items.firstOrNull { it.key == key }?.let { return it.index }
        val beside = items.firstOrNull { key.isBeside(it.key) } ?: return null
        val rows = arranged(panelOf(key) ?: return null)
        return beside.index + rows.indexOfFirst { it.key == key } - rows.indexOfFirst { it.key == beside.key }
    }

    /** Takes what is held to the finger. */
    private fun follow() {
        step.held?.let { drag -> itemOf(stepRow)?.let { drag.dragTo(finger - it.offset - grab) } }
        val held = lifted?.takeIf { down } ?: return
        top = finger - grab
        val group = groupOf(held) ?: return
        val place = indexOf(held, group.rows) ?: return
        // Rows it passes move up into its place, unless that is above what is in view: then they stay.
        val fromAbove = place < group.rows.first().index
        val room = if (fromAbove) 0f else height
        if (group.end != null) top = top.coerceAtMost(group.end - room)
        if (group.start != null) top = top.coerceAtLeast(group.start)
        if (layoutIsOld) {
            followLater = true
            return
        }

        // It takes the place of the last row whose middle it has passed.
        val below = group.rows.lastOrNull { it.index > place && top + room > it.offset + it.size / 2f }
        val above = group.rows.firstOrNull { it.index < place && top < it.offset + it.size / 2f }
        val passed = (below ?: above ?: return).key as RowKey
        val next = Move(held.id, passed.id, after = below != null)
        if (next != move) arrange(next, fromAbove)
    }

    /**
     * The [rows] in view among which one is dragged. Its own place can be out of view, beside a
     * tall row. [start] and [end] are where all such rows start and end, or null when more of
     * them can be out of view.
     */
    private class Group(val rows: List<LazyListItemInfo>, val start: Float?, val end: Float?)

    private fun groupOf(key: RowKey): Group? {
        val items = list.layoutInfo.visibleItemsInfo
        val rows = items.filter { key.isBeside(it.key) }
        val first = rows.firstOrNull() ?: return null
        val last = rows.last()
        return Group(
            rows,
            start = first.offset.toFloat().takeIf { first !== items.first() || first.index == 0 },
            end = last.end.takeIf { last !== items.last() || last.index == list.layoutInfo.totalItemsCount - 1 },
        )
    }

    private fun edgeSpeed(): Float {
        val drag = step.held
        val start: Float?
        val end: Float?
        if (drag != null) {
            val steps = (itemOf(stepRow) ?: return 0f).offset + rowHeight
            start = steps + drag.top
            end = steps + drag.bottom
        } else {
            val group = groupOf(lifted?.takeIf { down } ?: return 0f) ?: return 0f
            start = group.start
            end = group.end
        }
        val bottom = list.layoutInfo.viewportEndOffset.toFloat()
        return edge.speedAt(from, finger, 0f, bottom, moreAbove = start == null || start < 0f, moreBelow = end == null || end > bottom)
    }
}

/**
 * The [RowDrag] of a [SteadyColumn] with this [list]. [panels] are the rows that can be dragged,
 * each panel's on their own. Dropping a task calls [onReorder] with the task whose place it
 * takes, and dropping a step [onReorderStep] with such a step.
 */
@Composable
fun rememberRowDrag(
    list: LazyListState,
    panels: List<List<DragRow>>,
    onReorder: (taskId: Long, toId: Long) -> Unit,
    onReorderStep: (stepId: Long, toId: Long) -> Unit,
): RowDrag {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val reduce = rememberReduceMotion()
    val layer = rememberGraphicsLayer()
    val drag = remember(list, density) { RowDrag(list, scope, layer, density) }
    // Before the effect of the column, which looks for what is in view among the rows in their new order.
    DisposableEffect(drag, panels) {
        drag.show(panels)
        onDispose {}
    }
    SideEffect {
        drag.haptics = haptics
        drag.reduce = reduce
        drag.onReorder = onReorder
        drag.step.reduce = reduce
        drag.step.onReorder = onReorderStep
    }
    return drag
}

/** How long a new order is shown that the stored rows do not have. */
internal const val STORE_MILLIS = 5_000L
