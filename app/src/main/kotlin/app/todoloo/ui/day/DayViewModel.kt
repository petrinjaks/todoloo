package app.todoloo.ui.day

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.todoloo.AppContainer
import app.todoloo.domain.DayRules
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRow
import app.todoloo.ui.common.NOTICE_MILLIS
import app.todoloo.ui.common.TimedValue
import app.todoloo.ui.common.UndoUi
import app.todoloo.ui.common.Words
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.QuickAddController
import app.todoloo.ui.quickadd.QuickAddUiState
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** What the day screen can ask for. [DayViewModel] does it; previews pass a no-op. */
interface DayActions {
    fun selectDay(day: LocalDate)
    fun showToday()

    /** Shows one list's tasks, or every task (All) with null. */
    fun showList(listId: Long?)

    /**
     * Finishes the task after [holdMillis], during which its row is drawn finished (see
     * [DayViewModel.finishing]). The wait happens in the view model, so leaving the screen
     * or turning the phone in the meantime does not lose the finish. The sound comes at once.
     */
    fun complete(taskId: Long, holdMillis: Long = 0L)
    fun undo()
    fun reopen(taskId: Long)

    /** Ticks or unticks a step of a task in view; see [app.todoloo.domain.TaskRepository.setStepDone]. */
    fun setStepDone(stepId: Long, done: Boolean)

    /** Swipe right: the task goes to a later day. */
    fun moveLater(taskId: Long)

    /** Swipe left: the task is deleted, finished or not. */
    fun delete(taskId: Long)

    /** A task or a step was dragged to the place of another one; see [app.todoloo.domain.TaskRepository.reorder]. */
    fun reorder(taskId: Long, toId: Long)
    fun reorderStep(stepId: Long, toId: Long)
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

    /** The input lost focus: the draft goes back to the viewed day and list and no reminder. */
    fun resetQuickAdd()

    /** Where the time picker starts: the next full hour. */
    fun suggestedTime(): LocalTime
}

/**
 * When a picked day is given up and the day screen follows Today again. Pure, so tests
 * can drive it.
 *
 * - A day is picked on a date ("picked on"); once the date is another one, the pick no
 *   longer holds, whether the date changed while the app was open or not.
 * - After more than [AWAY_LIMIT_MILLIS] away from the app the pick no longer holds either.
 *   Times are `SystemClock.elapsedRealtime()`; a "now" smaller than "left at" means the
 *   phone restarted since, which counts as long away.
 */
object PickedDayRule {
    const val AWAY_LIMIT_MILLIS: Long = 10 * 60 * 1000L

    /** The day the screen shows for a pick of [picked] made on [pickedOn] (epoch days), given [today]. */
    fun shownDay(today: LocalDate, picked: Long?, pickedOn: Long?): LocalDate =
        if (picked != null && pickedOn == today.toEpochDay()) LocalDate.ofEpochDay(picked) else today

    /** Whether coming back at [now] after leaving at [leftAt] gives up the pick. */
    fun awayTooLong(leftAt: Long?, now: Long): Boolean =
        leftAt != null && (now < leftAt || now - leftAt > AWAY_LIMIT_MILLIS)
}

