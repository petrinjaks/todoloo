package app.todoloo.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZonedDateTime

/**
 * Keeps the phone's alarms in step with the tasks. Repositories call this after every
 * write. The undo bar uses [ringsAt] and [snooze] to bring back a reminder that the undone
 * change had dropped. Nothing else needs to call this.
 *
 * A task has a reminder to fire when it is unfinished and has both a day and a reminder
 * time. It fires once, at that time on that day. A task that is carried over to a later
 * day does not fire again.
 */
interface ReminderScheduler {

    /**
     * Makes the alarm for [task] match the task as it is now: set for a reminder that is
     * still in the future, removed otherwise. Also withdraws a notification already shown
     * for the task, and any snooze, when the task is finished or no longer has a reminder.
     * Safe to call repeatedly.
     */
    fun sync(task: Task)

    /** The task was deleted: remove its alarm, its snooze and any notification shown for it. */
    fun cancel(taskId: Long)

    /** When the reminder of the task shows next, at its own time or after a snooze; null when it does not. */
    fun ringsAt(taskId: Long): Instant?

    /**
     * Snoozes the reminder of [task]: it shows at [until], or now when that has passed. Does
     * nothing for a task without a reminder, or with one that is still ahead.
     */
    fun snooze(task: Task, until: Instant)

    /**
     * Rebuilds every alarm from the stored tasks. Called after the phone restarts, after
     * the app is updated, after the clock or time zone changes, and after a backup is
     * imported.
     */
    suspend fun rescheduleAll()
}

/** When the reminder of a task fires. */
object ReminderTimes {

    /** The moment the reminder of [task] fires in the clock's time zone, or null when it has none. */
    fun fireAt(task: Task, clock: Clock): ZonedDateTime? {
        val day = task.day ?: return null
        val time = task.reminderTime ?: return null
        if (task.isDone) return null
        // atZone() moves a time that falls in a daylight-saving gap forward to the next valid time.
        return LocalDateTime.of(day, time).atZone(clock.zone)
    }
}

/** Whether reminders can be delivered on time, for the Settings screen. */
data class ReminderStatus(
    /** The app may show notifications (permission granted and not switched off). */
    val notificationsAllowed: Boolean,
    /** The app may set alarms that fire at the exact minute. */
    val exactAlarmsAllowed: Boolean,
    /** The phone is not restricting the app's background activity to save battery. */
    val batteryUnrestricted: Boolean,
) {
    val reliable: Boolean get() = notificationsAllowed && exactAlarmsAllowed && batteryUnrestricted
}

interface ReminderHealth {
    /** Reads the current state from the system. Cheap; call it whenever Settings is shown. */
    fun status(): ReminderStatus
}
