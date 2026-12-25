package app.todoloo.ui.day

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.todoloo.ui.calendar.TaskCalendar
import app.todoloo.ui.common.UndoUi
import app.todoloo.ui.components.DayKeyRow
import app.todoloo.ui.components.DialMotion
import app.todoloo.ui.components.DialSheet
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.DialTimePicker
import app.todoloo.ui.components.GlyphKey
import app.todoloo.ui.components.KeyGlyph
import app.todoloo.ui.components.ListKeyRow
import app.todoloo.ui.components.SectionLabel
import app.todoloo.ui.components.SteadyColumn
import app.todoloo.ui.components.TaskRow
import app.todoloo.ui.components.UndoBar
import app.todoloo.ui.components.panelRows
import app.todoloo.ui.components.rememberReduceMotion
import app.todoloo.ui.components.rememberRowDrag
import app.todoloo.ui.components.reveal
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.QuickAddBar
import app.todoloo.ui.quickadd.QuickAddUiState
import app.todoloo.ui.quickadd.TimeOption
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType
import java.time.LocalTime

/** Which sheet is open over the day screen. */
enum class DayOverlay {
    /** The calendar, to show another day. */
    JumpToDay,

    /** The calendar, to give the new task a day. */
    TaskDay,

    /** The time picker, to give the new task a reminder. */
    TaskTime,
}

