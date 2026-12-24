package app.todoloo.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.todoloo.AppContainer
import app.todoloo.domain.DayRules
import app.todoloo.domain.RepeatKind
import app.todoloo.domain.RepeatLimit
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** What the task detail sheet can ask for. Every change is saved at once. */
interface TaskDetailActions {
    /** Saves the title; a blank title is not saved. */
    fun setTitle(title: String)

    /** Today, Tomorrow, a named day, or no day (which also clears reminder and repeat). */
    fun chooseDay(option: DayOption)
    fun pickDay(day: LocalDate)

    /** A preset time or no reminder. A time on a task without a day also sets the day to today. */
    fun chooseTime(option: TimeOption)
    fun pickTime(time: LocalTime)

    /** A repeat choice, anchored to the task's day (today when it has none). */
    fun chooseRepeat(kind: RepeatKind)

    /** The N of "Every N days". */
    fun setEveryDays(days: Int)

    /** The N of "Daily for N days". */
    fun setRepeatDays(days: Int)

    /** Moves the task to a list, or to none with null. */
    fun chooseList(listId: Long?)
    fun setNotes(notes: String)
    fun toggleStep(stepId: Long)

    /** Renames a step; a blank title is not saved. */
    fun renameStep(stepId: Long, title: String)
    fun deleteStep(stepId: Long)

    /** The text of a step that is being typed and is not added yet. Closing the sheet adds it. */
    var newStep: String

    /** Appends a step; false when the title is blank. */
    fun addStep(title: String): Boolean

    /** Deletes the task with its steps. */
    fun deleteTask()

    /** Where the time picker starts when the task has no reminder: the next full hour. */
    fun suggestedTime(): LocalTime
}

/**
 * State and actions of the task detail sheet for one task.
 *
 * Every change reads the stored task afresh and writes it back, one change at a time, so
 * quick changes to different fields (typing a note while a chip is tapped) never undo
 * each other.
 *
 * One of these lives in the activity's store per task that was opened. Its database flows
 * run only while the sheet collects them (and a few seconds after, to ride out a
 * rotation), and the cached state is dropped when they stop, so a sheet opened again
 * starts from the stored task. Writes run in the view model's own scope, so whatever was
 * typed is saved even when the sheet closes at once.
 *
 * Picking a reminder: a carried-over task whose picked time is still ahead today moves to
 * today, so the reminder rings. When a pick of a time or a day leaves the reminder in the
 * past, [TaskDetailUiState.passedLine] says that it will not ring; picking a reminder that
 * will ring is announced on [reminderSet], so the screen can ask for notification
 * permission then.
 */
