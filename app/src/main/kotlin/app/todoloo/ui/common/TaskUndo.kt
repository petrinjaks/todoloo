package app.todoloo.ui.common

import app.todoloo.domain.ReminderScheduler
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
        val snoozedUntil = reminders.snoozedUntil(taskId)
        val completion = tasks.complete(taskId) ?: return
        show("Finished: ${task.title}", taskId, snoozedUntil) { tasks.undoComplete(completion) }
    }

    /** Moves the task to [day], given that the current date is [today]. */
    suspend fun move(taskId: Long, day: LocalDate, today: LocalDate) {
        val task = tasks.getTask(taskId) ?: return
        val snoozedUntil = reminders.snoozedUntil(taskId)
        tasks.update(task.movedTo(day, today))
        show("Moved to ${Words.dayInSentence(day, today)}: ${task.title}", taskId, snoozedUntil) {
            tasks.getTask(taskId)?.let { tasks.update(it.movedBackTo(task)) }
        }
    }

    /** Deletes the task with its steps. Deleting a repeating task ends the repeat. */
    suspend fun delete(taskId: Long) {
        val snoozedUntil = reminders.snoozedUntil(taskId)
        val deleted = tasks.delete(taskId) ?: return
        show("Deleted: ${deleted.task.title}", taskId, snoozedUntil) { tasks.restore(deleted) }
    }

    /** Reverses the change the bar is about, and takes the bar away. */
    fun undo() {
        val current = bar.value ?: return
        _bar.clear()
        scope.launch { current.reverse() }
    }

    /** Offers [reverse], after which a reminder that was snoozed until [snoozedUntil] is snoozed again. */
    private fun show(message: String, taskId: Long, snoozedUntil: Instant?, reverse: suspend () -> Unit) =
        _bar.show(
            UndoUi(message) {
                reverse()
                if (snoozedUntil != null) tasks.getTask(taskId)?.let { reminders.snooze(it, snoozedUntil) }
            },
        )
}
