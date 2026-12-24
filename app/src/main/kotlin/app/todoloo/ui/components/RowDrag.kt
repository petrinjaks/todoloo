package app.todoloo.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import kotlinx.coroutines.CoroutineScope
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

/** Puts the task [id] right after the task [beside], or right before it. */
private data class Move(val id: Long, val beside: Long, val after: Boolean) {
    fun <T : DragRow> on(rows: List<T>): List<T> {
        val from = rows.indexOfFirst { it.key.id == id }
        val other = rows.indexOfFirst { it.key.id == beside }
        if (from < 0 || other < 0) return rows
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
    internal var panels: List<List<DragRow>> = emptyList()
    internal var haptics: HapticFeedback? = null
    internal var reduce = false
    internal var onReorder: (taskId: Long, toId: Long) -> Unit = { _, _ -> }

    private val rowHeight = with(density) { DialDimens.RowHeight.toPx() }
    private val stepHeight = with(density) { DialDimens.StepRowHeight.toPx() }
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
    private var stored = false

    /** Where the finger was put down in the column and where it is, and how far under the top of the row that was. */
    private var from = 0f
    private var finger = 0f
    private var grab = 0f

    /** The [rows] in the order to show them in. */
    fun <T : DragRow> arranged(rows: List<T>): List<T> = move?.on(rows) ?: rows

    /** The step that is dragged in this [row], if any. */
    fun stepIn(row: DragRow): StepDrag? =
        step.drag?.takeIf { stepRow == row.key && it.lines == row.steps.toLines() }

    /** To be called when the stored rows have changed: forgets what they have by now. */
    internal fun forgetStored() {
        if (stored && panels.all { arranged(it) === it }) move = null
        if (step.drag != null) step.shown(rowOf(stepRow)?.steps.orEmpty().toLines())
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
            stored = false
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
        val held = lifted?.takeIf { !stored } ?: return
        val to = move?.let { placeTakenBy(it) }
        if (dropped && to != null) store(held.id, to) else if (move != null) arrange(null)
        scope.launch {
            try {
                val from = top
                animate(0f, 1f, animationSpec = dialTween(reduce)) { part, _ ->
                    itemOf(held)?.let { top = from + (it.offset - from) * part }
                }
            } finally {
                lifted = null
            }
        }
    }

    /** Moves the row by one place, down when [down] and otherwise up, without a finger. */
    fun moveByOne(key: RowKey, down: Boolean) {
        val rows = panelOf(key) ?: return
        val beside = rows.getOrNull(rows.indexOfFirst { it.key == key } + (if (down) 1 else -1))?.key
        if (key.isBeside(beside)) onReorder(key.id, beside!!.id)
    }

    /** The task whose place the moved one takes, or null when that is its own. */
    private fun placeTakenBy(move: Move): Long? {
        val rows = panels.firstOrNull { rows -> rows.any { it.key.id == move.id } } ?: return null
        return rows[move.on(rows).indexOfFirst { it.key.id == move.id }].key.id.takeIf { it != move.id }
    }

    private fun store(taskId: Long, toId: Long) {
        stored = true
        val dropped = move
        onReorder(taskId, toId)
        // The rows soon have it. If they never do, they are shown as they are stored.
        scope.launch {
            delay(STORE_MILLIS)
            if (move === dropped) move = null
        }
    }

    /** Shows the rows with this [move]. What is at the top of the column does not take the column along. */
    private fun arrange(move: Move?) {
        this.move = move
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
    }

    private fun itemOf(key: RowKey?): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /** Takes what is held to the finger. */
    private fun follow() {
        step.held?.let { drag -> itemOf(stepRow)?.let { drag.dragTo(finger - it.offset - grab) } }
        val held = lifted ?: return
        val group = groupOf(held) ?: return
        val items = group.items
        val size = items[group.held].size
        top = (finger - grab)
            .coerceAtMost(if (group.end == null) Float.MAX_VALUE else group.end - size)
            .coerceAtLeast(group.start ?: -Float.MAX_VALUE)

        // It takes the place of the last row whose middle it has passed.
        val below = (group.last downTo group.held + 1).firstOrNull { top + size > items[it].offset + items[it].size / 2f }
        val above = (group.first until group.held).firstOrNull { top < items[it].offset + items[it].size / 2f }
        val passed = items[below ?: above ?: return].key as RowKey
        val next = Move(held.id, passed.id, after = below != null)
        if (next != move) arrange(next)
    }

    /**
     * The rows in view that the held one is dragged among, from [first] to [last] of the [items]
     * in view, with itself at [held]. [start] and [end] are where all such rows start and end, or
     * null when more of them can be out of view.
     */
    private class Group(val items: List<LazyListItemInfo>, val held: Int, val first: Int, val last: Int, val start: Float?, val end: Float?)

    private fun groupOf(key: RowKey): Group? {
        val items = list.layoutInfo.visibleItemsInfo
        val held = items.indexOfFirst { it.key == key }
        if (held < 0) return null
        var first = held
        while (first > 0 && key.isBeside(items[first - 1].key)) first--
        var last = held
        while (last < items.lastIndex && key.isBeside(items[last + 1].key)) last++
        val start = items[first].offset.toFloat().takeIf { first > 0 || items[first].index == 0 }
        val end = (items[last].offset + items[last].size).toFloat()
            .takeIf { last < items.lastIndex || items[last].index == list.layoutInfo.totalItemsCount - 1 }
        return Group(items, held, first, last, start, end)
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
            val group = groupOf(lifted ?: return 0f) ?: return 0f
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
    SideEffect {
        drag.panels = panels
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
