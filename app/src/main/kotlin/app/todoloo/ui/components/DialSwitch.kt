package app.todoloo.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens

/** A switch: an ink outline with an ink knob at its start when off, filled with ink with the knob at its end when on. */
@Composable
private fun DialSwitch(on: Boolean) {
    val moved by animateFloatAsState(if (on) 1f else 0f, dialTween(rememberReduceMotion()), label = "switch")
    Canvas(Modifier.size(width = 38.dp, height = 22.dp)) {
        val stroke = DialDimens.CheckStroke.toPx()
        val radius = size.height / 2f
        drawRoundRect(DialColors.Ink, cornerRadius = CornerRadius(radius), alpha = moved)
        drawRoundRect(
            color = DialColors.Ink,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(radius - stroke / 2f),
            style = Stroke(stroke),
        )
        drawCircle(
            color = lerp(DialColors.Ink, DialColors.Panel, moved),
            radius = radius - 5.dp.toPx(),
            center = Offset(radius + (size.width - 2 * radius) * (if (layoutDirection == LayoutDirection.Ltr) moved else 1f - moved), radius),
        )
    }
}

/** A [PanelRow] that is switched [on] and off by a tap anywhere on it. It shows no switch while [on] is null, which is not known yet. */
@Composable
fun SwitchRow(title: String, on: Boolean?, onChange: (Boolean) -> Unit, showDivider: Boolean = true) {
    val toggle = if (on == null) {
        Modifier
    } else {
        Modifier.toggleable(on, interactionSource = null, indication = DialPress, role = Role.Switch, onValueChange = onChange)
    }
    PanelRow(title, toggle, showDivider = showDivider) {
        if (on != null) DialSwitch(on)
    }
}
