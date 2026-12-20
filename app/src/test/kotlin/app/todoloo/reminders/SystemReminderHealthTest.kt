package app.todoloo.reminders

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.todoloo.TodolooApp
import app.todoloo.domain.ReminderStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
class SystemReminderHealthTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app get() = shadowOf(context as TodolooApp)
    private val notifications get() = shadowOf(context.getSystemService(NotificationManager::class.java))
    private val health = SystemReminderHealth(context)

    @Before
    fun allGood() {
        app.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.setNotificationsEnabled(true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(context.getSystemService(ActivityManager::class.java)).setBackgroundRestricted(false)
    }

    @After
    fun allowExactAlarmsAgain() = ShadowAlarmManager.setCanScheduleExactAlarms(true)

    @Test
    fun `everything allowed is reliable`() {
        assertEquals(ReminderStatus(true, true, true), health.status())
        assertTrue(health.status().reliable)
    }

    @Test
    fun `a missing notification permission is reported`() {
        app.denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertEquals(ReminderStatus(false, true, true), health.status())
    }

    @Test
    fun `notifications switched off for the app are reported`() {
        notifications.setNotificationsEnabled(false)

        assertEquals(ReminderStatus(false, true, true), health.status())
    }

    @Test
    fun `a blocked Reminders channel is reported`() {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(ReminderNotifier.CHANNEL_ID, "Reminders", NotificationManager.IMPORTANCE_NONE),
        )

        assertEquals(ReminderStatus(false, true, true), health.status())
    }

    @Test
    fun `exact alarms not allowed are reported`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        assertEquals(ReminderStatus(true, false, true), health.status())
        assertFalse(health.status().reliable)
    }

    @Test
    fun `a background restriction is reported`() {
        shadowOf(context.getSystemService(ActivityManager::class.java)).setBackgroundRestricted(true)

        assertEquals(ReminderStatus(true, true, false), health.status())
    }

    @Test
    fun `the permission is only asked for while it is not granted`() {
        assertFalse(NotificationPermission.shouldAsk(context))

        app.denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertTrue(NotificationPermission.shouldAsk(context))
    }

    @Test
    fun `the settings intents name this app`() {
        val notificationSettings = ReminderSettingsIntents.notifications(context)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, notificationSettings.action)
        assertEquals(context.packageName, notificationSettings.getStringExtra(Settings.EXTRA_APP_PACKAGE))

        val details = ReminderSettingsIntents.appDetails(context)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, details.action)
        assertEquals("package:${context.packageName}", details.dataString)
        assertTrue(details.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)

        // From Android 13 the app holds USE_EXACT_ALARM, so there is no page to send the owner to.
        assertNull(ReminderSettingsIntents.exactAlarms(context))
    }
}