class TaskDetailViewModel(
    private val container: AppContainer,
    val taskId: Long,
) : ViewModel(), TaskDetailActions {

    private val tasks = container.tasks
    private val todayFlow = container.today.today
    private val clock = container.clock
    private val writes = Mutex()

    /** Whether the owner's last pick of a time or day here left the reminder in the past. */
    private val pickPassed = MutableStateFlow(false)
    private val _reminderSet = Channel<LocalTime>(Channel.CONFLATED)

    /** A reminder that will ring was just picked here, at this time. */
    val reminderSet: Flow<LocalTime> = _reminderSet.receiveAsFlow()

    val state: StateFlow<TaskDetailUiState> = combine(
        tasks.observeTask(taskId),
        container.lists.observeLists().map { all -> all.map { it.list } },
        container.settings.observePresetTimes(),
        todayFlow,
        pickPassed,
    ) { detail, lists, times, today, passed ->
        TaskDetailUiState.build(taskId, detail, lists, times, today, pickPassed = passed)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
        TaskDetailUiState.loading(taskId, todayFlow.value),
    )

    private fun edit(change: (Task) -> Task) = editThen(change) { _, _ -> }

    /** Like [edit], then calls [after] with the task as it was and as it was written. */
    private fun editThen(change: (Task) -> Task, after: (before: Task, after: Task) -> Unit) {
        viewModelScope.launch {
            writes.withLock {
                val task = tasks.getTask(taskId) ?: return@withLock
                val changed = change(task)
                if (changed != task) tasks.update(changed)
                after(task, changed)
            }
        }
    }

    /**
     * A pick of a reminder time or a day was saved as [task]: says whether its reminder
     * has passed, and announces a reminder that will ring when [announce] is set.
     */
    private fun answerPick(task: Task, announce: Boolean) {
        val day = task.day
        val time = task.reminderTime
        val passed = day != null && time != null && DayRules.reminderHasPassed(day, time, clock)
        pickPassed.value = passed
        if (announce && time != null && !passed) _reminderSet.trySend(time)
    }

    override var newStep: String = ""

    /**
     * The sheet was closed, by its owner or by a notification: a step still being typed is
     * added, and the answer to the last pick goes.
     */
    fun sheetClosed() {
        addStep(newStep)
        pickPassed.value = false
    }

    private fun stepEdit(block: suspend () -> Unit) {
        viewModelScope.launch { writes.withLock { block() } }
    }

    override fun setTitle(title: String) {
        if (title.isBlank()) return
        edit { it.copy(title = title.trim()) }
    }

    override fun chooseDay(option: DayOption) {
        when (option) {
            is DayOption.On -> pickDay(option.day)
            DayOption.NoDay -> {
                pickPassed.value = false
                edit { it.copy(day = null, reminderTime = null, repeatRule = null) }
            }
            DayOption.Pick -> Unit // The sheet opens the calendar.
        }
    }

    /**
     * The repeat rule keeps its anchor: moving one occurrence does not change the rule. A
     * limited repeat keeps its last day too, once it has begun; moving its first occurrence
     * before that moves the whole run, so "7 days" chosen before the day still means 7.
     */
    override fun pickDay(day: LocalDate) = editThen({ task ->
        val today = todayFlow.value
        val limit = task.repeatLimit
        val notBegun = limit != null && !limit.firstDay.isBefore(today) && task.day?.isAfter(limit.firstDay) == false
        task.copy(day = day, repeatLimit = if (notBegun) limit.copy(firstDay = maxOf(day, today)) else limit)
    }) { _, saved -> answerPick(saved, announce = false) }

    override fun chooseTime(option: TimeOption) {
        when (option) {
            is TimeOption.At -> pickTime(option.time)
            TimeOption.None -> {
                pickPassed.value = false
                edit { it.copy(reminderTime = null) }
            }
            TimeOption.Pick -> Unit // The sheet opens the time picker.
        }
    }

    /**
     * Without a day the task gets today. A carried-over task (its day before today) whose
     * picked time is still ahead today moves to today, so the reminder rings.
     */
    override fun pickTime(time: LocalTime) = editThen({ task ->
        val today = todayFlow.value
        val day = task.day
        val newDay = when {
            day == null -> today
            day.isBefore(today) && !DayRules.reminderHasPassed(today, time, clock) -> today
            else -> day
        }
        task.copy(day = newDay, reminderTime = time)
    }) { _, saved -> answerPick(saved, announce = true) }

    override fun chooseRepeat(kind: RepeatKind) = edit { task ->
        if (task.repeatKind == kind) {
            task
        } else {
            val today = todayFlow.value
            val day = task.day ?: today
            task.copy(
                day = day,
                repeatRule = RepeatRule.of(kind, day, DEFAULT_EVERY_DAYS),
                // A carried-over task counts from today, or the run could be over at once.
                repeatLimit = RepeatLimit(maxOf(day, today), RepeatLimit.DEFAULT_DAYS)
                    .takeIf { kind == RepeatKind.DAILY_FOR_N_DAYS },
            )
        }
    }

    override fun setEveryDays(days: Int) = edit { task ->
        if (task.repeatRule is RepeatRule.EveryNDays) {
            task.copy(repeatRule = RepeatRule.EveryNDays(days.coerceIn(RepeatRule.MIN_INTERVAL, RepeatRule.MAX_INTERVAL)))
        } else {
            task
        }
    }

    override fun setRepeatDays(days: Int) = edit { task ->
        task.copy(repeatLimit = task.repeatLimit?.copy(days = days.coerceIn(RepeatLimit.CHOICES)))
    }

    override fun chooseList(listId: Long?) = edit { it.copy(listId = listId) }

    override fun setNotes(notes: String) = edit { it.copy(notes = notes) }

    override fun toggleStep(stepId: Long) = stepEdit {
        val step = currentSteps().firstOrNull { it.id == stepId } ?: return@stepEdit
        tasks.updateStep(step.copy(done = !step.done))
    }

    override fun renameStep(stepId: Long, title: String) {
        if (title.isBlank()) return
        stepEdit {
            val step = currentSteps().firstOrNull { it.id == stepId } ?: return@stepEdit
            if (step.title != title.trim()) tasks.updateStep(step.copy(title = title.trim()))
        }
    }

    override fun deleteStep(stepId: Long) = stepEdit { tasks.deleteStep(stepId) }

    override fun addStep(title: String): Boolean {
        if (title.isBlank()) return false
        newStep = ""
        stepEdit { if (tasks.getTask(taskId) != null) tasks.addStep(taskId, title) }
        return true
    }

    override fun deleteTask() {
        newStep = ""
        viewModelScope.launch { writes.withLock { tasks.delete(taskId) } }
    }

    override fun suggestedTime(): LocalTime =
        LocalTime.now(container.clock).plusHours(1).truncatedTo(ChronoUnit.HOURS)

    /** The task's steps as stored now. */
    private suspend fun currentSteps(): List<Step> = tasks.observeTask(taskId).first()?.steps.orEmpty()

    private companion object {
        /** "Every N days" starts at every 2 days; 1 would be the same as Daily. */
        const val DEFAULT_EVERY_DAYS = 2
    }
}
