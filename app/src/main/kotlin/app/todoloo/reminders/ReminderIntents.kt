package app.todoloo.reminders

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.todoloo.MainActivity
import java.time.LocalDate

/**
 * The intents behind a task's alarm and its notification. Each one carries a data URI
 * naming the task, so the system keeps one [PendingIntent] per task and purpose: setting
 * an alarm again replaces it, and cancelling it is exact. All of them are immutable.
 */
internal object ReminderIntents {

    const val ACTION_FIRE = "app.todoloo.reminders.action.FIRE"
    const val ACTION_DONE = "app.todoloo.reminders.action.DONE"
    const val ACTION_SNOOZE = "app.todoloo.reminders.action.SNOOZE"
    const val ACTION_DISMISSED = "app.todoloo.reminders.action.DISMISSED"
    private const val OPEN = "open"

    /** Long extra: the task the intent is about. */
    const val EXTRA_TASK_ID = "app.todoloo.reminders.extra.TASK_ID"

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    /** The alarm that fires the reminder of [taskId]. */
    fun alarm(context: Context, taskId: Long): PendingIntent =
        PendingIntent.getBroadcast(context, 0, alarmIntent(context, taskId), FLAGS)

    /** The alarm of [taskId] if one was ever created and not cancelled, without creating it. */
    fun existingAlarm(context: Context, taskId: Long): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            0,
            alarmIntent(context, taskId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        )

    fun done(context: Context, taskId: Long): PendingIntent =
        PendingIntent.getBroadcast(context, 0, actionIntent(context, ACTION_DONE, taskId), FLAGS)

    fun snooze(context: Context, taskId: Long): PendingIntent =
        PendingIntent.getBroadcast(context, 0, actionIntent(context, ACTION_SNOOZE, taskId), FLAGS)

    /** The reminder of [taskId] was swiped away (or cleared with the rest of the shade). */
    fun dismissed(context: Context, taskId: Long): PendingIntent =
        PendingIntent.getBroadcast(context, 0, actionIntent(context, ACTION_DISMISSED, taskId), FLAGS)

    /** Opens the app on [day]. */
    fun openDay(context: Context, taskId: Long, day: LocalDate): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            MainActivity.openDayIntent(context, day).setData(taskUri(OPEN, taskId)),
            FLAGS,
        )

    /** Opens the app on Today: the group summary's tap. */
    fun openToday(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            MainActivity.openTodayIntent(context).setData(Uri.parse("todoloo://reminders/today")),
            FLAGS,
        )

    fun taskId(intent: Intent): Long? =
        if (intent.hasExtra(EXTRA_TASK_ID)) intent.getLongExtra(EXTRA_TASK_ID, 0L) else null

    /** The task whose reminder was tapped, when [intent] is a reminder's content intent. */
    fun openedTaskId(intent: Intent): Long? {
        val data = intent.data ?: return null
        if (data.scheme != "todoloo" || data.host != "reminders") return null
        val segments = data.pathSegments
        return if (segments.size == 2 && segments[0] == OPEN) segments[1].toLongOrNull() else null
    }

    private fun alarmIntent(context: Context, taskId: Long): Intent =
        Intent(context, ReminderAlarmReceiver::class.java)
            .setAction(ACTION_FIRE)
            .setData(taskUri("alarm", taskId))
            .putExtra(EXTRA_TASK_ID, taskId)

    private fun actionIntent(context: Context, action: String, taskId: Long): Intent =
        Intent(context, ReminderActionReceiver::class.java)
            .setAction(action)
            .setData(taskUri("action", taskId))
            .putExtra(EXTRA_TASK_ID, taskId)

    private fun taskUri(purpose: String, taskId: Long): Uri = Uri.parse("todoloo://reminders/$purpose/$taskId")
}
