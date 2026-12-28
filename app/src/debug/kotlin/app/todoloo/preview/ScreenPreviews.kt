package app.todoloo.preview

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import app.todoloo.LocalAppContainer
import app.todoloo.domain.CalendarEvent
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.NewTask
import app.todoloo.domain.ReminderStatus
import app.todoloo.domain.RepeatKind
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.SettingsRepository
import app.todoloo.fake.FixedReminderHealth
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.components.DialPress
import app.todoloo.ui.detail.TaskDetailActions
import app.todoloo.ui.detail.TaskDetailSheet
import app.todoloo.ui.detail.TaskDetailUiState
import app.todoloo.ui.list.ListActions
import app.todoloo.ui.list.ListOverlay
import app.todoloo.ui.list.ListScreen
import app.todoloo.ui.list.ListUiState
import app.todoloo.ui.lists.ListsActions
import app.todoloo.ui.lists.ListsScreen
import app.todoloo.ui.lists.ListsUiState
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.QuickAddDraft
import app.todoloo.ui.quickadd.QuickAddUiState
import app.todoloo.ui.quickadd.TimeOption
import app.todoloo.ui.settings.BackupNote
import app.todoloo.ui.settings.SettingsActions
import app.todoloo.ui.settings.SettingsScreen
import app.todoloo.ui.settings.SettingsUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalTime

/*
 * Previews of the Lists screen, a list screen, the task detail sheet and Settings, drawn
 * from state built the way the view models build it, over InMemoryAppContainer.preview()
 * (the sample Saturday and its tasks).
 */

private val reference: LocalDate = SampleData.REFERENCE_DAY

@Composable
private fun Dial(container: InMemoryAppContainer, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppContainer provides container, LocalIndication provides DialPress) {
        content()
    }
}

/** The Lists screen: All, then Home, then the owner's lists with their open counts. */
@Preview(name = "Lists", widthDp = 360, heightDp = 720)
@Composable
fun ListsPreview() {
    val container = remember { InMemoryAppContainer.preview() }
    val state = remember { runBlocking { ListsUiState.build(container.lists.observeLists().first(), container.tasks.observeOpenCount().first()) } }
    Dial(container) {
        ListsScreen(state, newListName = "", actions = NoListsActions, onBack = {}, onOpenAll = {}, onOpenList = {}, onOpenSettings = {})
    }
}

@Composable
private fun ListPreview(
    listId: Long?,
    doneExpanded: Boolean = false,
    overlay: ListOverlay? = null,
    draft: QuickAddDraft = QuickAddDraft(),
    expanded: Boolean = false,
    prepare: suspend (InMemoryAppContainer) -> Unit = {},
) {
    val container = remember { InMemoryAppContainer.preview() }
    val state = remember {
        runBlocking {
            prepare(container)
            if (listId == null) {
                ListUiState.buildAll(container.tasks.observeAll().first(), reference, doneExpanded)
            } else {
                ListUiState.build(
                    listId, container.lists.getLists(), container.tasks.observeList(listId).first(), reference, doneExpanded,
                )
            }
        }
    }
    val lists = remember { runBlocking { container.lists.getLists() } }
    val quickAdd = QuickAddUiState.build(draft, reference, SettingsRepository.DEFAULT_PRESET_TIMES, lists, allowNoDay = true)
    Dial(container) {
        ListScreen(
            state = state,
            quickAdd = quickAdd,
            undo = null,
            notice = null,
            today = reference,
            actions = NoListActions,
            onBack = {},
            onOpenTask = {},
            onReminderChosen = {},
            initialOverlay = overlay,
            initialQuickAddExpanded = expanded,
        )
    }
}

/** Some extra tasks for the Home list, so every section has rows. */
private suspend fun fillHome(container: InMemoryAppContainer) {
    val tasks = container.tasks
    tasks.add(NewTask("Fix the shed door", SampleData.HOME))
    tasks.add(NewTask("Book the chimney sweep", SampleData.HOME, day = reference.plusDays(9)))
    val a = tasks.add(NewTask("Return the drill", SampleData.HOME, day = reference))
    val b = tasks.add(NewTask("Hang the new lamp", SampleData.HOME, day = reference))
    tasks.complete(a)
    tasks.complete(b)
}

/** A list screen: No day, Scheduled with each row's day, and Done closed with its count. */
@Preview(name = "List", widthDp = 360, heightDp = 720)
@Composable
fun ListScreenPreview() = ListPreview(SampleData.HOME, prepare = ::fillHome)

