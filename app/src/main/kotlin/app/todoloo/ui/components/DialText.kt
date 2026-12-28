package app.todoloo.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import app.todoloo.ui.theme.DialType

/**
 * Text in a Dial style: a thin wrapper over [BasicText], because there is no Material
 * `Text` in this app. Single-line by default, ending in an ellipsis, since almost every
 * label in the design is one line that must never wrap.
 *
 * [color] and [decoration] override the style's own, so callers can draw the same style
 * muted, on ink, or struck through without defining new styles.
 */
@Composable
fun DialText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    decoration: TextDecoration? = null,
    maxLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val merged = when {
        color == Color.Unspecified && decoration == null -> style
        else -> style.copy(
            color = if (color == Color.Unspecified) style.color else color,
            textDecoration = decoration ?: style.textDecoration,
        )
    }
    BasicText(
        text = text,
        modifier = modifier,
        style = merged,
        onTextLayout = onTextLayout,
        maxLines = maxLines,
        softWrap = maxLines > 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Text styles the components need beyond [DialType]; derived from it, never new values. */
internal object DialTypeExtra {
    /** The big "14:55" readout of the time picker. */
    val Readout: TextStyle = DialType.Date.copy(fontSize = DialType.Date.fontSize * 1.6f, lineHeight = DialType.Date.lineHeight * 1.6f)
}
