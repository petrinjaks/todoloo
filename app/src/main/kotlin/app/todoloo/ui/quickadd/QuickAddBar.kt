package app.todoloo.ui.quickadd

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.ui.components.AddKey
import app.todoloo.ui.components.Chip
import app.todoloo.ui.components.ChipRow
import app.todoloo.ui.components.ChipSurface
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.InputPill
import app.todoloo.ui.theme.DialType

/**
 * The quick-add bar: the input pill with the round yellow add key beside it, and, while
 * [expanded] (the input has focus), the day chips and the reminder chips under it, and
 * under those the muted line saying a chosen reminder has already passed.
 *
 * Tapping a chip calls [onDayOption] or [onTimeOption]; the caller opens the calendar
 * or time picker for the "Pick" options. The add key and the keyboard's action key both
 * call [onSubmit], after passing the field's text as it is at that moment to
 * [onTextChange], so a keyboard that commits its last characters and the action in the
 * same frame loses nothing. Chips do not take focus, so the keyboard stays open.
 */
@Composable
fun QuickAddBar(
    state: QuickAddUiState,
    expanded: Boolean,
    onTextChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDayOption: (DayOption) -> Unit,
    onTimeOption: (TimeOption) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    placeholder: String = "Add a task",
) {
    val field = rememberTextFieldState(state.text)
    val submit = {
        onTextChange(field.text.toString())
        onSubmit()
    }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InputPill(
                value = state.text,
                onValueChange = onTextChange,
                onDone = submit,
                placeholder = placeholder,
                field = field,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChanged(it.isFocused) }
                    .semantics { contentDescription = placeholder },
            )
            Spacer(Modifier.width(8.dp))
            AddKey(onClick = submit)
        }
        if (expanded) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                state.dayChips.forEach { chip ->
                    Chip(chip.label, chip.selected, onClick = { onDayOption(chip.option) }, surface = ChipSurface.Housing)
                }
            }
            if (state.timeChips.isNotEmpty()) {
                ChipRow(Modifier.padding(top = 8.dp)) {
                    state.timeChips.forEach { chip ->
                        Chip(chip.label, chip.selected, onClick = { onTimeOption(chip.option) }, surface = ChipSurface.Housing)
                    }
                }
            }
            state.passedLine?.let { line ->
                DialText(
                    text = line,
                    style = DialType.Caption,
                    maxLines = 2,
                    modifier = Modifier
                        .padding(start = 4.dp, end = 4.dp, top = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}
