package app.todoloo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * The input pill: one line of text on a panel-coloured pill, 44 dp tall, with a muted
 * [placeholder] while empty. The keyboard's action key calls [onDone] and does not close
 * the keyboard, so several tasks can be typed in a row.
 *
 * [value] is the text held by the caller's state: the field starts from it, reports
 * typing through [onValueChange], and empties when the caller empties [value].
 *
 * Inside a panel or sheet pass [fill] = housing, as chips do.
 *
 * [field] lets a caller that acts on the text (an add key outside the pill) read what is
 * in the field at that very moment, rather than the last value [onValueChange] reported.
 */
@Composable
fun InputPill(
    value: String,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fill: Color = DialColors.Panel,
    field: TextFieldState = rememberTextFieldState(value),
) {
    val latestChange = rememberUpdatedState(onValueChange)
    // Typing flows out through onValueChange; the only change that flows in is the caller
    // emptying the text (after an add). Copying every value back in could undo a fast
    // keystroke that the caller has not seen yet.
    LaunchedEffect(value) {
        if (value.isEmpty() && field.text.isNotEmpty()) field.setTextAndPlaceCursorAtEnd("")
    }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { latestChange.value(it) }
    }
    val shape = RoundedCornerShape(DialDimens.AddKey / 2)
    BasicTextField(
        state = field,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = DialType.Input,
        cursorBrush = SolidColor(DialColors.Ink),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done,
        ),
        // Not calling the default action keeps the keyboard open for the next task.
        onKeyboardAction = KeyboardActionHandler { onDone() },
        modifier = modifier,
        decorator = TextFieldDecorator { innerField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DialDimens.AddKey)
                    .background(fill, shape)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (field.text.isEmpty()) DialText(placeholder, DialType.Input, color = DialColors.Muted)
                innerField()
            }
        },
    )
}
