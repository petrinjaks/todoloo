package app.todoloo.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.todoloo.AppContainer
import app.todoloo.domain.CalendarEvent
import app.todoloo.domain.DayRules
import app.todoloo.domain.RepeatKind
import app.todoloo.domain.RepeatLimit
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.StepPlace
import app.todoloo.domain.Task
import app.todoloo.domain.withNew
import app.todoloo.ui.components.StepUi
import app.todoloo.ui.components.toUi
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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

/** What the task detail sheet can ask for. Every change is saved at once, typed text as soon as the typing pauses. */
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

    /** Ticks or unticks a step; see [app.todoloo.domain.TaskRepository.setStepDone]. */
    fun setStepDone(stepId: Long, done: Boolean)

    /** Renames a step; a blank title is not saved. */
    fun renameStep(stepId: Long, title: String)
    fun deleteStep(stepId: Long)

    /** A step was dragged to the place of another one; see [app.todoloo.domain.TaskRepository.reorderStep]. */
    fun reorderStep(stepId: Long, toId: Long)

    /** The text of a step that is being typed and is not added yet. Closing the sheet adds it. */
    var newStep: String

    /**
     * Where the step being typed goes: next after the step [stepId], beside it; last under it;
     * or last of all, which is where it is until one of the others is asked for.
     */
    fun typeStepAfter(stepId: Long)
    fun typeStepUnder(stepId: Long)
    fun typeStepLast()

    /** Adds a step where the one being typed goes; false when the title is blank. */
    fun addStep(title: String): Boolean

    /** Deletes the task with its steps, a step being typed included. The undo bar brings it back. */
    fun deleteTask()

    /** Where the time picker starts when the task has no reminder: the next full hour. */
    fun suggestedTime(): LocalTime

    /** The task as an event for a calendar app, with all that was typed so far; null without a day. */
    suspend fun calendarEvent(): CalendarEvent?

    /** Saves typed text without waiting for a pause. Called when the fields go out of view, which start from what is stored. */
    fun saveTypedNow()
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
 * typed is saved even when the sheet closes at once. A step still being typed is kept in
 * [saved], so it is there again when Android has ended the app in the background.
 *
 * Typed text is saved when the typing pauses, and before any other change: every write makes
 * the screen under the sheet read its tasks again, which with every key would slow the typing.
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
    private val saved: SavedStateHandle = SavedStateHandle(),
) : ViewModel(), TaskDetailActions {

    private val tasks = container.tasks
    private val todayFlow = container.today.today
    private val clock = container.clock
    private val writes = Mutex()

    /** Whether the owner's last pick of a time or day here left the reminder in the past. */
    private val pickPassed = MutableStateFlow(false)
    /** Where the step being typed goes, and what may still correct that. */
    private val newStepPlace = MutableStateFlow(StepPlace(saved[KEY_NEW_STEP_PARENT], saved[KEY_NEW_STEP_BEFORE]))
    private var placing: Job? = null
    private val _reminderSet = Channel<LocalTime>(Channel.CONFLATED)

    /** A reminder that will ring was just picked here, at this time. */
    val reminderSet: Flow<LocalTime> = _reminderSet.receiveAsFlow()

    val state: StateFlow<TaskDetailUiState> = combine(
        tasks.observeTask(taskId),
        container.lists.observeLists().map { all -> all.map { it.list } },
        container.settings.observePresetTimes(),
        todayFlow,
        combine(pickPassed, newStepPlace, ::Pair),
    ) { detail, lists, times, today, (passed, place) ->
        TaskDetailUiState.build(taskId, detail, lists, times, today, pickPassed = passed, newStepPlace = place)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
        TaskDetailUiState.loading(taskId, todayFlow.value),
    )

    /** What will save the text typed into each field since the last write. */
    private val typed = LinkedHashMap<Any, suspend () -> Unit>()
    private var typingPause: Job? = null

    /** Calls [save] for the text in [field] once the typing pauses, unless there is newer text by then. */
    private fun saveSoon(field: Any, save: suspend () -> Unit) {
        typed[field] = save
        typingPause?.cancel()
        typingPause = viewModelScope.launch {
            delay(TYPING_PAUSE_MILLIS)
            saveTypedNow()
        }
    }

    override fun saveTypedNow() {
        val saves = typed.values.toList()
        typed.clear()
        saves.forEach(::inTurn)
    }

    /** Runs [block] after the writes before it. */
    private fun inTurn(block: suspend () -> Unit) {
        viewModelScope.launch { writes.withLock { block() } }
    }

    /** Makes a change with [block], after what was typed before it. */
    private fun write(block: suspend () -> Unit) {
        saveTypedNow()
        inTurn(block)
    }

    /** Reads the task, applies [change] and stores it. Returns the task before and after. */
    private suspend fun store(change: (Task) -> Task): Pair<Task, Task>? {
        val task = tasks.getTask(taskId) ?: return null
        val changed = change(task)
        if (changed != task) tasks.update(changed)
        return task to changed
    }

    private fun edit(change: (Task) -> Task) = write { store(change) }

    /** Like [edit], then calls [after] with the task as it was and as it was written. */
    private fun editThen(change: (Task) -> Task, after: (before: Task, after: Task) -> Unit) = write {
        store(change)?.let { (before, changed) -> after(before, changed) }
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

    override var newStep: String
        get() = saved[KEY_NEW_STEP] ?: ""
        set(value) = saved.set(KEY_NEW_STEP, value)

    /**
     * The sheet was closed, by its owner or by a notification: a step still being typed is
     * added, and the answer to the last pick goes.
     */
    fun sheetClosed() {
        saveTypedNow()
        addStep(newStep)
        typeStepLast()
        pickPassed.value = false
    }

    override fun setTitle(title: String) {
        if (title.isBlank()) return
        saveSoon("title") { store { it.copy(title = title.trim()) } }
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

    override fun pickDay(day: LocalDate) =
        editThen({ it.movedTo(day, todayFlow.value) }) { _, saved -> answerPick(saved, announce = false) }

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
        task.movedTo(newDay, today).copy(reminderTime = time)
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

    override fun setNotes(notes: String) = saveSoon("notes") { store { it.copy(notes = notes) } }

    override fun setStepDone(stepId: Long, done: Boolean) = write { tasks.setStepDone(stepId, done) }

    override fun renameStep(stepId: Long, title: String) {
        if (title.isBlank()) return
        saveSoon(stepId) { tasks.renameStep(stepId, title) }
    }

    override fun deleteStep(stepId: Long) {
        // The step being typed stays where it is when the one after it goes.
        if (newStepPlace.value.beforeId == stepId) placeAfter(stepId, state.value.steps)?.let(::typeStepAt)
        write { tasks.deleteStep(stepId) }
    }

    override fun reorderStep(stepId: Long, toId: Long) = write { tasks.reorderStep(stepId, toId) }

    override fun typeStepAfter(stepId: Long) {
        val place = placeAfter(stepId, state.value.steps) ?: return
        typeStepAt(place)
        // A step that was only just added is not among those yet, and can be the one that follows.
        // The place changes when the sheet has it too: before that it would be one unknown there.
        placing = viewModelScope.launch {
            val stored = writes.withLock { tasks.observeTask(taskId).first()?.steps.orEmpty().toUi() }
            state.first { shown -> stored.all { step -> shown.steps.any { it.id == step.id } } }
            placeAfter(stepId, stored)?.let(::typeStepAt)
        }
    }

    private fun placeAfter(stepId: Long, steps: List<StepUi>): StepPlace? {
        val after = steps.dropWhile { it.id != stepId }
        val step = after.firstOrNull() ?: return null
        return StepPlace(step.parentId, beforeId = after.drop(1).firstOrNull { it.parentId == step.parentId }?.id)
    }

    override fun typeStepUnder(stepId: Long) = typeStepAt(StepPlace(parentId = stepId))

    override fun typeStepLast() = typeStepAt(StepPlace())

    private fun typeStepAt(place: StepPlace) {
        placing?.cancel()
        saved[KEY_NEW_STEP_PARENT] = place.parentId
        saved[KEY_NEW_STEP_BEFORE] = place.beforeId
        newStepPlace.value = place
    }

    override fun addStep(title: String): Boolean {
        if (title.isBlank()) return false
        newStep = ""
        val place = newStepPlace.value
        write { if (tasks.getTask(taskId) != null) tasks.addStep(taskId, title, place) }
        return true
    }

    override fun deleteTask() {
        addStep(newStep)
        write { container.undo.delete(taskId) }
    }

    override fun suggestedTime(): LocalTime =
        LocalTime.now(container.clock).plusHours(1).truncatedTo(ChronoUnit.HOURS)

    /** Takes its turn after the changes already made, so it has them. */
    override suspend fun calendarEvent(): CalendarEvent? {
        saveTypedNow()
        return writes.withLock {
            tasks.observeTask(taskId).first()?.let { stored ->
                val new = newStep.trim()
                val steps = if (new.isEmpty()) stored.steps else stored.steps.withNew(new, taskId, newStepPlace.value)
                CalendarEvent.of(stored.copy(steps = steps), clock.zone)
            }
        }
    }

    private companion object {
        /** "Every N days" starts at every 2 days; 1 would be the same as Daily. */
        const val DEFAULT_EVERY_DAYS = 2

        /** How long after the last key typed text is saved. */
        const val TYPING_PAUSE_MILLIS = 500L

        /** What [saved] holds of the step being typed: its text and its [StepPlace]. */
        const val KEY_NEW_STEP = "newStep"
        const val KEY_NEW_STEP_PARENT = "newStepParent"
        const val KEY_NEW_STEP_BEFORE = "newStepBefore"
    }
}
