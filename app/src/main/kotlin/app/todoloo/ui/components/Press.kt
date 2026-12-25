package app.todoloo.ui.components

import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import app.todoloo.ui.theme.DialColors
import kotlinx.coroutines.launch

/**
 * The Dial pressed state: while a finger is down, the element darkens by a faint ink
 * wash, at once, with no ripple and no fade. It is drawn over the element's own bounds,
 * so clip the element to its shape before making it clickable.
 */
object DialPress : IndicationNodeFactory {
    /** How much ink lies over a pressed element. Quiet, but visible on panel and on yellow. */
    internal const val PRESSED_ALPHA = 0.08f

    override fun create(interactionSource: InteractionSource): DelegatableNode = DialPressNode(interactionSource)

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = javaClass.hashCode()
}

private class DialPressNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var pressed = false

    override fun onAttach() {
        coroutineScope.launch {
            var downs = 0
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> downs++
                    is PressInteraction.Release, is PressInteraction.Cancel -> downs = (downs - 1).coerceAtLeast(0)
                }
                val now = downs > 0
                if (now != pressed) {
                    pressed = now
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (pressed) drawRect(DialColors.Ink.copy(alpha = DialPress.PRESSED_ALPHA))
    }
}

/**
 * [clickable] with the Dial pressed state. Every tappable component uses this, so the
 * whole app presses the same way.
 */
fun Modifier.dialClickable(
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = clickable(
    interactionSource = null,
    indication = DialPress,
    enabled = enabled,
    onClickLabel = onClickLabel,
    role = role,
    onClick = onClick,
)

/**
 * For a tappable key that can also be held: after [DialMotion.HOLD_START] calls [onRepeat]
 * every [DialMotion.HOLD_STEP] while the finger stays, then [onEnd] once. The release of a
 * hold is not a tap. A drag that scrolls ends the hold.
 */
@Composable
fun Modifier.onHold(onRepeat: () -> Unit, onEnd: () -> Unit): Modifier {
    val repeat by rememberUpdatedState(onRepeat)
    val end by rememberUpdatedState(onEnd)
    return pointerInput(Unit) {
        // Seen before the key's own tap handling, which is inside this modifier.
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (goneWithin(DialMotion.HOLD_START)) return@awaitEachGesture
            try {
                do repeat() while (!goneWithin(DialMotion.HOLD_STEP, consume = true))
            } finally {
                end()
            }
        }
    }
}

/** Whether the finger is lifted, or taken over by a scroll, within [millis]; [consume] keeps the lift from being a tap. */
private suspend fun AwaitPointerEventScope.goneWithin(millis: Long, consume: Boolean = false): Boolean = try {
    withTimeout(millis) {
        val up = waitForUpOrCancellation(PointerEventPass.Initial)
        if (consume) up?.consume()
        true
    }
} catch (_: PointerEventTimeoutCancellationException) {
    false
}

/**
 * True when the phone's "remove animations" setting is on (animator duration scale 0),
 * and in previews, which show the settled state. Motion in this app checks it and then
 * does not move at all.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val inspection = LocalInspectionMode.current
    val context = LocalContext.current
    return remember(context, inspection) {
        inspection || Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
}

/** A short tween for motion that answers an action, or no motion when [reduce] is true. */
fun <T> dialTween(reduce: Boolean, millis: Int = DialMotion.SHORT): FiniteAnimationSpec<T> =
    if (reduce) snap() else tween(millis)

/** Durations of the few movements the app makes. */
object DialMotion {
    /** Short movements that answer a tap or a drag, such as a sheet sliding or a switch. */
    const val SHORT = 160

    /** Ticking off: the circle, and a task's title being struck through. Over within [FINISH_HOLD] at the phone's normal speed. */
    const val TICK = 360

    /** How long a finished row stays in place, struck through, before it moves to Done. */
    const val FINISH_HOLD = 380L

    /** How long a key is held before it repeats, and how often it does then. */
    const val HOLD_START = 400L
    const val HOLD_STEP = 80L

    /** How long the undo bar stays. */
    const val UNDO_MILLIS = 5_000L
}
