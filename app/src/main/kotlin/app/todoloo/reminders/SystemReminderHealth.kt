package app.todoloo.reminders

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import app.todoloo.domain.ReminderHealth
import app.todoloo.domain.ReminderStatus

/**
 * [ReminderHealth] read from the system each time [status] is called:
 * - notifications: the permission is granted (Android 13+), the app's notifications are on,
 *   and the "Reminders" channel is not blocked;
 * - exact alarms: always true before Android 12; from then on what
 *   `AlarmManager.canScheduleExactAlarms()` says;
 * - battery: the owner has not restricted the app's background activity
 *   (`ActivityManager.isBackgroundRestricted`, Android 9+; always true before).
 *
 * It never asks for the "ignore battery optimisations" exemption.
 */
class SystemReminderHealth(context: Context) : ReminderHealth {

    private val context: Context = context.applicationContext

    override fun status(): ReminderStatus = ReminderStatus(
        notificationsAllowed = notificationsAllowed(),
        exactAlarmsAllowed = exactAlarmsAllowed(),
        batteryUnrestricted = batteryUnrestricted(),
    )

    private fun notificationsAllowed(): Boolean {
        if (!NotificationPermission.isGranted(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(ReminderNotifier.CHANNEL_ID)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun exactAlarmsAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun batteryUnrestricted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
            !context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
}
