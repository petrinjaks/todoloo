package app.todoloo.ui.quickadd

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import app.todoloo.ui.components.ChipSurface
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.InputPill
import app.todoloo.ui.components.rememberReduceMotion
import app.todoloo.ui.components.reveal
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * The quick-add bar: the input pill with the round yellow add key beside it, and, while
 * [expanded] (the input has focus), the day chips, the reminder chips and the list chips
 * under it, and under the reminder chips the muted line saying a chosen reminder has
 * already passed. Where the keyboard leaves too little room for them all, they scroll.
 *
 * Tapping a chip calls [onDayOption], [onTimeOption] or [onListOption] (null: no list); the
 * caller opens the calendar or time picker for the "Pick" options. The add key and the keyboard's action key both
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
    onListOption: (Long?) -> Unit,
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
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                OneLineChips(
                    state.dayChips, onDayOption, Modifier.padding(top = 8.dp),
                    tapLabel = { option ->
                        when (option) {
                            DayOption.NoDay -> "Remove the day"
                            DayOption.Pick -> "Pick another day"
                            is DayOption.On -> null
                        }
                    },
                    cross = { it == DayOption.NoDay },
                )
                if (state.timeChips.isNotEmpty()) {
                    OneLineChips(state.timeChips, onTimeOption, Modifier.padding(top = 8.dp))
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
                OneLineChips(state.listChips, onListOption, Modifier.padding(top = 8.dp), key = { it.option ?: "none" })
            }
        }
    }
}

/**
 * The day, the reminder or the list chips: one line that scrolls sideways, so the bar is as
 * tall with many lists as with two, and there is room for all rows on a short phone. The
 * chosen one is kept in view. [tapLabel] says what a tap on the chosen one still does, and
 * [cross] whether it takes the choice back, see [Chip].
 */
@Composable
private fun <T> OneLineChips(
    chips: List<QuickAddChip<T>>,
    onOption: (T) -> Unit,
    modifier: Modifier = Modifier,
    key: ((QuickAddChip<T>) -> Any)? = null,
    tapLabel: (T) -> String? = { null },
    cross: (T) -> Boolean = { false },
) {
    val chosen = chips.indexOfFirst { it.selected }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = if (chosen < 3) 0 else chosen - 1)
    val reduce = rememberReduceMotion()
    LaunchedEffect(chosen) { listState.reveal(chosen, first = chosen, reduce) }
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(DialDimens.ChipGap),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(chips, key = key) { chip ->
            Chip(
                chip.label,
                chip.selected,
                onClick = { onOption(chip.option) },
                surface = ChipSurface.Housing,
                cross = cross(chip.option),
                tapLabel = if (chip.selected) tapLabel(chip.option) else null,
            )
        }
    }
}
