package app.todoloo.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.todoloo.LocalAppContainer
import app.todoloo.domain.RepeatLimit
import app.todoloo.domain.RepeatRule
import app.todoloo.ui.calendar.TaskCalendar
import app.todoloo.ui.components.CheckSize
import app.todoloo.ui.components.CheckTarget
import app.todoloo.ui.components.Chip
import app.todoloo.ui.components.ChipRow
import app.todoloo.ui.components.ChipSurface
import app.todoloo.ui.components.DialSheet
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.DialTimePicker
import app.todoloo.ui.components.GlyphKey
import app.todoloo.ui.components.KeyGlyph
import app.todoloo.ui.components.SheetLabel
import app.todoloo.ui.components.onHold
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.TimeOption
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import java.time.LocalTime

/**
 * The task detail sheet wired to its [TaskDetailViewModel] (one per task). It appears once
 * the task has been read, and closes by itself when the task no longer exists.
 */
@Composable
fun TaskDetailRoute(
    taskId: Long,
    onClose: () -> Unit,
    onReminderChosen: (LocalTime) -> Unit,
) {
    val container = LocalAppContainer.current
    val viewModel: TaskDetailViewModel = viewModel(key = "task-$taskId") {
        TaskDetailViewModel(container, taskId, createSavedStateHandle())
    }
    // After a while in another app, such as the calendar, the state starts over as not loaded.
    // Leaving that out keeps the open sheet as it was.
    val loadedState = remember(viewModel) { viewModel.state.filter { it.loaded } }
    val state by loadedState.collectAsStateWithLifecycle(remember(viewModel) { viewModel.state.value })
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestReminderChosen by rememberUpdatedState(onReminderChosen)

    LaunchedEffect(state.missing) {
        if (state.missing) onClose()
    }
    // Notification permission is asked for only when a picked reminder will ring.
    LaunchedEffect(viewModel) {
        viewModel.reminderSet.collect { latestReminderChosen(it) }
    }
    // A destroyed activity (a rotation, or one the system will restore) brings the sheet back.
    DisposableEffect(viewModel) {
        onDispose { if (lifecycle.currentState != Lifecycle.State.DESTROYED) viewModel.sheetClosed() }
    }
    if (state.loaded && !state.missing) {
        TaskDetailSheet(state, viewModel, onClose)
    }
}

/** What the detail sheet shows in place of its fields for a moment. */
enum class DetailMode { Fields, PickDay, PickTime }

/**
 * The detail sheet: the title and the steps under it, editable in place;
 * Day (with "Add to calendar" when the task has one), Reminder, Repeats and List as chip
 * rows; the notes; and, fixed under them, "Delete task" and "Done". Every
 * change is saved without asking; "Done", back and a tap outside close it.
 * "Delete task" does not ask: the screen under the sheet shows the undo bar.
 * The calendar and the time picker replace the fields inside the same sheet, and back
 * returns from them to the fields.
 */
@Composable
fun TaskDetailSheet(
    state: TaskDetailUiState,
    actions: TaskDetailActions,
    onClose: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
) {
    var mode by rememberSaveable(state.taskId) { mutableStateOf(DetailMode.Fields) }
    val focusManager = LocalFocusManager.current

    // Under the scrolling fields, so the keyboard never covers "Delete task" and "Done".
    val fieldsFooter: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Chip(
                "Delete task",
                selected = false,
                onClick = { actions.deleteTask(); onClose() },
                surface = ChipSurface.Panel,
            )
            Chip("Done", selected = true, onClick = onClose, surface = ChipSurface.Panel)
        }
    }

    DialSheet(
        onDismiss = onClose,
        // A picker scrolls on its own, so the fields are where they were when it closes.
        scrollState = if (mode == DetailMode.Fields) scrollState else key(mode) { rememberScrollState() },
        footer = fieldsFooter.takeIf { mode == DetailMode.Fields },
    ) {
        BackHandler(enabled = mode != DetailMode.Fields) { mode = DetailMode.Fields }
        when (mode) {
            DetailMode.Fields -> Fields(
                state = state,
                actions = actions,
                onPickDay = { focusManager.clearFocus(); mode = DetailMode.PickDay },
                onPickTime = { focusManager.clearFocus(); mode = DetailMode.PickTime },
            )
            DetailMode.PickDay -> TaskCalendar(
                today = state.today,
                selected = state.day,
                onPick = { day ->
                    actions.pickDay(day)
                    mode = DetailMode.Fields
                },
                onCancel = { mode = DetailMode.Fields },
            )
            DetailMode.PickTime -> DialTimePicker(
                initial = state.time ?: actions.suggestedTime(),
                onPick = { time ->
                    actions.pickTime(time)
                    mode = DetailMode.Fields
                },
                onCancel = { mode = DetailMode.Fields },
            )
        }
    }
}