/**
 * The day screen, for Today or any other day: header, list keys, day keys, the task panel,
 * the Done section and the quick-add bar, all drawn from [state] and [quickAdd].
 *
 * [onReminderChosen] is called whenever the new task is given a reminder time that can
 * still ring, so the caller can ask for notification permission at that moment. [notice]
 * is a quiet line shown where the undo bar goes, while there is no undo bar. [finishing]
 * are the rows just ticked, drawn finished while they wait to move to Done.
 *
 * [initialOverlay] and [initialQuickAddExpanded] let previews show those states.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayScreen(
    state: DayUiState,
    quickAdd: QuickAddUiState,
    undo: UndoUi?,
    actions: DayActions,
    onOpenLists: () -> Unit,
    onOpenTask: (Long) -> Unit,
    onReminderChosen: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    notice: String? = null,
    finishing: Set<Long> = emptySet(),
    initialOverlay: DayOverlay? = null,
    initialQuickAddExpanded: Boolean = false,
) {
    var overlay by rememberSaveable { mutableStateOf(initialOverlay) }
    var inputFocused by remember { mutableStateOf(false) }
    val expanded = inputFocused || initialQuickAddExpanded
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val reduce = rememberReduceMotion()
    val window = roomUnderStatusBar()
    // Too low for another row, but wide enough to have the list keys in the header.
    val keysInHeader = window.height < 480.dp && window.width >= 600.dp

    fun finish(id: Long) = actions.complete(id, holdMillis = if (reduce) 0L else DialMotion.FINISH_HOLD)

    /** Asks for notification permission only for a reminder that will actually ring. */
    fun reminderChosen(time: LocalTime) {
        if (actions.quickAddReminderCanRing()) onReminderChosen(time)
    }

    fun openPicker(which: DayOverlay) {
        keyboard?.hide()
        overlay = which
    }

    fun closePicker() {
        overlay = null
        if (inputFocused) keyboard?.show()
    }

    BackHandler(enabled = !state.isToday && !inputFocused && overlay == null) { actions.showToday() }
    BackHandler(enabled = inputFocused && overlay == null) { focusManager.clearFocus() }

    Box(modifier.fillMaxSize().background(DialColors.Housing)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = DialDimens.ScreenPadding, end = DialDimens.ScreenPadding, top = 16.dp, bottom = DialDimens.ScreenPadding),
        ) {
            Header(state, onPickDay = { openPicker(DayOverlay.JumpToDay) }, onOpenLists = onOpenLists) {
                if (keysInHeader) ListKeys(state, actions, reduce, Modifier.weight(1.5f).padding(horizontal = 12.dp))
            }
            // While typing on a short screen the chips take the place of the keys.
            if (!expanded || window.height >= ROOM_FOR_KEYS_AND_CHIPS || !WindowInsets.isImeVisible) {
                if (!keysInHeader) ListKeys(state, actions, reduce, Modifier.padding(bottom = 6.dp))
                DayKeys(state, actions, reduce, onPickDay = { openPicker(DayOverlay.JumpToDay) })
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                Tasks(
                    state = state,
                    finishing = finishing,
                    onFinish = ::finish,
                    onReopen = actions::reopen,
                    // Opening a task puts the keyboard away if the add bar had it.
                    onOpenTask = { id ->
                        focusManager.clearFocus()
                        onOpenTask(id)
                    },
                    onMoveLater = actions::moveLater,
                    onDelete = actions::delete,
                    onStepDone = actions::setStepDone,
                    onReorder = actions::reorder,
                    onReorderStep = actions::reorderStep,
                )
                if (undo != null) {
                    UndoBar(
                        message = undo.message,
                        onUndo = actions::undo,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                } else if (notice != null) {
                    UndoBar(message = notice, onUndo = null, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }

            QuickAddBar(
                state = quickAdd,
                expanded = expanded,
                onTextChange = actions::setQuickAddText,
                onSubmit = { actions.submitQuickAdd() },
                onDayOption = { option ->
                    if (option == DayOption.Pick) {
                        openPicker(DayOverlay.TaskDay)
                    } else {
                        actions.chooseDayOption(option)
                        quickAdd.time?.let(::reminderChosen)
                    }
                },
                onTimeOption = { option ->
                    when (option) {
                        TimeOption.Pick -> openPicker(DayOverlay.TaskTime)
                        is TimeOption.At -> {
                            actions.chooseTimeOption(option)
                            reminderChosen(option.time)
                        }
                        TimeOption.None -> actions.chooseTimeOption(option)
                    }
                },
                onListOption = actions::chooseListOption,
                onFocusChanged = { focused ->
                    if (inputFocused && !focused) actions.resetQuickAdd()
                    inputFocused = focused
                },
                focusRequester = focusRequester,
                modifier = Modifier.padding(top = DialDimens.Gap),
            )
        }

        when (overlay) {
            DayOverlay.JumpToDay -> DialSheet(onDismiss = ::closePicker) {
                TaskCalendar(
                    today = state.today,
                    selected = state.day,
                    onPick = { day ->
                        actions.selectDay(day)
                        closePicker()
                    },
                    onCancel = ::closePicker,
                )
            }
            DayOverlay.TaskDay -> DialSheet(onDismiss = ::closePicker) {
                TaskCalendar(
                    today = state.today,
                    selected = quickAdd.day,
                    onPick = { day ->
                        actions.pickQuickAddDay(day)
                        quickAdd.time?.let(::reminderChosen)
                        closePicker()
                    },
                    onCancel = ::closePicker,
                )
            }
            DayOverlay.TaskTime -> DialSheet(onDismiss = ::closePicker) {
                DialTimePicker(
                    initial = quickAdd.time ?: actions.suggestedTime(),
                    onPick = { time ->
                        actions.pickQuickAddTime(time)
                        reminderChosen(time)
                        closePicker()
                    },
                    onCancel = ::closePicker,
                )
            }
            null -> Unit
        }
    }
}

/** The date and the shown list, [middle], then the count of open tasks and the calendar and lists keys. */
@Composable
private fun Header(state: DayUiState, onPickDay: () -> Unit, onOpenLists: () -> Unit, middle: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = DialDimens.Gap),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            val caption = if (state.listName.isEmpty()) state.weekday else "${state.weekday} · ${state.listName}"
            DialText(caption, DialType.Caption)
            DialText(state.date, DialType.Date)
        }
        middle()
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.openCount.isNotEmpty()) {
                DialText(state.openCount, DialType.Caption)
                Spacer(Modifier.width(8.dp))
            }
            GlyphKey(KeyGlyph.Calendar, "Pick a day", onClick = onPickDay)
            Spacer(Modifier.width(6.dp))
            GlyphKey(KeyGlyph.Lists, "Lists", onClick = onOpenLists)
        }
    }
}

/** The height under the status bar from which the keys, the chips and a task fit above a keyboard of usual height. */
private val ROOM_FOR_KEYS_AND_CHIPS = 760.dp

