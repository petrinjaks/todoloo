package app.todoloo.ui.list

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.todoloo.LocalAppContainer
import app.todoloo.ui.calendar.TaskCalendar
import app.todoloo.ui.common.ConfirmSheet
import app.todoloo.ui.common.UndoUi
import app.todoloo.ui.components.Chip
import app.todoloo.ui.components.ChipSurface
import app.todoloo.ui.components.ColourKeys
import app.todoloo.ui.components.DialMotion
import app.todoloo.ui.components.DialSheet
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.DialTimePicker
import app.todoloo.ui.components.InputPill
import app.todoloo.ui.components.ScreenHeader
import app.todoloo.ui.components.SectionLabel
import app.todoloo.ui.components.SheetLabel
import app.todoloo.ui.components.SheetTitle
import app.todoloo.ui.components.SteadyColumn
import app.todoloo.ui.components.TaskRow
import app.todoloo.ui.components.TextKey
import app.todoloo.ui.components.UndoBar
import app.todoloo.ui.components.dialClickable
import app.todoloo.ui.components.panelRows
import app.todoloo.ui.components.rememberReduceMotion
import app.todoloo.ui.components.rememberRowDrag
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.QuickAddBar
import app.todoloo.ui.quickadd.QuickAddUiState
import app.todoloo.ui.quickadd.TimeOption
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType
import kotlinx.coroutines.flow.filter
import java.time.LocalDate
import java.time.LocalTime

/**
 * One list's screen, or All when [listId] is null, wired to its [ListViewModel] (one per
 * list). When the list no longer
 * exists (it was just deleted, or a backup replaced it) [onBack] is called.
 */
@Composable
fun ListRoute(
    listId: Long?,
    onBack: () -> Unit,
    onOpenTask: (Long) -> Unit,
    onReminderChosen: (LocalTime) -> Unit,
) {
    val container = LocalAppContainer.current
    val viewModel: ListViewModel = viewModel(key = "list-${listId ?: "all"}") { ListViewModel(container, listId) }
    // After a while in another app the state starts over as not loaded. Leaving that out keeps
    // the screen as it was, at its place.
    val loadedState = remember(viewModel) { viewModel.state.filter { it.loaded } }
    val state by loadedState.collectAsStateWithLifecycle(remember(viewModel) { viewModel.state.value })
    val quickAdd by viewModel.quickAddState.collectAsStateWithLifecycle()
    val undo by viewModel.undo.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val finishing by viewModel.finishing.collectAsStateWithLifecycle()
    val today by container.today.today.collectAsStateWithLifecycle()

    LaunchedEffect(state.missing) {
        if (state.missing) onBack()
    }

    ListScreen(
        state = state,
        quickAdd = quickAdd,
        undo = undo,
        notice = notice,
        today = today,
        finishing = finishing,
        actions = viewModel,
        onBack = onBack,
        onOpenTask = onOpenTask,
        onReminderChosen = onReminderChosen,
    )
}

/** Which sheet is open over a list screen. */
enum class ListOverlay {
    /** Change the list's name or colour, or start deleting it. */
    Edit,

    /** "Delete this list?" */
    ConfirmDelete,

    /** "Clear 3 done tasks?" */
    ConfirmClear,

    /** The calendar, to give the new task a day. */
    TaskDay,

    /** The time picker, to give the new task a reminder. */
    TaskTime,
}

/**
 * A list's screen, or All: the header with the list's name, the sections No day, Scheduled
 * and Done (closed until opened), and the quick-add bar.
 *
 * [finishing] are the rows just ticked, drawn finished while they wait to move to Done.
 * [onReminderChosen] is called when the new task is given a reminder that can still ring.
 *
 * [initialOverlay] and [initialQuickAddExpanded] let previews show those states.
 */
