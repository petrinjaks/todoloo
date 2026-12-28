package app.todoloo.reminders

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.ReminderTimes
import app.todoloo.domain.Task
import app.todoloo.domain.TaskRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * [ReminderScheduler] on [AlarmManager]: one alarm per task, identified by the task id,
 * set with `setExactAndAllowWhileIdle` so it fires at the minute even in Doze. When the
 * system does not allow exact alarms (Android 12 and 12L, where the owner can revoke
 * them) it falls back to `setAndAllowWhileIdle`, which still fires in Doze, a little late.
 *
 * Rules:
 * - Only a reminder still in the future gets an alarm. A reminder whose time has passed is
 *   never scheduled, so a carried-over task does not fire again, and a time picked after it
 *   has passed (07:00 chosen at 15:00) is never shown late.
 * - Two exceptions: a reminder that was armed and came due while the phone was off is shown
 *   once by [rescheduleAll] when the phone starts, if its day is still today; and one that
 *   came due between a change to its task and the undo of that change is shown by [snooze].
 * - "Snooze 1 hour" keeps a snooze for the task; its alarm survives a restart. Setting a
 *   new future reminder, finishing the task or removing its reminder drops the snooze.
 *
 * The repositories call [sync] and [cancel], the undo bar [ringsAt] and [snooze]; the
 * receivers in this package call the internal entry points. [tasks] and [lists] are providers because the task repository
 * itself is built with this scheduler.
 */
class AlarmReminderScheduler(
    context: Context,
    private val clock: Clock,
    private val tasks: () -> TaskRepository,
    private val lists: () -> ListRepository,
) : ReminderScheduler {

    private val context: Context = context.applicationContext
    private val alarmManager: AlarmManager = this.context.getSystemService(AlarmManager::class.java)
    private val store = ReminderStore(this.context)
    private val notifier = ReminderNotifier(this.context)
    private val lock = Any()

    override fun sync(task: Task): Unit = synchronized(lock) {
        val id = task.id
        val fireAt = ReminderTimes.fireAt(task, clock)?.toInstant()
        if (fireAt == null) {
            clear(id)
            return
        }
        if (fireAt.isAfter(clock.instant())) {
            // A new reminder ahead replaces any snooze and any notification already shown.
            store.clearSnooze(id)
            notifier.cancel(id)
            store.setArmed(id, fireAt)
            setAlarm(id, fireAt)
            return
        }
        // The reminder time has passed. Only an armed reminder that is still waiting to be
        // delivered keeps its claim; anything else is never shown late.
        if (store.armedAt(id)?.toEpochMilli() != fireAt.toEpochMilli()) store.clearArmed(id)
        val next = ringsAt(id)
        if (next == null) cancelAlarm(id) else setAlarm(id, next)
    }

    override fun cancel(taskId: Long) = synchronized(lock) { clear(taskId) }

    override fun ringsAt(taskId: Long): Instant? = listOfNotNull(store.armedAt(taskId), store.snoozeAt(taskId)).minOrNull()

    override fun snooze(task: Task, until: Instant): Unit = synchronized(lock) {
        store.setSnooze(task.id, until)
        sync(task)
    }

    /**
     * Rebuilds every alarm from [TaskRepository.openTasksWithReminder]. First drops the
     * alarms and bookkeeping of tasks that no longer have a reminder; then, for each open
     * task, shows once any armed reminder or snooze that came due while the phone was off
     * (a reminder only if its day is still today) and syncs its alarm.
     */
    override suspend fun rescheduleAll() {
        val open = tasks().openTasksWithReminder()
        val openIds = open.mapTo(HashSet()) { it.id }
        (store.knownTaskIds() - openIds).forEach(::cancel)
        open.forEach { deliverIfDue(it) }
    }

    /**
     * Re-arms the alarm of every open task with a reminder, as the process starts. A
     * force-stop (or a phone maker's task killer) removes all of an app's alarms, and
     * before Android 15 nothing tells the app, so the app checks each time it starts.
     *
     * Unlike [rescheduleAll] this never removes anything: it may run while the app, an
     * alarm or the boot broadcast changes tasks in the same fresh process, and a task read
     * a moment ago must not cost a newer reminder its alarm. Each task is read again just
     * before it is handled. Showing a reminder that came due while the app was stopped
     * goes through the same locked check as an alarm, so it is shown once at most, and a
     * snooze is kept. Returns how many tasks it handled.
     */
    internal suspend fun restoreAlarms(): Int {
        val open = tasks().openTasksWithReminder()
        open.forEach { listed -> tasks().getTask(listed.id)?.let { deliverIfDue(it) } }
        return open.size
    }

    /** The alarm for [taskId] went off. */
    internal suspend fun onAlarm(taskId: Long) {
        val task = tasks().getTask(taskId)
        if (task == null) cancel(taskId) else deliverIfDue(task)
    }

    /** "Done" on the notification: finishes the task (which also syncs its alarms). */
    internal suspend fun onDone(taskId: Long) {
        notifier.cancel(taskId)
        tasks().complete(taskId)
    }

    /** "Snooze 1 hour" on the notification. */
    internal suspend fun onSnooze(taskId: Long) {
        notifier.cancel(taskId)
        val task = tasks().getTask(taskId)
        if (task == null || ReminderTimes.fireAt(task, clock) == null) {
            cancel(taskId)
            return
        }
        snooze(task, clock.instant().plus(SNOOZE))
    }

    /**
     * Shows the reminder of [task] if a snooze or its armed reminder is due now, consuming
     * either so it is shown only once, then syncs the task's alarm.
     */
    private suspend fun deliverIfDue(task: Task) {
        val id = task.id
        val fireAt = ReminderTimes.fireAt(task, clock)
        val now = clock.instant()
        var show = false
        synchronized(lock) {
            val snooze = store.snoozeAt(id)
            if (snooze != null && !snooze.isAfter(now)) {
                store.clearSnooze(id)
                show = fireAt != null
            }
            val armed = store.armedAt(id)
            if (armed != null && fireAt != null && !armed.isAfter(now) &&
                armed.toEpochMilli() == fireAt.toInstant().toEpochMilli()
            ) {
                store.clearArmed(id)
                if (fireAt.toLocalDate() == LocalDate.now(clock)) show = true
            }
        }
        if (show) notifier.show(task, listNameOf(task))
        sync(task)
    }

    /** The name of the task's list, or null when it is in no list. */
    private suspend fun listNameOf(task: Task): String? =
        lists().getLists().firstOrNull { it.id == task.listId }?.name

    private fun clear(taskId: Long) {
        cancelAlarm(taskId)
        store.clearArmed(taskId)
        store.clearSnooze(taskId)
        notifier.cancel(taskId)
    }

    private fun setAlarm(taskId: Long, at: Instant) {
        val operation = ReminderIntents.alarm(context, taskId)
        val millis = at.toEpochMilli()
        if (exactAlarmsAllowed()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
                return
            } catch (_: SecurityException) {
                // Revoked between the check and the call: fall through to the inexact alarm.
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
    }

    private fun cancelAlarm(taskId: Long) {
        val operation = ReminderIntents.existingAlarm(context, taskId) ?: return
        alarmManager.cancel(operation)
        operation.cancel()
    }

    private fun exactAlarmsAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private companion object {
        val SNOOZE: Duration = Duration.ofHours(1)
    }
}