@Composable
private fun Fields(
    state: TaskDetailUiState,
    actions: TaskDetailActions,
    onPickDay: () -> Unit,
    onPickTime: () -> Unit,
) {
    DisposableEffect(actions) { onDispose { actions.saveTypedNow() } }

    TitleField(state.taskId, state.title, actions::setTitle)
    Subtasks(state, actions)

    DayLabel(hasDay = state.day != null, event = actions::calendarEvent)
    ChipRow {
        state.dayChips.forEach { chip ->
            Chip(chip.label, chip.selected, surface = ChipSurface.Panel, onClick = {
                if (chip.option == DayOption.Pick) onPickDay() else actions.chooseDay(chip.option)
            })
        }
    }

    SheetLabel("Reminder")
    ChipRow {
        state.timeChips.forEach { chip ->
            Chip(chip.label, chip.selected, surface = ChipSurface.Panel, dot = chip.dot, onClick = {
                when (val option = chip.option) {
                    TimeOption.Pick -> onPickTime()
                    is TimeOption.At, TimeOption.None -> actions.chooseTime(option)
                }
            })
        }
    }
    state.passedLine?.let { line ->
        DialText(
            text = line,
            style = DialType.Caption,
            maxLines = 2,
            modifier = Modifier
                .padding(start = 2.dp, end = 2.dp, top = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }

    SheetLabel("Repeats")
    ChipRow {
        state.repeatChips.forEach { chip ->
            Chip(chip.label, chip.selected, surface = ChipSurface.Panel, onClick = { actions.chooseRepeat(chip.option) })
        }
    }
    state.everyDays?.let { n ->
        DaysStepper(n, RepeatRule.MIN_INTERVAL..RepeatRule.MAX_INTERVAL, TaskDetailUiState::everyDaysLabel, actions::setEveryDays)
    }
    state.repeatLimit?.let { limit ->
        DaysStepper(limit.days, RepeatLimit.CHOICES, { state.limitLabel(limit, it) }, actions::setRepeatDays)
    }

    SheetLabel("List")
    ChipRow {
        state.listChips.forEach { chip ->
            Chip(chip.label, chip.selected, surface = ChipSurface.Panel, onClick = { actions.chooseList(chip.option) })
        }
    }

    SheetLabel("Notes")
    NotesField(state.taskId, state.notes, actions::setNotes)
}

/**
 * Text that flows out of a field as it is typed: [onChange] after every edit (not for the
 * starting text). The field is the owner's; the stored value never overwrites it.
 */
@Composable
internal fun SaveAsTyped(field: TextFieldState, onChange: (String) -> Unit) {
    val latest by rememberUpdatedState(onChange)
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.drop(1).collect { latest(it) }
    }
}

/** The task's title, in the sheet title's style, edited in place. Line breaks are not allowed. */
@Composable
private fun TitleField(taskId: Long, title: String, onChange: (String) -> Unit) {
    val field = key(taskId) { rememberTextFieldState(title) }
    SaveAsTyped(field, onChange)
    val focusManager = LocalFocusManager.current
    BasicTextField(
        state = field,
        textStyle = DialType.Title,
        cursorBrush = SolidColor(DialColors.Ink),
        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
        inputTransformation = InputTransformation.byValue { _, proposed -> oneLine(proposed) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        onKeyboardAction = KeyboardActionHandler { focusManager.clearFocus() },
        modifier = Modifier
            .fillMaxWidth()
            // The same spacing as SheetTitle, so the field sits where the title does.
            .padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = DialDimens.Gap)
            .semantics { contentDescription = "Title" },
    )
}

/**
 * − + "Every 3 days": a number of days within [range], said by [label]. A tap changes it by
 * one. Holding a key runs through the numbers, and [onChange] gets the one it is let go on.
 * The words come last, so the keys stay under the finger as the words change length.
 */
@Composable
private fun DaysStepper(n: Int, range: IntRange, label: (Int) -> String, onChange: (Int) -> Unit) {
    // The number a held key has reached, shown until the stored one has caught up.
    var held by remember(n) { mutableStateOf<Int?>(null) }
    fun shown() = held ?: n
    fun step(by: Int) = (shown() + by).coerceIn(range)

    @Composable
    fun StepKey(glyph: KeyGlyph, description: String, by: Int) = GlyphKey(
        glyph,
        description,
        onClick = { onChange(step(by)) },
        modifier = Modifier.onHold(
            onRepeat = { held = step(by) },
            onEnd = { onChange(shown()) },
        ),
        fill = DialColors.Housing,
        size = 32.dp,
    )

    Row(
        modifier = Modifier.padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepKey(KeyGlyph.Minus, "Fewer days", by = -1)
        Spacer(Modifier.width(8.dp))
        StepKey(KeyGlyph.Plus, "More days", by = 1)
        DialText(
            text = label(shown()),
            style = DialType.Chip,
            maxLines = 2,
            modifier = Modifier.padding(start = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** The notes: several lines on the housing colour. */
@Composable
private fun NotesField(taskId: Long, notes: String, onChange: (String) -> Unit) {
    val field = key(taskId) { rememberTextFieldState(notes) }
    SaveAsTyped(field, onChange)
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(
        state = field,
        textStyle = DialType.Step.copy(lineHeight = DialType.Step.fontSize * 1.4f),
        cursorBrush = SolidColor(DialColors.Ink),
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Notes" },
        decorator = TextFieldDecorator { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .background(DialColors.Housing, shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (field.text.isEmpty()) DialText("Add a note", DialType.Step, color = DialColors.Muted)
                inner()
            }
        },
    )
}

/** A title is one line: a typed or pasted line break becomes a space. */
internal fun oneLine(text: CharSequence): CharSequence =
    if (text.any { it == '\n' || it == '\r' }) text.toString().replace(Regex("[\r\n]+"), " ") else text
