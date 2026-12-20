package app.todoloo.reminders

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.todoloo.appContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A task's alarm went off: shows its notification if the task still wants it. */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderIntents.ACTION_FIRE) return
        val taskId = ReminderIntents.taskId(intent) ?: return
        handleAsync(context) { it.onAlarm(taskId) }
    }
}

/**
 * "Done" and "Snooze 1 hour" on a reminder notification. Neither opens the app. Also hears
 * that a reminder was swiped away, so the group summary does not stay behind alone.
 */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = ReminderIntents.taskId(intent) ?: return
        when (intent.action) {
            ReminderIntents.ACTION_DONE -> handleAsync(context) { it.onDone(taskId) }
            ReminderIntents.ACTION_SNOOZE -> handleAsync(context) { it.onSnooze(taskId) }
            ReminderIntents.ACTION_DISMISSED -> ReminderNotifier(context).onReminderGone(taskId)
        }
    }
}

/**
 * Rebuilds every alarm after the phone starts, after the app is updated, after the clock
 * or time zone changes, and when the exact-alarm permission is granted again. Alarms do
 * not survive a restart or an update, and a time-zone change moves the instant of every
 * reminder.
 */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        handleAsync(context) { it.rescheduleAll() }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}

/**
 * Runs [work] against the app's [AlarmReminderScheduler] with [BroadcastReceiver.goAsync],
 * finishing well inside the ten seconds a receiver is given. Runs on the main thread, which
 * the repositories allow; the database work itself moves off it. Does nothing while the app
 * is wired with another scheduler (the in-memory stand-in sets no alarms).
 */
private fun BroadcastReceiver.handleAsync(context: Context, work: suspend (AlarmReminderScheduler) -> Unit) {
    val scheduler = context.appContainer.reminders as? AlarmReminderScheduler ?: return
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
        try {
            withTimeoutOrNull(RECEIVER_TIMEOUT_MS) { work(scheduler) }
        } catch (e: Exception) {
            // A failed reminder must not crash the app; the next reschedule repairs the alarms.
            Log.e("Todoloo", "Reminder work failed", e)
        } finally {
            pending.finish()
        }
    }
}

private const val RECEIVER_TIMEOUT_MS = 8_000L
