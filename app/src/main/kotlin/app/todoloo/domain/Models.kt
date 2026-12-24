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
 * - [createdAt] never changes after the task is created.
 */
data class Task(
    val id: Long = 0,
    val title: String,
    val notes: String = "",
    val listId: Long = TaskList.INBOX_ID,
    /** The day the task is assigned to, or null when it only waits in its list. */
    val day: LocalDate? = null,
    /** Time of the reminder on [day], or null for no reminder. */
    val reminderTime: LocalTime? = null,
    val repeatRule: RepeatRule? = null,
    val createdAt: Instant,
    val completedAt: Instant? = null,
) {
    val isDone: Boolean get() = completedAt != null

    /**
     * This task with the invariants applied: the title trimmed, and the reminder and
     * repeat rule dropped when there is no day. Throws [IllegalArgumentException] when
     * the title is blank. Repositories call this before every write.
     */
    fun normalised(): Task {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty()) { "A task needs a title" }
        return if (day == null) {
            copy(title = cleanTitle, reminderTime = null, repeatRule = null)
        } else {
            copy(title = cleanTitle)
        }
    }
}

/** A subtask. [position] orders the steps of one task, lowest first. */
data class Step(
    val id: Long = 0,
    val taskId: Long,
    val title: String,
    val done: Boolean = false,
    val position: Int = 0,
)

data class TaskList(
    val id: Long = 0,
    val name: String,
    val position: Int = 0,
    val isInbox: Boolean = false,
) {
    companion object {
        /** The Inbox always exists, always has this id, and cannot be deleted. It can be renamed. */
        const val INBOX_ID: Long = 1L

        /** The Inbox's name until the owner renames it. */
        const val INBOX_NAME: String = "Inbox"
    }
}

/** What the quick-add input produces. */
data class NewTask(
    val title: String,
    val listId: Long = TaskList.INBOX_ID,
    val day: LocalDate? = null,
    val reminderTime: LocalTime? = null,
)

/** A task plus what a row needs to draw it: its list's name and its step progress. */
data class TaskRow(
    val task: Task,
    val listName: String,
    val listIsInbox: Boolean,
    val stepsDone: Int,
    val stepsTotal: Int,
)

/** A task with its steps in position order, for the detail sheet. */
data class TaskDetail(
    val task: Task,
    val steps: List<Step>,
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
