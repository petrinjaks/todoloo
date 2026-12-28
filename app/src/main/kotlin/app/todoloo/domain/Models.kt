package app.todoloo.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * One thing to do.
 *
 * Invariants, enforced by every [TaskRepository] implementation when it writes:
 * - [title] is trimmed and never blank.
 * - A task without a [day] has no [reminderTime] and no [repeatRule]. Clearing the day
 *   clears both.
 * - Only a task that repeats daily has a [repeatLimit].
 * - [createdAt] never changes after the task is created.
 */
data class Task(
    val id: Long = 0,
    val title: String,
    val notes: String = "",
    /** The list the task is in, or null when it is in no list. */
    val listId: Long? = TaskList.HOME_ID,
    /** The day the task is assigned to, or null when it only waits in its list. */
    val day: LocalDate? = null,
    /** Time of the reminder on [day], or null for no reminder. */
    val reminderTime: LocalTime? = null,
    val repeatRule: RepeatRule? = null,
    /** When a daily repeat ends, or null when it goes on for good. */
    val repeatLimit: RepeatLimit? = null,
    /**
     * The task's place in the order set by hand, lowest first, shared by every screen; see
     * [HandOrder]. A new task goes last, and only [TaskRepository.reorder] moves it. The next
     * occurrence of a repeating task takes the place of the finished one. Null in a task from
     * before there was such an order; see [DayRules.dayOrder].
     */
    val position: Int? = null,
    val createdAt: Instant,
    val completedAt: Instant? = null,
) {
    val isDone: Boolean get() = completedAt != null

    /** Which choice of the "Repeats" row this task has. */
    val repeatKind: RepeatKind
        get() = when {
            repeatRule == null -> RepeatKind.NEVER
            repeatLimit != null -> RepeatKind.DAILY_FOR_N_DAYS
            else -> repeatRule.kind
        }

    /**
     * This task moved to [newDay], given that the current date is [today]. The repeat rule
     * keeps its anchor: moving one occurrence does not change the rule. A limited repeat that
     * has not begun moves as a whole, so it keeps its number of days. Once it has begun it
     * keeps its last day. Only an occurrence moved to the first day or earlier brings the
     * last day forward: one is finished already, so there are fewer left.
     */
    fun movedTo(newDay: LocalDate, today: LocalDate): Task {
        val limit = repeatLimit ?: return copy(day = newDay)
        val begins = maxOf(newDay, today)
        val begun = limit.firstDay.isBefore(today) || day?.isAfter(limit.firstDay) == true
        // Kept before the task's day, which is how a run that has begun is known.
        val firstDay = if (begun) minOf(limit.firstDay, begins.minusDays(1)) else begins
        return copy(day = newDay, repeatLimit = limit.copy(firstDay = firstDay))
    }

    /**
     * Undoes [movedTo], which made [from] out of [to] when the date was [today]: this task on
     * the day it had then, with the days of a limited repeat as they were. What else was changed
     * since is kept, as far as a task without a day can have it.
     */
    fun movedBack(from: Task, to: Task, today: LocalDate): Task {
        val day = to.day ?: return copy(day = null)
        // A limit that was chosen after the move has days of its own.
        if (repeatLimit?.firstDay != from.repeatLimit?.firstDay) return movedTo(day, today)
        return copy(day = day, repeatLimit = repeatLimit?.let { it.copy(firstDay = to.repeatLimit?.firstDay ?: it.firstDay) })
    }

    /**
     * This task with the invariants applied: the title trimmed, the reminder and repeat
     * rule dropped when there is no day, and the repeat limit dropped unless the task
     * repeats daily. Throws [IllegalArgumentException] when the title is blank.
     * Repositories call this before every write.
     */
    fun normalised(): Task {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty()) { "A task needs a title" }
        val rule = repeatRule.takeIf { day != null }
        return copy(
            title = cleanTitle,
            reminderTime = reminderTime.takeIf { day != null },
            repeatRule = rule,
            repeatLimit = repeatLimit.takeIf { rule == RepeatRule.Daily },
        )
    }
}

/** A subtask. [position] orders the steps under one parent, lowest first. */
data class Step(
    val id: Long = 0,
    val taskId: Long,
    val title: String,
    val done: Boolean = false,
    val position: Int = 0,
    /**
     * The step this one belongs under, or null when it is directly under the task. Two
     * levels at most: the parent is a step of the same task and has no parent itself.
     */
    val parentId: Long? = null,
)

data class TaskList(
    val id: Long = 0,
    val name: String,
    val position: Int = 0,
    /** Which of the [COLOUR_COUNT] fixed list colours this list has, counted from 0. */
    val colour: Int = 0,
) {
    /** Home is the default list. */
    val isHome: Boolean get() = id == HOME_ID

    companion object {
        /** Home always exists and always has this id. It can be renamed but not deleted. */
        const val HOME_ID: Long = 1L

        /** What Home is called until it is renamed. */
        const val HOME_NAME: String = "Home"

        const val COLOUR_COUNT: Int = 8

        /** The colour for a new list next to lists with the colours [used]: the least used one, lowest first. */
        fun nextColour(used: List<Int>): Int = (0 until COLOUR_COUNT).minBy { colour -> used.count { it == colour } }
    }
}

/** What the quick-add input produces. */
data class NewTask(
    val title: String,
    /** The list to add to, or null for no list. */
    val listId: Long? = TaskList.HOME_ID,
    val day: LocalDate? = null,
    val reminderTime: LocalTime? = null,
)

/** A task plus what a row needs to draw it: its list's name and its steps. */
data class TaskRow(
    val task: Task,
    /** Null when the task is in no list. */
    val listName: String?,
    /** In position order. Empty for a finished task, whose row does not list them. */
    val steps: List<Step> = emptyList(),
)

/** A task with its steps in position order, for the detail sheet. */
data class TaskDetail(
    val task: Task,
    val steps: List<Step>,
)

/** One day that has unfinished tasks of one list, or without a list when [listId] is null. */
data class OpenDay(
    val day: LocalDate,
    val listId: Long?,
)

/** A list with its count of unfinished tasks, for the Lists screen. */
data class ListSummary(
    val list: TaskList,
    val openCount: Int,
)

/**
 * Returned by [TaskRepository.complete] so the undo bar can reverse it.
 * [nextTaskId] is the occurrence that was created for a recurring task, if any.
 */
data class Completion(
    val taskId: Long,
    val nextTaskId: Long?,
)
