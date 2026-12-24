package app.todoloo.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/**
 * Scrolls so that [first] is at the start, unless the item at [index] is already fully in
 * view. With "remove animations" on ([reduce]), the row jumps instead of scrolling. Waits
 * for the first layout, before which nothing is known to be in view.
 */
suspend fun LazyListState.reveal(index: Int, first: Int, reduce: Boolean) {
    if (index < 0) return
    val layout = snapshotFlow { layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
    val fully = layout.visibleItemsInfo.filter { it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset }
    if (fully.any { it.index == index }) return
    if (reduce) scrollToItem(first) else animateScrollToItem(first)
}

/**
 * Keeps in view what is in view when the [items] of a lazy column change. By itself the column
 * stays with the item at its top, by its key, or with the one that takes its place. Two things
 * are missing from that, and are added here:
 * - A column at its very top stays there, so that what joins above the first item is in view.
 * - When the items are what they were before, as after Undo, and nothing was scrolled in between,
 *   the column is back where it was. Otherwise a row that had left the top would come back above it.
 */
@Composable
fun LazyListState.KeepPlace(items: Any) {
    val places = remember(this) { Places(items) }
    LaunchedEffect(places) {
        snapshotFlow { isScrollInProgress }.collect { if (it) places.before = null }
    }
    DisposableEffect(places, items) {
        // Called after the change and before the column is laid out with it.
        if (items != places.items && !isScrollInProgress) {
            val before = places.before ?: Place(places.items, firstVisibleItemIndex, firstVisibleItemScrollOffset).also { places.before = it }
            when {
                items == before.items -> requestScrollToItem(before.index, before.offset)
                firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0 -> requestScrollToItem(0)
            }
        }
        places.items = items
        onDispose {}
    }
}

/** The [items] a lazy column has now, and where it was [before] they first changed since it was scrolled. */
private class Places(var items: Any, var before: Place? = null)

private class Place(val items: Any, val index: Int, val offset: Int)
