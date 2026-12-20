package app.todoloo.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.todoloo.R
import app.todoloo.domain.Formats
import app.todoloo.domain.Task

/**
 * Shows and withdraws reminder notifications. There is at most one per task, tagged with
 * the task id.
 *
 * Every reminder belongs to the app's own group ([GROUP_KEY]), and while at least one is
 * showing the app also posts its own silent group summary. Without that, Android bundles
 * four or more reminders itself, and its own summary opens the launcher screen and
 * dismisses every reminder in the bundle when tapped. The app's summary instead opens
 * Today and is never dismissed by a tap, so no reminder disappears unless the owner acted
 * on it. With a single reminder Android shows only that reminder, as before.
 *
 * The summary is withdrawn when the last reminder goes away: through Done, Snooze, a tap
 * (MainActivity reports it with [onReminderOpened]), a swipe (each reminder's delete
 * intent), or the task being finished or deleted in the app.
 */
internal class ReminderNotifier(context: Context) {

    private val context: Context = context.applicationContext
    private val manager: NotificationManager = this.context.getSystemService(NotificationManager::class.java)

    /**
     * Shows the reminder of [task]: the title, then the time and [listName] (null for the
     * Inbox), with "Done" and "Snooze 1 hour". Tapping it opens the task's day.
     * Does nothing when the task has no day or no reminder time.
     */
    fun show(task: Task, listName: String?) {
        val day = task.day ?: return
        val time = task.reminderTime ?: return
        ensureChannel(context)

        val line = listOfNotNull(Formats.time(time), listName).joinToString(" · ")
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.dial_ink))
            .setContentTitle(task.title)
            .setContentText(line)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setGroup(GROUP_KEY)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setContentIntent(ReminderIntents.openDay(context, task.id, day))
            .setDeleteIntent(ReminderIntents.dismissed(context, task.id))
            .addAction(0, context.getString(R.string.reminder_action_done), ReminderIntents.done(context, task.id))
            .addAction(0, context.getString(R.string.reminder_action_snooze), ReminderIntents.snooze(context, task.id))
            .build()
        synchronized(groupLock) {
            try {
                manager.notify(tag(task.id), NOTIFICATION_ID, notification)
                if (!summaryShowing()) manager.notify(SUMMARY_TAG, NOTIFICATION_ID, summary())
            } catch (_: SecurityException) {
                // Notification permission was revoked; Settings reports it through ReminderHealth.
            }
        }
    }

    /** Withdraws the reminder of [taskId], and the group summary when it was the last one. */
    fun cancel(taskId: Long) {
        synchronized(groupLock) {
            manager.cancel(tag(taskId), NOTIFICATION_ID)
            withdrawSummaryIfAlone(gone = taskId)
        }
    }

    /**
     * The reminder of [taskId] already left the shade by itself (tapped or swiped away):
     * only the summary may need to go.
     */
    fun onReminderGone(taskId: Long) {
        synchronized(groupLock) { withdrawSummaryIfAlone(gone = taskId) }
    }

    /** The task ids of the reminders showing now, leaving out [gone]. */
    private fun showingReminders(gone: Long?): Set<Long> =
        manager.activeNotifications
            .filter { it.id == NOTIFICATION_ID }
            .mapNotNull { taskIdOfTag(it.tag) }
            .filterTo(HashSet()) { it != gone }

    private fun summaryShowing(): Boolean =
        manager.activeNotifications.any { it.id == NOTIFICATION_ID && it.tag == SUMMARY_TAG }

    /**
     * Cancels the summary once no reminder is left. Never while one is: cancelling a
     * summary takes its group's reminders with it.
     */
    private fun withdrawSummaryIfAlone(gone: Long) {
        if (showingReminders(gone).isEmpty()) manager.cancel(SUMMARY_TAG, NOTIFICATION_ID)
    }

    /** The app's own group summary: silent, opens Today, and stays when tapped. */
    private fun summary() = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(ContextCompat.getColor(context, R.color.dial_ink))
        .setContentTitle(context.getString(R.string.reminder_channel_name))
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setGroup(GROUP_KEY)
        .setGroupSummary(true)
        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        .setSilent(true)
        .setAutoCancel(false)
        .setContentIntent(ReminderIntents.openToday(context))
        .build()

    companion object {
        /** The id of the "Reminders" notification channel. */
        const val CHANNEL_ID = "reminders"

        /** All reminder notifications share this id; the tag tells them apart. */
        const val NOTIFICATION_ID = 1

        /** The group every reminder and the app's summary belong to. */
        const val GROUP_KEY = "app.todoloo.reminders.GROUP"

        /** The tag of the group summary, which shares [NOTIFICATION_ID] with the reminders. */
        const val SUMMARY_TAG = "reminders-summary"

        private const val TAG_PREFIX = "task-"

        /** Posting and withdrawing the summary must not interleave between two threads. */
        private val groupLock = Any()

        /** The notification tag for the reminder of [taskId]. */
        fun tag(taskId: Long): String = "$TAG_PREFIX$taskId"

        private fun taskIdOfTag(tag: String?): Long? = tag?.takeIf { it.startsWith(TAG_PREFIX) }
            ?.removePrefix(TAG_PREFIX)?.toLongOrNull()

        /**
         * MainActivity was opened by a tap on a reminder ([intent] is the reminder's own
         * content intent): the reminder goes (it auto-cancels anyway), and so does the
         * summary if that was the last one. Does nothing for any other intent.
         */
        fun onReminderOpened(context: Context, intent: Intent) {
            val taskId = ReminderIntents.openedTaskId(intent) ?: return
            ReminderNotifier(context).cancel(taskId)
        }

        /**
         * Creates the "Reminders" channel if it does not exist yet. High importance, so a
         * reminder makes a sound and appears as a heads-up notification.
         */
        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.reminder_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.reminder_channel_description)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