/**
 * State and actions of the day screen, for Today or any other day.
 *
 * The shown day is kept in [SavedStateHandle] as "today" (no value) or a picked date with
 * the date it was picked on, so it survives rotation and process death, a screen showing
 * Today moves on to the new date by itself at midnight, and a pick lapses as
 * [PickedDayRule] says. The shown list is kept there too: Home until another is picked, and
 * Home again after a long time away or once the picked list is gone. MainActivity reports
 * leaving and returning ([onAppLeft], [onAppReturned]) and the day a notification asked for
 * ([openRequestedDay]); it reaches this view model through [factory], which the day screen
 * uses too.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DayViewModel(
    private val container: AppContainer,
    private val saved: SavedStateHandle,
) : ViewModel(), DayActions {

    private val tasks = container.tasks
    private val todayFlow = container.today.today

    /** The picked day as an epoch day, or null while following today. */
    private val picked: StateFlow<Long?> = saved.getStateFlow(KEY_DAY, null)

    /** The date (epoch day) on which [picked] was picked. */
    private val pickedOn: StateFlow<Long?> = saved.getStateFlow(KEY_PICKED_ON, null)

    /** The picked list, or [ALL_LISTS]. It may no longer exist; see [shownList]. */
    private val pickedList: StateFlow<Long> = saved.getStateFlow(KEY_LIST, TaskList.HOME_ID)

    /** Shared, so the lists are read once for everything here that needs them. */
    private val lists = container.lists.observeListsOnly()
        .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    /** The list to show for [picked]: null for All, and Home in place of a list that is gone. */
    private fun shownList(picked: Long, lists: List<TaskList>): Long? = when {
        picked == ALL_LISTS -> null
        lists.any { it.id == picked } -> picked
        else -> TaskList.HOME_ID
    }

    private data class View(val today: LocalDate, val day: LocalDate)

    private val view = combine(todayFlow, picked, pickedOn) { today, epoch, on ->
        View(today, PickedDayRule.shownDay(today, epoch, on))
    }.distinctUntilChanged()

    private fun currentView(): View {
        val today = todayFlow.value
        return View(today, PickedDayRule.shownDay(today, picked.value, pickedOn.value))
    }

    /** A day's tasks in every list: switching lists reads nothing again. */
    private data class DayTasks(val view: View, val open: List<TaskRow>, val done: List<TaskRow>)

    private val dayTasks = view.flatMapLatest { v ->
        combine(tasks.observeOpenForDay(v.day, v.today), tasks.observeDoneForDay(v.day, v.today)) { open, done ->
            DayTasks(v, open, done)
        }
    }

    val state: StateFlow<DayUiState> =
        combine(dayTasks, lists, pickedList) { (v, open, done), lists, picked ->
            DayUiState.build(v.today, v.day, open, done, lists, shownList(picked, lists))
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, currentView().let { DayUiState.loading(it.today, it.day) })

    private val _notice = TimedValue<String>(viewModelScope, NOTICE_MILLIS)

    /**
     * A quiet "Added to Sun 20" or "Added to Work" after a task was added to a day or a list
     * other than the one shown, where nothing would visibly happen. The undo bar takes
     * precedence over it.
     */
    val notice: StateFlow<String?> = _notice.value

    /** New tasks go to the list being viewed (Home on All), on the day being viewed. */
    private val quickAdd = QuickAddController(
        scope = viewModelScope,
        tasks = tasks,
        defaultList = TaskList.HOME_ID,
        defaultDay = currentView().day,
        allowNoDay = false,
        today = { todayFlow.value },
        clock = container.clock,
        onAdded = { task ->
            val shown = state.value.shownList
            val otherList = if (shown == null || task.listId == shown) null else quickAddState.value.placeName(task.listId)
            val otherDay = task.day.takeIf { it != currentView().day }
            Words.addedTo(otherList, otherDay, todayFlow.value)?.let(_notice::show)
        },
    )

    private val presets = container.settings.observePresetTimes()
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.DEFAULT_PRESET_TIMES)

    val quickAddState: StateFlow<QuickAddUiState> =
        combine(quickAdd.draft, todayFlow, presets, lists) { draft, today, times, lists ->
            QuickAddUiState.build(draft, today, times, lists, allowNoDay = false, reminderPassed = quickAdd.reminderPassed(draft))
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            QuickAddUiState.build(quickAdd.draft.value, todayFlow.value, presets.value, lists = emptyList(), allowNoDay = false),
        )

    /** The undo bar, while it shows. */
    val undo: StateFlow<UndoUi?> = container.undo.bar

    private val _finishing = MutableStateFlow<Set<Long>>(emptySet())

    /** Rows that were just ticked: drawn finished while they wait to move to Done. */
    val finishing: StateFlow<Set<Long>> = _finishing.asStateFlow()

    init {
        viewModelScope.launch {
            view.map { it.day }.distinctUntilChanged().collect { quickAdd.setDefaultDay(it) }
        }
        viewModelScope.launch {
            combine(pickedList, lists, ::shownList).distinctUntilChanged()
                .collect { quickAdd.setDefaultList(it ?: TaskList.HOME_ID) }
        }
        // A pick from another date no longer holds; drop it so it cannot come back if the
        // clock is set back.
        viewModelScope.launch {
            todayFlow.collect { today ->
                val on = pickedOn.value
                if (on != null && on != today.toEpochDay()) forgetPick()
            }
        }
    }

    override fun selectDay(day: LocalDate) {
        val today = todayFlow.value
        if (day == today) {
            forgetPick()
        } else {
            saved[KEY_DAY] = day.toEpochDay()
            saved[KEY_PICKED_ON] = today.toEpochDay()
        }
    }

    override fun showToday() = forgetPick()

    override fun showList(listId: Long?) {
        saved[KEY_LIST] = listId ?: ALL_LISTS
    }

    private fun forgetPick() {
        saved[KEY_DAY] = null
        saved[KEY_PICKED_ON] = null
    }

    /**
     * A notification asked for [day]: the reminder of the task [taskId], or of several tasks
     * when it is null. The list changes to one that shows them: the task's own, or All. The
     * request always wins over [onAppReturned]'s reset, in whichever order Android reports
     * the two: the time away no longer counts.
     */
    fun openRequestedDay(day: LocalDate, taskId: Long?) {
        saved[KEY_LEFT_AT] = null
        selectDay(day)
        if (taskId == null) {
            showList(null)
        } else {
            viewModelScope.launch { tasks.getTask(taskId)?.let { showList(it.listId) } }
        }
    }

    /** The app left the foreground at [elapsedRealtime] (`SystemClock.elapsedRealtime()`). */
    fun onAppLeft(elapsedRealtime: Long) {
        saved[KEY_LEFT_AT] = elapsedRealtime
    }

    /** The app came back at [elapsedRealtime]: a picked day and list lapse after a long time away. */
    fun onAppReturned(elapsedRealtime: Long) {
        val leftAt = saved.get<Long>(KEY_LEFT_AT)
        saved[KEY_LEFT_AT] = null
        if (PickedDayRule.awayTooLong(leftAt, elapsedRealtime)) {
            forgetPick()
            showList(TaskList.HOME_ID)
        }
    }

    override fun complete(taskId: Long, holdMillis: Long) {
        if (taskId in _finishing.value) return
        _finishing.update { it + taskId }
        container.finishSound.play()
        viewModelScope.launch {
            try {
                if (holdMillis > 0) delay(holdMillis)
                container.undo.complete(taskId)
                // Drawn finished until the row has left the open tasks, so it never flickers back.
                withTimeoutOrNull(SETTLE_MILLIS) { state.first { s -> s.open.none { it.id == taskId } } }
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

    /** To the day after the later of today and the shown day; see [DayRules.moveLaterTarget]. */
    override fun moveLater(taskId: Long) {
        val v = currentView()
        val target = DayRules.moveLaterTarget(v.day, v.today)
        viewModelScope.launch { container.undo.move(taskId, target, v.today) }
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

    companion object {
        private const val KEY_DAY = "day"
        private const val KEY_PICKED_ON = "pickedOn"
        private const val KEY_LEFT_AT = "leftAt"
        private const val KEY_LIST = "list"

        /** What [KEY_LIST] holds for All. No list has this id. */
        private const val ALL_LISTS = 0L

        /** How long a finished row may wait for the repository before it is drawn as stored. */
        private const val SETTLE_MILLIS = 2_000L

        /**
         * Builds the one [DayViewModel] in the activity's store. MainActivity and the day
         * screen both ask for it with this factory and the default key, so they share it.
         */
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { DayViewModel(container, createSavedStateHandle()) }
        }
    }
}
