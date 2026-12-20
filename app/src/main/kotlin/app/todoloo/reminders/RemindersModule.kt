package app.todoloo.reminders

import android.content.Context
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ReminderHealth
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.TaskRepository
import java.time.Clock

/**
 * The one entry point for wiring reminders into the [app.todoloo.AppContainer].
 *
 * [tasks] and [lists] are providers because the task repository is itself built with
 * [scheduler]; they are first called when an alarm fires or [ReminderScheduler.rescheduleAll]
 * runs, never during construction. [clock] must be the container's clock, whose zone follows
 * the phone's time zone.
 *
 * The receivers in this package reach the scheduler through `context.appContainer.reminders`,
 * so the container must expose [scheduler] as its `reminders` (and [health] as its
 * `reminderHealth`). With any other scheduler there the receivers do nothing.
 */
class RemindersModule(
    context: Context,
    clock: Clock,
    tasks: () -> TaskRepository,
    lists: () -> ListRepository,
) {
    val scheduler: ReminderScheduler = AlarmReminderScheduler(context, clock, tasks, lists)
    val health: ReminderHealth = SystemReminderHealth(context)
}
