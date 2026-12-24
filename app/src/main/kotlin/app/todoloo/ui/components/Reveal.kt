package app.todoloo.ui.components

import androidx.compose.foundation.lazy.LazyListState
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
