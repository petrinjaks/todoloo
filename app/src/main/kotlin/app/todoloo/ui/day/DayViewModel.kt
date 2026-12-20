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
import app.todoloo.ui.common.NOTICE_MILLIS
import app.todoloo.ui.common.TimedValue
import app.todoloo.ui.common.Words
import app.todoloo.ui.components.DialMotion
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.QuickAddController
import app.todoloo.ui.quickadd.QuickAddUiState
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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

    /**
     * Finishes the task after [holdMillis], during which its row is drawn finished (see
     * [DayViewModel.finishing]). The wait happens in the view model, so leaving the screen
     * or turning the phone in the meantime does not lose the finish.
     */
    fun complete(taskId: Long, holdMillis: Long = 0L)
    fun undo()
    fun dismissUndo()
    fun reopen(taskId: Long)
    fun moveLater(taskId: Long)
    fun setQuickAddText(text: String)
    fun chooseDayOption(option: DayOption)
    fun chooseTimeOption(option: TimeOption)
    fun pickQuickAddDay(day: LocalDate)
    fun pickQuickAddTime(time: LocalTime)

    /** Whether the quick-add draft has a reminder that will ring (it is still ahead). */
    fun quickAddReminderCanRing(): Boolean

    /** Adds the quick-add draft; false when the text was blank. */
    fun submitQuickAdd(): Boolean

    /** The input lost focus: the draft goes back to the viewed day and no reminder. */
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
 * [PickedDayRule] says. MainActivity reports leaving and returning ([onAppLeft],
 * [onAppReturned]) and the day a notification asked for ([openRequestedDay]); it reaches
 * this view model through [factory], which the day screen uses too.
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

    private data class View(val today: LocalDate, val day: LocalDate)

    private val view = combine(todayFlow, picked, pickedOn) { today, epoch, on ->
        View(today, PickedDayRule.shownDay(today, epoch, on))
    }.distinctUntilChanged()

    private fun currentView(): View {
        val today = todayFlow.value
        return View(today, PickedDayRule.shownDay(today, picked.value, pickedOn.value))
    }

    val state: StateFlow<DayUiState> = view
        .flatMapLatest { v ->
            combine(tasks.observeOpenForDay(v.day, v.today), tasks.observeDoneForDay(v.day, v.today)) { open, done ->
                DayUiState.build(v.today, v.day, open, done)
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, currentView().let { DayUiState.loading(it.today, it.day) })

    private val _notice = TimedValue<String>(viewModelScope, NOTICE_MILLIS)

    /**
     * A quiet "Added to Sun 20" after a task was added to a day other than the one shown,
     * where nothing would visibly happen. The undo bar takes precedence over it.
     */
    val notice: StateFlow<String?> = _notice.value

    /** New tasks from a day screen go to the Inbox, on the day being viewed. */
    private val quickAdd = QuickAddController(
        scope = viewModelScope,
        tasks = tasks,
        listId = TaskList.INBOX_ID,
        defaultDay = currentView().day,
        allowNoDay = false,
        today = { todayFlow.value },
        clock = container.clock,
        onAdded = { task ->
            val day = task.day
            if (day != null && day != currentView().day) _notice.show(Words.addedTo(day, todayFlow.value))
        },
    )

    private val presets = container.settings.observePresetTimes()
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.DEFAULT_PRESET_TIMES)

    val quickAddState: StateFlow<QuickAddUiState> =
        combine(quickAdd.draft, todayFlow, presets) { draft, today, times ->
            QuickAddUiState.build(draft, today, times, allowNoDay = false, reminderPassed = quickAdd.reminderPassed(draft))
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            QuickAddUiState.build(quickAdd.draft.value, todayFlow.value, presets.value, allowNoDay = false),
        )

    private val _undo = MutableStateFlow<UndoUi?>(null)

    /** The undo bar, while it shows. It goes away by itself after [DialMotion.UNDO_MILLIS]. */
    val undo: StateFlow<UndoUi?> = _undo.asStateFlow()
    private var undoTimer: Job? = null

    private val _finishing = MutableStateFlow<Set<Long>>(emptySet())

    /** Rows that were just ticked: drawn finished while they wait to move to Done. */
    val finishing: StateFlow<Set<Long>> = _finishing.asStateFlow()

    init {
        viewModelScope.launch {
            view.map { it.day }.distinctUntilChanged().collect { quickAdd.setDefaultDay(it) }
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

    private fun forgetPick() {
        saved[KEY_DAY] = null
        saved[KEY_PICKED_ON] = null
    }

    /**
     * A notification asked for [day]. It always wins over [onAppReturned]'s reset, in
     * whichever order Android reports the two: the time away no longer counts.
     */
    fun openRequestedDay(day: LocalDate) {
        saved[KEY_LEFT_AT] = null
        selectDay(day)
    }

    /** The app left the foreground at [elapsedRealtime] (`SystemClock.elapsedRealtime()`). */
    fun onAppLeft(elapsedRealtime: Long) {
        saved[KEY_LEFT_AT] = elapsedRealtime
    }

    /** The app came back at [elapsedRealtime]: a picked day lapses after a long time away. */
    fun onAppReturned(elapsedRealtime: Long) {
        val leftAt = saved.get<Long>(KEY_LEFT_AT)
        saved[KEY_LEFT_AT] = null
        if (PickedDayRule.awayTooLong(leftAt, elapsedRealtime)) forgetPick()
    }

    override fun complete(taskId: Long, holdMillis: Long) {
        if (taskId in _finishing.value) return
        val title = state.value.open.firstOrNull { it.id == taskId }?.title
        _finishing.update { it + taskId }
        viewModelScope.launch {
            try {
                if (holdMillis > 0) delay(holdMillis)
                val completion = tasks.complete(taskId) ?: return@launch
                _undo.value = UndoUi(if (title != null) "Finished: $title" else "Finished", completion)
                undoTimer?.cancel()
                undoTimer = launch {
                    delay(DialMotion.UNDO_MILLIS)
                    _undo.value = null
                }
                // Drawn finished until the row has left the open tasks, so it never flickers back.
                withTimeoutOrNull(SETTLE_MILLIS) { state.first { s -> s.open.none { it.id == taskId } } }
            } finally {
                _finishing.update { it - taskId }
            }
        }
    }

    override fun undo() {
        val current = _undo.value ?: return
        _undo.value = null
        undoTimer?.cancel()
        viewModelScope.launch { tasks.undoComplete(current.completion) }
    }

    override fun dismissUndo() {
        _undo.value = null
        undoTimer?.cancel()
    }

    override fun reopen(taskId: Long) {
        viewModelScope.launch { tasks.reopen(taskId) }
    }

    /** To the day after the later of today and the shown day; see [DayRules.moveLaterTarget]. */
    override fun moveLater(taskId: Long) {
        val v = currentView()
        val target = DayRules.moveLaterTarget(v.day, v.today)
        viewModelScope.launch {
            val task = tasks.getTask(taskId) ?: return@launch
            tasks.update(task.copy(day = target))
        }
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
