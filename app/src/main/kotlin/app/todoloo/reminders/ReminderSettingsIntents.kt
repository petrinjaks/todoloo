package app.todoloo.reminders

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Intents that open the phone's settings pages a reminder depends on, for the Settings
 * screen's reminder status. Start them with `context.startActivity(intent)`; each has
 * [Intent.FLAG_ACTIVITY_NEW_TASK] so any context works. All of them exist on API 26 to 37,
 * except that [exactAlarms] returns null where there is no such page.
 */
object ReminderSettingsIntents {

    /** The app's notification settings (the master switch and the "Reminders" channel). */
    fun notifications(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * The "Alarms and reminders" page, where the owner can allow exact alarms. Only Android
     * 12 and 12L (API 31 and 32) have it for this app: before that exact alarms need no
     * permission, and from Android 13 the app holds `USE_EXACT_ALARM`, which cannot be
     * revoked. Null on every other version.
     */
    fun exactAlarms(context: Context): Intent? =
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.S..Build.VERSION_CODES.S_V2) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri(context))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            null
        }

    /**
     * The app's details page. Its "Battery" (or "App battery usage") entry is where the
     * owner lifts a background restriction; there is no direct intent for that entry.
     */
    fun appDetails(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun packageUri(context: Context): Uri = Uri.parse("package:${context.packageName}")
}
