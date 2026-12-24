package app.todoloo.ui.common

import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.Task
import app.todoloo.domain.TaskRepository
import app.todoloo.ui.components.DialMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate

/** The undo bar's content: what it says, and what puts everything back. */
class UndoUi(val message: String, val reverse: suspend () -> Unit)

/**
 * The changes to a task that can be undone, and the undo bar of the last one. There is one
 * for the whole app, so a task deleted in its sheet can be brought back from the screen
 * under it. Used on the main thread.
 */
class TaskUndo(
    private val tasks: TaskRepository,
    private val reminders: ReminderScheduler,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _bar = TimedValue<UndoUi>(scope, DialMotion.UNDO_MILLIS)

    /** The undo bar, while it shows. It goes away by itself after [DialMotion.UNDO_MILLIS]. */
    val bar: StateFlow<UndoUi?> = _bar.value

    /** Finishes the task, see [TaskRepository.complete]. */
    suspend fun complete(taskId: Long) {
        val task = tasks.getTask(taskId) ?: return
        val rings = reminders.ringsAt(taskId)
        val completion = tasks.complete(taskId) ?: return
        show("Finished: ${task.title}", task, rings) { tasks.undoComplete(completion) }
    }

    /** Moves the task to [day], given that the current date is [today]. */
    suspend fun move(taskId: Long, day: LocalDate, today: LocalDate) {
        val task = tasks.getTask(taskId) ?: return
        val rings = reminders.ringsAt(taskId)
        val moved = task.movedTo(day, today)
        tasks.update(moved)
        show("Moved to ${Words.dayInSentence(day, today)}: ${task.title}", task, rings) {
            tasks.getTask(taskId)?.let { tasks.update(it.movedBack(from = moved, to = task, today)) }
        }
    }

    /** Deletes the task with its steps. Deleting an unfinished repeating task ends the repeat. */
    suspend fun delete(taskId: Long) {
        val rings = reminders.ringsAt(taskId)
        val deleted = tasks.delete(taskId) ?: return
        show("Deleted: ${deleted.task.title}", deleted.task, rings) { tasks.restore(deleted) }
    }

    /** Reverses the change the bar is about, and takes the bar away. */
    fun undo() {
        val current = bar.value ?: return
        _bar.clear()
        scope.launch { current.reverse() }
    }

    /**
     * Offers [reverse], after a change to a task that was [before]. The change dropped its
     * reminder, which was to show at [rings]; after [reverse] it does so again, also a snoozed
     * one and one that came due in the meantime, unless another time was chosen since.
     */
    private fun show(message: String, before: Task, rings: Instant?, reverse: suspend () -> Unit) =
        _bar.show(
            UndoUi(message) {
                reverse()
                if (rings != null) {
                    tasks.getTask(before.id)
                        ?.takeIf { it.day == before.day && it.reminderTime == before.reminderTime }
                        ?.let { reminders.snooze(it, rings) }
                }
            },
        )
}