@Composable
fun ListScreen(
    state: ListUiState,
    quickAdd: QuickAddUiState,
    undo: UndoUi?,
    notice: String?,
    today: LocalDate,
    actions: ListActions,
    onBack: () -> Unit,
    onOpenTask: (Long) -> Unit,
    onReminderChosen: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    finishing: Set<Long> = emptySet(),
    initialOverlay: ListOverlay? = null,
    initialQuickAddExpanded: Boolean = false,
) {
    var overlay by rememberSaveable { mutableStateOf(initialOverlay) }
    var inputFocused by remember { mutableStateOf(false) }
    val expanded = inputFocused || initialQuickAddExpanded
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val reduce = rememberReduceMotion()

    fun finish(id: Long) = actions.complete(id, holdMillis = if (reduce) 0L else DialMotion.FINISH_HOLD)

    /** Asks for notification permission only for a reminder that will actually ring. */
    fun reminderChosen(time: LocalTime) {
        if (actions.quickAddReminderCanRing()) onReminderChosen(time)
    }

    fun openSheet(which: ListOverlay) {
        keyboard?.hide()
        overlay = which
    }

    fun closeSheet() {
        overlay = null
        if (inputFocused) keyboard?.show()
    }

    BackHandler(enabled = inputFocused && overlay == null) { focusManager.clearFocus() }

    Box(modifier.fillMaxSize().background(DialColors.Housing)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = DialDimens.ScreenPadding, end = DialDimens.ScreenPadding, top = 16.dp, bottom = DialDimens.ScreenPadding),
        ) {
            ScreenHeader(caption = "Lists", title = state.name, onBack = onBack) {
                if (state.openCount.isNotEmpty()) {
                    DialText(state.openCount, DialType.Caption)
                }
                if (state.canEdit) {
                    Spacer(Modifier.width(8.dp))
                    TextKey("Edit", onClick = { openSheet(ListOverlay.Edit) })
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                Sections(
                    state = state,
                    finishing = finishing,
                    onFinish = ::finish,
                    actions = actions,
                    // Opening a task puts the keyboard away if the add bar had it.
                    onOpenTask = { id ->
                        focusManager.clearFocus()
                        onOpenTask(id)
                    },
                    onClearDone = { openSheet(ListOverlay.ConfirmClear) },
                )
                if (undo != null) {
                    UndoBar(undo.message, onUndo = actions::undo, modifier = Modifier.align(Alignment.BottomCenter))
                } else if (notice != null) {
                    UndoBar(notice, onUndo = null, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }

            QuickAddBar(
                state = quickAdd,
                expanded = expanded,
                onTextChange = actions::setQuickAddText,
                onSubmit = { actions.submitQuickAdd() },
                onDayOption = { option ->
                    if (option == DayOption.Pick) {
                        openSheet(ListOverlay.TaskDay)
                    } else {
                        actions.chooseDayOption(option)
                        quickAdd.time?.let(::reminderChosen)
                    }
                },
                onTimeOption = { option ->
                    when (option) {
                        TimeOption.Pick -> openSheet(ListOverlay.TaskTime)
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
                modifier = Modifier.padding(top = DialDimens.Gap),
            )
        }

        when (overlay) {
            ListOverlay.Edit -> EditListSheet(
                name = state.name,
                colour = state.colour ?: 0,
                canDelete = state.canDelete,
                onSave = { name, colour -> actions.editList(name, colour); closeSheet() },
                onDelete = { overlay = ListOverlay.ConfirmDelete },
                onDismiss = ::closeSheet,
            )
            ListOverlay.ConfirmDelete -> ConfirmSheet(
                title = "Delete “${state.name}”?",
                message = "Its tasks move to “${state.homeName}”.",
                confirmLabel = "Delete list",
                onConfirm = {
                    overlay = null
                    actions.deleteList()
                },
                onDismiss = ::closeSheet,
            )
            ListOverlay.ConfirmClear -> ConfirmSheet(
                title = ListUiState.clearQuestion(state.done.size),
                message = "They are deleted for good.",
                confirmLabel = "Clear",
                onConfirm = {
                    actions.clearDone()
                    closeSheet()
                },
                onDismiss = ::closeSheet,
            )
            ListOverlay.TaskDay -> DialSheet(onDismiss = ::closeSheet) {
                TaskCalendar(
                    today = today,
                    selected = quickAdd.day,
                    onPick = { day ->
                        actions.pickQuickAddDay(day)
                        quickAdd.time?.let(::reminderChosen)
                        closeSheet()
                    },
                    onCancel = ::closeSheet,
                )
            }
            ListOverlay.TaskTime -> DialSheet(onDismiss = ::closeSheet) {
                DialTimePicker(
                    initial = quickAdd.time ?: actions.suggestedTime(),
                    onPick = { time ->
                        actions.pickQuickAddTime(time)
                        reminderChosen(time)
                        closeSheet()
                    },
                    onCancel = ::closeSheet,
                )
            }
            null -> Unit
        }
    }
}

@Composable
private fun Sections(
    state: ListUiState,
    finishing: Set<Long>,
    onFinish: (Long) -> Unit,
    actions: ListActions,
    onOpenTask: (Long) -> Unit,
    onClearDone: () -> Unit,
) {
    // A list can have any number of tasks: each, with its steps, is made as it scrolls into view.
    val listState = rememberLazyListState()
    val drag = rememberRowDrag(listState, listOf(state.noDay, state.scheduled), actions::reorder, actions::reorderStep)

    SteadyColumn(state, listState, drag) {
        fun openRows(stored: List<ListRowUi>) {
            val rows = drag.arranged(stored)
            panelRows(rows.size, key = { rows[it].key }, drag) { i, modifier, showDivider ->
                val row = rows[i]
                val up = i > 0 && row.key.isBeside(rows[i - 1].key)
                val down = i < rows.lastIndex && row.key.isBeside(rows[i + 1].key)
                TaskRow(
                    model = row.model,
                    onToggle = { onFinish(row.model.id) },
                    onOpen = { onOpenTask(row.model.id) },
                    modifier = modifier,
                    showDivider = showDivider,
                    finishing = row.model.id in finishing,
                    moveLabel = row.moveLabel,
                    onMove = { actions.moveToTomorrow(row.model.id) },
                    onDelete = { actions.delete(row.model.id) },
                    onStepDone = actions::setStepDone,
                    onMoveUp = if (up) ({ drag.moveByOne(row.key, down = false) }) else null,
                    onMoveDown = if (down) ({ drag.moveByOne(row.key, down = true) }) else null,
                    stepDrag = drag.stepIn(row),
                    onReorderStep = actions::reorderStep,
                )
            }
        }

        if (state.loaded && state.noDay.isEmpty() && state.scheduled.isEmpty()) {
            item("empty") {
                DialText(
                    text = state.emptyLine,
                    style = DialType.Caption,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                )
            }
        }
        if (state.noDay.isNotEmpty()) {
            item("no day") { SectionLabel("No day") }
            openRows(state.noDay)
        }
        if (state.scheduled.isNotEmpty()) {
            item("scheduled") { SectionLabel("Scheduled") }
            openRows(state.scheduled)
        }
        if (state.done.isNotEmpty()) {
            item("done") { DoneHeader(state.doneLabel, state.doneExpanded, actions::toggleDone) }
            if (state.doneExpanded) {
                panelRows(state.done.size, key = { state.done[it].key }) { i, modifier, showDivider ->
                    val row = state.done[i]
                    TaskRow(
                        model = row.model,
                        onToggle = { actions.reopen(row.model.id) },
                        onOpen = { onOpenTask(row.model.id) },
                        modifier = modifier,
                        showDivider = showDivider,
                        onDelete = { actions.delete(row.model.id) },
                    )
                }
                if (state.canClearDone) {
                    item("clear") {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                            Chip("Clear done tasks", selected = false, onClick = onClearDone, surface = ChipSurface.Housing)
                        }
                    }
                }
            }
        }
        // Room for the undo bar, so it never hides the last row for good.
        item("space") { Spacer(Modifier.height(DialDimens.RowHeight + DialDimens.Gap)) }
    }
}

/** "Done · 3" with "Show" or "Hide": the whole line opens and closes the section. */
@Composable
private fun DoneHeader(label: String, expanded: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(DialDimens.ChipRadius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(shape)
            .dialClickable(role = Role.Button, onClick = onToggle)
            .semantics {
                heading()
                stateDescription = if (expanded) "Shown" else "Hidden"
            }
            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DialText(label, DialType.Meta, modifier = Modifier.weight(1f))
        DialText(if (expanded) "Hide" else "Show", DialType.Meta, color = DialColors.Ink)
    }
}

/** Change the list's name and colour, or go on to delete it where that is possible. */
@Composable
private fun EditListSheet(
    name: String,
    colour: Int,
    canDelete: Boolean,
    onSave: (name: String, colour: Int) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    // What the sheet opened with, then what was typed and chosen. Not reset when the list is
    // read again, as it is after some time away from the app.
    var text by rememberSaveable { mutableStateOf(name) }
    var chosen by rememberSaveable { mutableIntStateOf(colour) }
    DialSheet(
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (canDelete) Arrangement.SpaceBetween else Arrangement.End) {
                if (canDelete) Chip("Delete list", selected = false, onClick = onDelete, surface = ChipSurface.Panel)
                Row(horizontalArrangement = Arrangement.spacedBy(DialDimens.ChipGap)) {
                    Chip("Cancel", selected = false, onClick = onDismiss, surface = ChipSurface.Panel)
                    Chip("Save", selected = true, onClick = { onSave(text, chosen) }, surface = ChipSurface.Panel)
                }
            }
        },
    ) {
        SheetTitle("Edit list")
        SheetLabel("Name")
        InputPill(
            value = text,
            onValueChange = { text = it },
            onDone = { onSave(text, chosen) },
            placeholder = "List name",
            fill = DialColors.Housing,
        )
        SheetLabel("Colour")
        ColourKeys(chosen, onChoose = { chosen = it })
    }
}
