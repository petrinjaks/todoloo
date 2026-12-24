package app.todoloo.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput

/**
 * A lazy column that does not move what is in view when its [items] change:
 * - The first item in view that is still there stays exactly where it is.
 * - A column at its very top stays there, so that what joins above the first item is in view.
 * - When the items are what they were a few changes ago, as after Undo, and nothing was scrolled
 *   since, the column is back where it was then, so that a row that had left the top is there again.
 *
 * [content] makes the column out of [items]. Every item has a key, and an item that moves to
 * another place gets another key, or the column would follow it there. Only with a [drag] can
 * rows change places among each other.
 */
@Composable
fun SteadyColumn(
    items: Any,
    state: LazyListState = rememberLazyListState(),
    drag: RowDrag? = null,
    content: LazyListScope.() -> Unit,
) {
    val places = remember(state) { Places(items) }
    LaunchedEffect(places, drag) {
        snapshotFlow { state.isScrollInProgress || drag != null && (drag.lifted != null || drag.step.drag != null) }
            .collect { if (it) places.earlier.clear() }
    }
    DisposableEffect(places, items) {
        // Called after the change and before the column is laid out with it. A scroll that is
        // going on is not interrupted.
        if (items != places.items && !state.isScrollInProgress) places.keep(state, items, content)
        places.items = items
        onDispose {}
    }
    if (drag == null) {
        LazyColumn(Modifier.fillMaxSize(), state, content = content)
    } else {
        LaunchedEffect(drag, items) { drag.forgetStored() }
        Box(
            Modifier.fillMaxSize().pointerInput(drag) {
                detectHoldAndDrag(onHold = { drag.hold(it.y) }, onDrag = { drag.dragTo(it.y) }, onEnd = drag::end)
            },
        ) {
            LazyColumn(Modifier.fillMaxSize().then(drag.laidOut), state, content = content)
            if (drag.lifted != null) Spacer(Modifier.matchParentSize().clipToBounds().then(drag.over))
        }
    }
}

/** The [items] a column has now, and where it was with those it had [earlier] since it was scrolled. */
private class Places(var items: Any) {
    val earlier = ArrayDeque<Place>()

    fun keep(state: LazyListState, newItems: Any, content: LazyListScope.() -> Unit) {
        val index = state.firstVisibleItemIndex
        val offset = state.firstVisibleItemScrollOffset
        earlier.addFirst(Place(items, index, offset))
        if (earlier.size > MAX_EARLIER) earlier.removeLast()
        val then = earlier.firstOrNull { it.items == newItems }
        when {
            then != null -> state.requestScrollToItem(then.index, then.offset)
            index == 0 && offset == 0 -> state.requestScrollToItem(0)
            else -> {
                val keys = Keys().apply(content)
                state.layoutInfo.visibleItemsInfo.firstOrNull { keys.indexOf(it.key) >= 0 }
                    ?.let { state.requestScrollToItem(keys.indexOf(it.key), -it.offset) }
            }
        }
    }
}

private class Place(val items: Any, val index: Int, val offset: Int)

/** Undo goes one change back, which can reach the column as a few. */
private const val MAX_EARLIER = 6

/** Collects the keys of a column's items without making the items. */
private class Keys : LazyListScope {
    private val keys = ArrayList<Any?>()

    fun indexOf(key: Any): Int = keys.indexOf(key)

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        keys += key
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        repeat(count) { keys += key?.invoke(it) }
    }
}
