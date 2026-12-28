package app.todoloo.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.todoloo.AppContainer
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskList
import app.todoloo.ui.common.NOTICE_MILLIS
import app.todoloo.ui.common.TimedValue
import app.todoloo.ui.common.UndoUi
import app.todoloo.ui.common.Words
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.QuickAddController
import app.todoloo.ui.quickadd.QuickAddUiState
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** What a list screen can ask for. [ListViewModel] does it; previews pass a no-op. */
interface ListActions {
    /**
     * Finishes the task after [holdMillis], during which its row is drawn finished (see
     * [ListViewModel.finishing]). The wait happens in the view model, so leaving the screen
     * or turning the phone in the meantime does not lose the finish. The sound comes at once.
     */
    fun complete(taskId: Long, holdMillis: Long = 0L)
    fun undo()
    fun reopen(taskId: Long)

    /** Ticks or unticks a step of a task in view; see [app.todoloo.domain.TaskRepository.setStepDone]. */
    fun setStepDone(stepId: Long, done: Boolean)

    /** Swipe right: the task goes to tomorrow, whether it had a day or not. */
    fun moveToTomorrow(taskId: Long)

    /** Swipe left: the task is deleted, finished or not. */
    fun delete(taskId: Long)

    /** A task or a step was dragged to the place of another one; see [app.todoloo.domain.TaskRepository.reorder]. */
    fun reorder(taskId: Long, toId: Long)
    fun reorderStep(stepId: Long, toId: Long)
    fun toggleDone()

    /** Saves the list's name and its colour number; a blank name is ignored. */
    fun editList(name: String, colour: Int)

    /** Deletes the list; its tasks move to Home. */
    fun deleteList()

    /** Deletes the finished tasks of this list. */
    fun clearDone()

    fun setQuickAddText(text: String)
    fun chooseDayOption(option: DayOption)
    fun chooseTimeOption(option: TimeOption)

    /** The list for the new task, or no list with null. */
    fun chooseListOption(listId: Long?)
    fun pickQuickAddDay(day: LocalDate)
    fun pickQuickAddTime(time: LocalTime)

    /** Whether the quick-add draft has a reminder that will ring (it is still ahead). */
    fun quickAddReminderCanRing(): Boolean

    /** Adds the quick-add draft; false when the text was blank. */
    fun submitQuickAdd(): Boolean

    /** The input lost focus: the draft goes back to this list, no day and no reminder. */
    fun resetQuickAdd()

    /** Where the time picker starts: the next full hour. */
    fun suggestedTime(): LocalTime
}

