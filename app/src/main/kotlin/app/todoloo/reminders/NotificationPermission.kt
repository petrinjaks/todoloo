package app.todoloo.reminders

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** The notification permission, which exists from Android 13 (API 33). */
object NotificationPermission {

    /** True when the app may post notifications as far as the permission goes (always before Android 13). */
    fun isGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** True when asking would show the system dialog: Android 13+ and not granted yet. */
    fun shouldAsk(context: Context): Boolean = !isGranted(context)
}

/**
 * Returns a function to call at the moment the owner sets a reminder (and never at first
 * launch). On Android 13+ it shows the system's notification permission dialog if the
 * permission has not been granted; otherwise it does nothing. The answer is not reported
 * back: Settings reads it through [app.todoloo.domain.ReminderHealth], and the reminder is
 * saved either way.
 *
 * Usage, in the screen that sets a reminder:
 * ```
 * val askForNotifications = rememberNotificationPermissionRequest()
 * ... onReminderPicked = { time -> askForNotifications(); save(time) }
 * ```
 * The system shows the dialog at most twice; after the owner declines twice the call does
 * nothing, and the Settings screen points to the app's notification settings instead.
 */
@Composable
fun rememberNotificationPermissionRequest(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember(context, launcher) {
        {
            if (NotificationPermission.shouldAsk(context)) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
