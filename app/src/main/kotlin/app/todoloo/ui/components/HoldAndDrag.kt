package app.todoloo.ui.components

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A finger that is held still and then dragged. [onHold] says whether there is something to drag
 * where it is held. If so the finger is only for that until it is lifted: nothing under it is
 * tapped, scrolled or swiped. [onDrag] gets where it is, and [onEnd] whether it was lifted, or
 * else taken away by something other than the owner.
 */
suspend fun PointerInputScope.detectHoldAndDrag(
    onHold: (Offset) -> Boolean,
    onDrag: (Offset) -> Unit,
    onEnd: (dropped: Boolean) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
    if (!onHold(held.position)) return@awaitEachGesture
    var dropped = false
    try {
        while (true) {
            // In this pass the finger is seen here before anything under it sees it.
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val finger = event.changes.firstOrNull { it.id == held.id } ?: break
            val taken = finger.isConsumed
            event.changes.forEach { it.consume() }
            if (!finger.pressed) {
                dropped = !taken
                break
            }
            onDrag(finger.position)
        }
    } finally {
        onEnd(dropped)
    }
}

/**
 * For fields in something that can be held and dragged: holding does nothing in the field itself
 * unless it is being typed in, which [typing] says.
 */
@Composable
fun HoldToDrag(typing: Boolean, field: @Composable () -> Unit) {
    val usual = LocalViewConfiguration.current
    val patient = remember(usual) {
        object : ViewConfiguration by usual {
            override val longPressTimeoutMillis: Long get() = Long.MAX_VALUE / 2
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides if (typing) usual else patient, content = field)
}

/** Scrolls [scrollable] for as long as a dragged finger is near an edge of what is in view of it. */
class EdgeScroll(private val scrollable: ScrollableState, private val scope: CoroutineScope, density: Density) {
    private val zone = with(density) { 56.dp.toPx() }
    private var scrolling: Job? = null

    /**
     * To be called when the finger moves. [speed] is asked again before every frame, and gives
     * what [speedAt] does or 0 to stop; [onScrolled] is called after each step.
     */
    fun start(speed: () -> Float, onScrolled: () -> Unit) {
        if (scrolling?.isActive == true || speed() == 0f) return
        scrolling = scope.launch {
            var last = withFrameNanos { it }
            while (speed() != 0f) {
                val now = withFrameNanos { it }
                val step = speed() * (now - last) / 1_000_000_000f
                last = now
                if (step != 0f && scrollable.dispatchRawDelta(step) == 0f) break
                onScrolled()
            }
        }
    }

    fun stop() {
        scrolling?.cancel()
    }

    /**
     * How fast to scroll, in pixels a second and down when positive, for a finger that was put
     * down at [from] and is at [y] now, when what is between [start] and [end] is in view. It is
     * faster the nearer the finger is to the edge and the further it went there, so that something
     * can be picked up at an edge and dragged away from it. Never to a side with no more to see.
     */
    fun speedAt(from: Float, y: Float, start: Float, end: Float, moreAbove: Boolean, moreBelow: Boolean): Float {
        val up = if (moreAbove) minOf(start + zone - y, from - y, zone) else 0f
        val down = if (moreBelow) minOf(y - end + zone, y - from, zone) else 0f
        return (if (up > 0f) -up else down.coerceAtLeast(0f)) * ZONES_A_SECOND
    }

    private companion object {
        const val ZONES_A_SECOND = 16
    }
}