/**
 * State and actions of one list's screen, or of All when [listId] is null: the three
 * sections, the undo bar, and the quick-add bar, which adds to this list (Home on All) with
 * no day unless another list or a day is chosen.
 *
 * One of these lives in the activity's store per list that was opened. Its database flows
 * run only while the list's screen collects them (and a few seconds after, to ride out a
 * rotation); writes still finish after the screen is gone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModel(
    private val container: AppContainer,
    val listId: Long?,
    /** Where the sections are built: off the main thread, since a list keeps every finished task. */
    background: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel(), ListActions {

    private val tasks = container.tasks
    private val todayFlow = container.today.today
    private val doneExpanded = MutableStateFlow(false)

    /** Shared, so the lists are read once for everything here that needs them. */
    private val lists = container.lists.observeListsOnly()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)

    val state: StateFlow<ListUiState> =
        if (listId == null) {
            combine(tasks.observeAll(), todayFlow, doneExpanded, ListUiState::buildAll)
        } else {
            combine(lists, tasks.observeList(listId), todayFlow, doneExpanded) { lists, rows, today, expanded ->
                ListUiState.build(listId, lists, rows, today, expanded)
            }
        }.flowOn(background).stateIn(viewModelScope, WHILE_SHOWN, ListUiState.Loading)

    /** The undo bar, while it shows. */
    val undo: StateFlow<UndoUi?> = container.undo.bar

    private val _notice = TimedValue<String>(viewModelScope, NOTICE_MILLIS)

    /**
     * "Added to Sun 20" after a task was given a day, since it then also lives on that day,
     * and "Added to Work" after one was added to a list other than the one shown.
     */
    val notice: StateFlow<String?> = _notice.value

    private val quickAdd = QuickAddController(
        scope = viewModelScope,
        tasks = tasks,
        defaultList = listId ?: TaskList.HOME_ID,
        defaultDay = null,
        allowNoDay = true,
        today = { todayFlow.value },
        clock = container.clock,
        onAdded = { task ->
            val otherList = if (listId == null || task.listId == listId) null else quickAddState.value.placeName(task.listId)
            Words.addedTo(otherList, task.day, todayFlow.value)?.let(_notice::show)
        },
    )

    val quickAddState: StateFlow<QuickAddUiState> =
        combine(quickAdd.draft, todayFlow, container.settings.observePresetTimes(), lists) { draft, today, times, lists ->
            QuickAddUiState.build(draft, today, times, lists, allowNoDay = true, reminderPassed = quickAdd.reminderPassed(draft))
        }.stateIn(
            viewModelScope,
            // The last value is kept: the draft lives here, and the input starts from its text.
            SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
            QuickAddUiState.build(
                quickAdd.draft.value,
                todayFlow.value,
                SettingsRepository.DEFAULT_PRESET_TIMES,
                lists = emptyList(),
                allowNoDay = true,
            ),
        )

    private val _finishing = MutableStateFlow<Set<Long>>(emptySet())

    /** Rows that were just ticked: drawn finished while they wait to move to Done. */
    val finishing: StateFlow<Set<Long>> = _finishing.asStateFlow()

    override fun complete(taskId: Long, holdMillis: Long) {
        if (taskId in _finishing.value) return
        _finishing.update { it + taskId }
        container.finishSound.play()
        viewModelScope.launch {
            try {
                if (holdMillis > 0) delay(holdMillis)
                container.undo.complete(taskId)
                // Drawn finished until the row has left the open tasks, so it never flickers back.
                withTimeoutOrNull(SETTLE_MILLIS) {
                    state.first { s -> (s.noDay + s.scheduled).none { it.model.id == taskId } }
                }
            } finally {
                _finishing.update { it - taskId }
            }
        }
    }

    override fun undo() = container.undo.undo()

    override fun reopen(taskId: Long) {
        viewModelScope.launch { tasks.reopen(taskId) }
    }

    override fun setStepDone(stepId: Long, done: Boolean) {
        viewModelScope.launch { tasks.setStepDone(stepId, done) }
    }

    override fun moveToTomorrow(taskId: Long) {
        val today = todayFlow.value
        viewModelScope.launch { container.undo.move(taskId, today.plusDays(1), today) }
    }

    override fun delete(taskId: Long) {
        viewModelScope.launch { container.undo.delete(taskId) }
    }

    override fun reorder(taskId: Long, toId: Long) {
        viewModelScope.launch { tasks.reorder(taskId, toId) }
    }

    override fun reorderStep(stepId: Long, toId: Long) {
        viewModelScope.launch { tasks.reorderStep(stepId, toId) }
    }

    override fun toggleDone() {
        doneExpanded.value = !doneExpanded.value
    }

    override fun editList(name: String, colour: Int) {
        if (listId == null) return
        viewModelScope.launch {
            if (name.isNotBlank()) container.lists.rename(listId, name)
            container.lists.setColour(listId, colour)
        }
    }

    override fun deleteList() {
        if (listId == null || listId == TaskList.HOME_ID) return
        viewModelScope.launch { container.lists.delete(listId) }
    }

    override fun clearDone() {
        if (listId == null) return
        doneExpanded.value = false
        viewModelScope.launch { tasks.clearDone(listId) }
    }

    override fun setQuickAddText(text: String) = quickAdd.setText(text)

    override fun chooseDayOption(option: DayOption) {
        when (option) {
            is DayOption.On -> quickAdd.chooseDay(option.day)
            DayOption.NoDay -> quickAdd.chooseDay(null)
            DayOption.Pick -> Unit // The screen opens the calendar.
        }
    }

    override fun chooseTimeOption(option: TimeOption) {
        when (option) {
            is TimeOption.At -> quickAdd.chooseTime(option.time)
            TimeOption.None -> quickAdd.chooseTime(null)
            TimeOption.Pick -> Unit // The screen opens the time picker.
        }
    }

    override fun chooseListOption(listId: Long?) = quickAdd.chooseList(listId)

    override fun pickQuickAddDay(day: LocalDate) = quickAdd.chooseDay(day)

    override fun pickQuickAddTime(time: LocalTime) = quickAdd.chooseTime(time)

    override fun quickAddReminderCanRing(): Boolean = quickAdd.reminderCanRing()

    override fun submitQuickAdd(): Boolean = quickAdd.submit()

    override fun resetQuickAdd() = quickAdd.reset()

    override fun suggestedTime(): LocalTime =
        LocalTime.now(container.clock).plusHours(1).truncatedTo(ChronoUnit.HOURS)

    private companion object {
        /** How long a finished row may wait for the repository before it is drawn as stored. */
        const val SETTLE_MILLIS = 2_000L

        /**
         * Collect while the screen does, and a little longer to ride out a rotation. The
         * cached state is dropped when collection stops, so a later visit never starts
         * from stale data.
         */
        val WHILE_SHOWN = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0)
    }
}
