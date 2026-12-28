package app.todoloo.domain

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Tasks and their steps.
 *
 * Every implementation is given a [java.time.Clock] and a [ReminderScheduler] when it is
 * built. "Now" and "today" in the write methods come from that clock. After every write
 * that can change when a reminder should fire, the implementation tells the scheduler:
 * [ReminderScheduler.sync] with the stored task after add, update, complete, undo, reopen
 * and restore (for each task touched), and [ReminderScheduler.cancel] after a delete.
 *
 * Flows emit the current value on collection and again after every relevant change.
 * Suspend functions are safe to call from the main thread.
 */
interface TaskRepository {

    /**
     * Unfinished tasks listed on the screen for [day], given that the current date is
     * [today]: exactly the tasks for which [DayRules.showsOn] is true, in
     * [DayRules.dayOrder].
     */
    fun observeOpenForDay(day: LocalDate, today: LocalDate): Flow<List<TaskRow>>

    /**
     * Finished tasks for the "Done" section of the screen for [day], most recently
     * finished first. When [day] is [today] these are the tasks finished on today's
     * date (in the clock's time zone), whatever day they were assigned to. For any other
     * day they are the finished tasks assigned to that day.
     */
    fun observeDoneForDay(day: LocalDate, today: LocalDate): Flow<List<TaskRow>>

    /** Every task in the list, finished or not, in no particular order. See [ListSections.of]. */
    fun observeList(listId: Long): Flow<List<TaskRow>>

    /** Every task, with and without a list, finished or not, in no particular order. */
    fun observeAll(): Flow<List<TaskRow>>

    /** How many tasks are unfinished, with and without a list. */
    fun observeOpenCount(): Flow<Int>

    /** The days that unfinished tasks are assigned to, each with every list that has one there. */
    fun observeOpenDays(): Flow<Set<OpenDay>>

    /** The task with its steps in position order, or null once it no longer exists. */
    fun observeTask(taskId: Long): Flow<TaskDetail?>

    suspend fun getTask(taskId: Long): Task?

    /** Unfinished tasks that have both a day and a reminder time. Used to reschedule alarms. */
    suspend fun openTasksWithReminder(): List<Task>

    /**
     * Creates a task and returns its id. The title is trimmed; a blank title throws
     * [IllegalArgumentException]. A reminder time without a day is dropped. A list that
     * does not exist becomes Home; no list stays no list. The task goes last in the order
     * set by hand.
     */
    suspend fun add(draft: NewTask): Long

    /**
     * Saves every field of an existing task, applying the invariants on [Task] and
     * replacing a list that does not exist with Home. `createdAt`, `completedAt` and `position`
     * in [task] are ignored: the stored values are kept. Unknown ids are ignored.
     */
    suspend fun update(task: Task)

    /**
     * Moves a task in the order set by hand to where the task [toId] is: right after it when
     * the task was before it, otherwise right before it. All other tasks stay in the order they
     * are in, whatever their list or day. Unknown ids are ignored.
     */
    suspend fun reorder(taskId: Long, toId: Long)

    /**
     * Marks the task finished now. For a task with a repeat rule and a day, also creates
     * the next occurrence on [Recurrence.nextDay], unless a limited repeat is over: same
     * title, notes, list, reminder time, rule and limit, with a copy of the steps all set to
     * not done. If an unfinished task with
     * the same title, list, rule and day already exists, no second copy is made.
     *
     * Returns null when the task does not exist or is already finished.
     */
    suspend fun complete(taskId: Long): Completion?

    /**
     * Reverses [complete]: the task is unfinished again and the occurrence it created,
     * if any, is deleted along with its steps. Does nothing when the task no longer exists.
     */
    suspend fun undoComplete(completion: Completion)

    /** Marks a finished task unfinished again. Does not touch any later occurrence. */
    suspend fun reopen(taskId: Long)

    /** Deletes the task and its steps, and returns them for [restore]. Null when the task does not exist. */
    suspend fun delete(taskId: Long): TaskDetail?

    /**
     * Reverses [delete]: the task and its steps are back as they were, ids included, and in their place.
     * If the list is gone by now, the task goes to Home. Does nothing when the task exists.
     */
    suspend fun restore(deleted: TaskDetail)