/** The window without the status bar. The keyboard does not change it. */
@Composable
private fun roomUnderStatusBar(): DpSize {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val height = window.height - WindowInsets.statusBars.getTop(density)
    return with(density) { DpSize(window.width.toDp(), height.toDp()) }
}

@Composable
private fun ListKeys(state: DayUiState, actions: DayActions, reduce: Boolean, modifier: Modifier) {
    val shown = state.listKeys.indexOfFirst { it.selected }
    val first = if (shown < 4) 0 else shown - 1
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = first)
    LaunchedEffect(shown) { listState.reveal(shown, first, reduce) }
    ListKeyRow(
        keys = state.listKeys,
        onShow = actions::showList,
        state = listState,
        modifier = modifier,
    )
}

@Composable
private fun DayKeys(state: DayUiState, actions: DayActions, reduce: Boolean, onPickDay: () -> Unit) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = firstKeyFor(state.dayKeys.indexOf(state.day)),
    )
    LaunchedEffect(state.day, state.dayKeys.first()) {
        val index = state.dayKeys.indexOf(state.day)
        listState.reveal(index, first = firstKeyFor(index), reduce)
    }
    DayKeyRow(
        days = state.dayKeys,
        today = state.today,
        selected = state.day,
        onSelect = actions::selectDay,
        onPickDay = onPickDay,
        state = listState,
        modifier = Modifier.padding(bottom = DialDimens.Gap),
    )
}

/**
 * The first day key to show so that the key at [index] is visible: the start of the row
 * (today stays in view) for the first week, otherwise three keys before it.
 */
private fun firstKeyFor(index: Int): Int = if (index < 7) 0 else index - 3

@Composable
private fun Tasks(
    state: DayUiState,
    finishing: Set<Long>,
    onFinish: (Long) -> Unit,
    onReopen: (Long) -> Unit,
    onOpenTask: (Long) -> Unit,
    onMoveLater: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onStepDone: (stepId: Long, done: Boolean) -> Unit,
    onReorder: (taskId: Long, toId: Long) -> Unit,
    onReorderStep: (stepId: Long, toId: Long) -> Unit,
) {
    // A day can have any number of tasks: each, with its steps, is made as it scrolls into view.
    // Another day or list opens at its top.
    val listState = key(state.day, state.shownList) { rememberLazyListState() }
    val drag = rememberRowDrag(listState, listOf(state.open), onReorder, onReorderStep)

    SteadyColumn(state, listState, drag) {
        if (state.open.isNotEmpty()) {
            val rows = drag.arranged(state.open)
            panelRows(rows.size, key = { rows[it].key }, drag) { i, modifier, showDivider ->
                val row = rows[i]
                TaskRow(
                    model = row,
                    onToggle = { onFinish(row.id) },
                    onOpen = { onOpenTask(row.id) },
                    modifier = modifier,
                    showDivider = showDivider,
                    finishing = row.id in finishing,
                    moveLabel = state.moveLaterLabel,
                    onMove = { onMoveLater(row.id) },
                    onDelete = { onDelete(row.id) },
                    onStepDone = onStepDone,
                    onMoveUp = if (i > 0) ({ drag.moveByOne(row.key, down = false) }) else null,
                    onMoveDown = if (i < rows.lastIndex) ({ drag.moveByOne(row.key, down = true) }) else null,
                    stepDrag = drag.stepIn(row),
                    onReorderStep = onReorderStep,
                )
            }
        } else if (state.loaded) {
            item("empty") {
                DialText(
                    text = state.emptyLine,
                    style = DialType.Caption,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                )
            }
        }
        if (state.done.isNotEmpty()) {
            item("done") { SectionLabel(state.doneLabel) }
            // A task just finished can still be among the open ones for a moment. Its keys differ.
            panelRows(state.done.size, key = { state.done[it].key }) { i, modifier, showDivider ->
                val row = state.done[i]
                TaskRow(
                    model = row,
                    onToggle = { onReopen(row.id) },
                    onOpen = { onOpenTask(row.id) },
                    modifier = modifier,
                    showDivider = showDivider,
                    onDelete = { onDelete(row.id) },
                )
            }
        }
        // Room for the undo bar, so it never hides the last row for good.
        item("space") { Spacer(Modifier.height(DialDimens.RowHeight + DialDimens.Gap)) }
    }
}