/** The same list with Done opened, and "Clear done tasks" under it. */
@Preview(name = "List, done open", widthDp = 360, heightDp = 720)
@Composable
fun ListDoneOpenPreview() = ListPreview(SampleData.HOME, doneExpanded = true, prepare = ::fillHome)

/** Adding on a list screen: no day by default, and the reminder chips are there too. */
@Preview(name = "List, adding", widthDp = 360, heightDp = 720)
@Composable
fun ListAddingPreview() = ListPreview(SampleData.WORK, draft = QuickAddDraft(text = "Draft the budget", listId = SampleData.WORK), expanded = true)

/** "Edit" on a list: change its name or colour, or start deleting it. */
@Preview(name = "List, edit", widthDp = 360, heightDp = 720)
@Composable
fun ListEditPreview() = ListPreview(SampleData.WORK, overlay = ListOverlay.Edit)

/** Deleting a list asks first and says where its tasks go. */
@Preview(name = "List, delete", widthDp = 360, heightDp = 720)
@Composable
fun ListDeletePreview() = ListPreview(SampleData.WORK, overlay = ListOverlay.ConfirmDelete)

/** "Edit" on Home: its name and colour can change, but there is no "Delete list". */
@Preview(name = "Home, edit", widthDp = 360, heightDp = 720)
@Composable
fun HomeEditPreview() = ListPreview(SampleData.HOME, overlay = ListOverlay.Edit)

/** All: every task with its list's name, and no "Edit" key. */
@Preview(name = "All", widthDp = 360, heightDp = 720)
@Composable
fun AllPreview() = ListPreview(listId = null, doneExpanded = true, prepare = ::fillHome)

@Composable
private fun DetailPreview(
    taskId: Long = SampleData.RENEW_PASSPORT,
    scrolled: Boolean = false,
    prepare: suspend (InMemoryAppContainer) -> Unit = { container ->
        // The sample sheet has the 14:55 reminder set.
        val task = container.tasks.getTask(SampleData.RENEW_PASSPORT)!!
        container.tasks.update(task.copy(reminderTime = LocalTime.of(14, 55)))
        addNestedSteps(container)
    },
) {
    val container = remember { InMemoryAppContainer.preview() }
    val state = remember {
        runBlocking {
            prepare(container)
            TaskDetailUiState.build(
                taskId,
                container.tasks.observeTask(taskId).first(),
                container.lists.getLists(),
                SettingsRepository.DEFAULT_PRESET_TIMES,
                reference,
            )
        }
    }
    Dial(container) {
        Box(Modifier.fillMaxSize()) {
            DayPreview()
            TaskDetailSheet(
                state = state,
                actions = NoDetailActions,
                onClose = {},
                scrollState = remember { ScrollState(if (scrolled) 10_000 else 0) },
            )
        }
    }
}

/** "Renew passport" in its sheet over Today, with its steps and the steps under one of them. */
@Preview(name = "Detail", widthDp = 360, heightDp = 720)
@Composable
fun DetailSheetPreview() = DetailPreview()

/** The same sheet scrolled to its end: the list and the notes. */
@Preview(name = "Detail, scrolled", widthDp = 360, heightDp = 720)
@Composable
fun DetailScrolledPreview() = DetailPreview(scrolled = true)

/** A carried-over task repeating every 3 days: the picked past day is shown, and no dot. */
@Preview(name = "Detail, carried over", widthDp = 360, heightDp = 720)
@Composable
fun DetailCarriedPreview() = DetailPreview(
    taskId = 12L,
    prepare = { container ->
        val task = container.tasks.getTask(12L)!!
        container.tasks.update(
            task.copy(
                reminderTime = LocalTime.of(8, 10),
                repeatRule = RepeatRule.EveryNDays(3),
            ),
        )
    },
)

@Composable
private fun SettingsPreview(status: ReminderStatus, note: BackupNote? = null, picker: Int? = null) {
    val container = remember { InMemoryAppContainer.preview().also { (it.reminderHealth as FixedReminderHealth).current = status } }
    val state = SettingsUiState.build(
        SettingsRepository.DEFAULT_PRESET_TIMES, status, DeleteFinishedAfter.DEFAULT, finishSound = true, backup = note,
    )
    Dial(container) {
        SettingsScreen(
            state = state,
            version = "0.1.0",
            actions = NoSettingsActions,
            onBack = {},
            onExport = {},
            onImport = {},
            onFix = {},
            initialPresetPicker = picker,
        )
    }
}