    /** Deletes every finished task in the list, with their steps. */
    suspend fun clearDone(listId: Long)

    /**
     * Adds a step to the task at [place], as far as that exists (see [StepPlace.within]), and
     * returns its id. The title is trimmed; blank throws.
     */
    suspend fun addStep(taskId: Long, title: String, place: StepPlace = StepPlace()): Long

    /** The title is trimmed; blank throws. */
    suspend fun renameStep(stepId: Long, title: String)

    /**
     * Ticks or unticks a step. Ticking also ticks the steps under it; unticking changes only
     * the step itself. The task is never finished by this.
     */
    suspend fun setStepDone(stepId: Long, done: Boolean)

    /**
     * Moves a step, with the steps under it, to where the step [toId] beside it is: right after
     * it when the step was before it, otherwise right before it. Ignored unless both are
     * directly under the same step, or both directly under the same task.
     */
    suspend fun reorderStep(stepId: Long, toId: Long)

    /** Deletes the step and the steps under it. */
    suspend fun deleteStep(stepId: Long)
}

/** Home and the owner's other lists. */
interface ListRepository {

    /** Home first, then the other lists by position. */
    fun observeLists(): Flow<List<ListSummary>>

    /** The lists in the same order without their counts: changes to tasks do not touch this flow. */
    fun observeListsOnly(): Flow<List<TaskList>>

    /** Same order as [observeLists]. */
    suspend fun getLists(): List<TaskList>

    /** Creates a list at the end, with [TaskList.nextColour], and returns its id. The name is trimmed; blank throws. */
    suspend fun create(name: String): Long

    /** Renames a list. The name is trimmed; blank throws. */
    suspend fun rename(listId: Long, name: String)

    /** Changes a list's [TaskList.colour]. A number that is not one of the fixed colours throws. */
    suspend fun setColour(listId: Long, colour: Int)

    /**
     * Deletes a list after moving all of its tasks, finished or not, to Home.
     * Throws [IllegalArgumentException] for Home.
     */
    suspend fun delete(listId: Long)
}

/** How long a finished task is kept before [CleanUp] deletes it. [code] is its text in storage and backups. */
enum class DeleteFinishedAfter(val code: String) {
    DAYS_30("30_DAYS"),
    DAYS_90("90_DAYS"),
    YEAR_1("1_YEAR"),
    NEVER("NEVER"),
    ;

    /** Tasks that were finished then or earlier are due at [now]; null when they never are. */
    fun cutOff(now: ZonedDateTime): ZonedDateTime? = when (this) {
        DAYS_30 -> now.minusDays(30)
        DAYS_90 -> now.minusDays(90)
        YEAR_1 -> now.minusYears(1)
        NEVER -> null
    }

    companion object {
        val DEFAULT = DAYS_90

        /** Null for text that is not a [code]. */
        fun fromCode(code: String): DeleteFinishedAfter? = entries.firstOrNull { it.code == code }
    }
}

/** The few settings the app has. */
interface SettingsRepository {

    /** The three preset reminder times, in the order of the chips. Always three. */
    fun observePresetTimes(): Flow<List<LocalTime>>

    /** Changes one preset. [index] is 0, 1 or 2. */
    suspend fun setPresetTime(index: Int, time: LocalTime)

    /** After what time [CleanUp] deletes finished tasks: [DeleteFinishedAfter.DEFAULT] until changed. */
    fun observeDeleteFinishedAfter(): Flow<DeleteFinishedAfter>

    /** The owner chose this, also when it is what it was before: from now on [CleanUp] deletes by it. */
    suspend fun setDeleteFinishedAfter(value: DeleteFinishedAfter)

    /** Whether ticking off a task makes a sound, see [FinishSound]: on until changed. */
    fun observeFinishSound(): Flow<Boolean>

    suspend fun setFinishSound(on: Boolean)

    companion object {
        val DEFAULT_PRESET_TIMES: List<LocalTime> = listOf(
            LocalTime.of(7, 0),
            LocalTime.of(14, 55),
            LocalTime.of(19, 0),
        )
    }
}
