package app.todoloo.preview

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import app.todoloo.LocalAppContainer
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.StepPlace
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.common.UndoUi
import app.todoloo.ui.components.DialPress
import app.todoloo.ui.day.DayActions
import app.todoloo.ui.day.DayOverlay
import app.todoloo.ui.day.DayScreen
import app.todoloo.ui.day.DayUiState
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.QuickAddDraft
import app.todoloo.ui.quickadd.QuickAddUiState
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime

/*
 * Previews live in the debug source set so that nothing here ships in a release. They
 * use InMemoryAppContainer.preview(), frozen on the sample Saturday with the
 * sample tasks, so a rendered screen looks the same whenever it is rendered.
 *
 * The screen is drawn from state built the same way the view model builds it
 * (DayUiState.build over the repository's answer), read synchronously from the
 * in-memory repository so the single rendered frame shows the settled screen.
 */

private val reference: LocalDate = SampleData.REFERENCE_DAY

@Composable
internal fun DayPreview(
    day: LocalDate = reference,
    draft: QuickAddDraft = QuickAddDraft(day = day),
    expanded: Boolean = false,
    overlay: DayOverlay? = null,
    shownList: Long? = SampleData.HOME,
    prepare: suspend (InMemoryAppContainer) -> UndoUi? = { null },
) {
    val container = remember { InMemoryAppContainer.preview() }
    val undo = remember { runBlocking { prepare(container) } }
    val state = remember {
        runBlocking {
            val today = container.today.today.value
            DayUiState.build(
                today = today,
                day = day,
                open = container.tasks.observeOpenForDay(day, today).first(),
                done = container.tasks.observeDoneForDay(day, today).first(),
                lists = container.lists.getLists(),
                shownList = shownList,
            )
        }
    }
    val lists = remember { runBlocking { container.lists.getLists() } }
    val quickAdd = QuickAddUiState.build(draft, reference, SettingsRepository.DEFAULT_PRESET_TIMES, lists, allowNoDay = false)
    CompositionLocalProvider(LocalAppContainer provides container, LocalIndication provides DialPress) {
        DayScreen(
            state = state,
            quickAdd = quickAdd,
            undo = undo,
            actions = NoDayActions,
            onOpenLists = {},
            onOpenTask = {},
            onReminderChosen = {},
            initialOverlay = overlay,
            initialQuickAddExpanded = expanded,
        )
    }
}

/** Today with the input focused and both chip rows showing. */
@Preview(name = "Today", widthDp = 360, heightDp = 720)
@Composable
fun TodayPreview() = DayPreview(expanded = true)

/** Every task of the day, each row naming its list. */
@Preview(name = "Today, all lists", widthDp = 360, heightDp = 720)
@Composable
fun TodayAllPreview() = DayPreview(shownList = null)

/** Two steps under "Pay the fee" of "Renew passport", one of them done. */
internal suspend fun addNestedSteps(container: InMemoryAppContainer) {
    val fee = container.tasks.observeTask(SampleData.RENEW_PASSPORT).first()!!.steps.single { it.title == "Pay the fee" }
    val card = container.tasks.addStep(SampleData.RENEW_PASSPORT, "Find the card", StepPlace(parentId = fee.id))
    container.tasks.addStep(SampleData.RENEW_PASSPORT, "Keep the receipt", StepPlace(parentId = fee.id))
    container.tasks.setStepDone(card, done = true)
}

/** A task with its steps under it, and steps under one of those. */
@Preview(name = "Today, subtasks", widthDp = 360, heightDp = 720)
@Composable
fun TodaySubtasksPreview() = DayPreview(shownList = null, prepare = { container -> addNestedSteps(container); null })

/** A task being typed, set for tomorrow with the 14:55 reminder: three taps from here. */
@Preview(name = "Today, adding", widthDp = 360, heightDp = 720)
@Composable
fun TodayAddingPreview() = DayPreview(
    draft = QuickAddDraft(text = "Buy milk", day = reference.plusDays(1), time = LocalTime.of(14, 55)),
    expanded = true,
)

/** Just after ticking "Send the revised offer" in Work: it is under Done today, with the undo bar. */
@Preview(name = "Today, undo", widthDp = 360, heightDp = 720)
@Composable
fun TodayUndoPreview() = DayPreview(
    shownList = SampleData.WORK,
    prepare = { container ->
        container.tasks.complete(11L)
        UndoUi("Finished: Send the revised offer") {}
    },
)

/** Tomorrow: today's key stays yellow, the shown day's key is ink. */
@Preview(name = "Tomorrow", widthDp = 360, heightDp = 720)
@Composable
fun TomorrowPreview() = DayPreview(day = reference.plusDays(1))

/** A day with nothing on it: one quiet line. */
@Preview(name = "Empty day", widthDp = 360, heightDp = 720)
@Composable
fun EmptyDayPreview() = DayPreview(day = reference.plusDays(4))

/** "Pick a day" from the header: the calendar sheet. */
@Preview(name = "Calendar", widthDp = 360, heightDp = 720)
@Composable
fun CalendarPreview() = DayPreview(overlay = DayOverlay.JumpToDay)

/** "Pick a time" from the reminder chips: the time picker sheet. */
@Preview(name = "Time picker", widthDp = 360, heightDp = 720)
@Composable
fun TimePickerPreview() = DayPreview(
    draft = QuickAddDraft(text = "Call the garage", day = reference, time = LocalTime.of(16, 35)),
    expanded = true,
    overlay = DayOverlay.TaskTime,
)

/** Does nothing: previews draw one frame. */
internal object NoDayActions : DayActions {
    override fun selectDay(day: LocalDate) = Unit
    override fun showToday() = Unit
    override fun showList(listId: Long?) = Unit
    override fun complete(taskId: Long, holdMillis: Long) = Unit
    override fun undo() = Unit
    override fun reopen(taskId: Long) = Unit
    override fun setStepDone(stepId: Long, done: Boolean) = Unit
    override fun moveLater(taskId: Long) = Unit
    override fun delete(taskId: Long) = Unit
    override fun reorder(taskId: Long, toId: Long) = Unit
    override fun reorderStep(stepId: Long, toId: Long) = Unit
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