private val allWell = ReminderStatus(notificationsAllowed = true, exactAlarmsAllowed = true, batteryUnrestricted = true)

/** Settings with everything in order, just after an export. */
@Preview(name = "Settings", widthDp = 360, heightDp = 720)
@Composable
fun SettingsAllWellPreview() = SettingsPreview(allWell, BackupNote("Backup saved: 3 lists, 12 tasks and 4 subtasks."))

/** Settings when notifications are off and the phone restricts the app. */
@Preview(name = "Settings, problem", widthDp = 360, heightDp = 720)
@Composable
fun SettingsProblemPreview() = SettingsPreview(allWell.copy(notificationsAllowed = false, batteryUnrestricted = false))

/** A preset time being changed. */
@Preview(name = "Settings, preset", widthDp = 360, heightDp = 720)
@Composable
fun SettingsPresetPreview() = SettingsPreview(allWell, picker = 1)

private object NoListsActions : ListsActions {
    override fun setNewListName(name: String) = Unit
    override fun createList(): Boolean = false
}

private object NoListActions : ListActions {
    override fun complete(taskId: Long, holdMillis: Long) = Unit
    override fun undo() = Unit
    override fun reopen(taskId: Long) = Unit
    override fun setStepDone(stepId: Long, done: Boolean) = Unit
    override fun moveToTomorrow(taskId: Long) = Unit
    override fun delete(taskId: Long) = Unit
    override fun reorder(taskId: Long, toId: Long) = Unit
    override fun reorderStep(stepId: Long, toId: Long) = Unit
    override fun toggleDone() = Unit
    override fun editList(name: String, colour: Int) = Unit
    override fun deleteList() = Unit
    override fun clearDone() = Unit
    override fun setQuickAddText(text: String) = Unit
    override fun chooseDayOption(option: DayOption) = Unit
    override fun chooseTimeOption(option: TimeOption) = Unit
    override fun chooseListOption(listId: Long?) = Unit
    override fun pickQuickAddDay(day: LocalDate) = Unit
    override fun pickQuickAddTime(time: LocalTime) = Unit
    override fun quickAddReminderCanRing(): Boolean = false
    override fun submitQuickAdd(): Boolean = false
    override fun resetQuickAdd() = Unit
    override fun suggestedTime(): LocalTime = LocalTime.of(15, 0)
}

private object NoDetailActions : TaskDetailActions {
    override fun setTitle(title: String) = Unit
    override fun chooseDay(option: DayOption) = Unit
    override fun pickDay(day: LocalDate) = Unit
    override fun chooseTime(option: TimeOption) = Unit
    override fun pickTime(time: LocalTime) = Unit
    override fun chooseRepeat(kind: RepeatKind) = Unit
    override fun setEveryDays(days: Int) = Unit
    override fun setRepeatDays(days: Int) = Unit
    override fun chooseList(listId: Long?) = Unit
    override fun setNotes(notes: String) = Unit
    override fun setStepDone(stepId: Long, done: Boolean) = Unit
    override fun renameStep(stepId: Long, title: String) = Unit
    override fun deleteStep(stepId: Long) = Unit
    override fun reorderStep(stepId: Long, toId: Long) = Unit
    override var newStep: String = ""
    override fun typeStepAfter(stepId: Long) = Unit
    override fun typeStepUnder(stepId: Long) = Unit
    override fun typeStepLast() = Unit
    override fun addStep(title: String): Boolean = false
    override fun deleteTask() = Unit
    override fun suggestedTime(): LocalTime = LocalTime.of(15, 0)
    override suspend fun calendarEvent(): CalendarEvent? = null
    override fun saveTypedNow() = Unit
}

private object NoSettingsActions : SettingsActions {
    override fun setPreset(index: Int, time: LocalTime) = Unit
    override fun setDeleteFinishedAfter(after: DeleteFinishedAfter) = Unit
    override fun setFinishSound(on: Boolean) = Unit
    override fun refreshStatus() = Unit
    override fun suggestedFileName(): String = "todoloo-backup-2026-12-19.json"
    override fun export(open: () -> OutputStream?) = Unit
    override fun checkImport(open: () -> InputStream?, onBad: () -> Unit) = Unit
    override fun cancelImport() = Unit
    override fun import(open: () -> InputStream?) = Unit
    override fun notificationsAsked() = Unit
    override fun forgetBackupNote() = Unit
}
