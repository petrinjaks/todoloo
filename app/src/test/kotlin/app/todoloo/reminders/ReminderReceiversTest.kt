package app.todoloo.reminders

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import app.todoloo.MainActivity
import app.todoloo.R
import app.todoloo.domain.NewTask
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.TaskList
import app.todoloo.reminders.ReminderTestEnv.Companion.TODAY
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class ReminderReceiversTest {

    private val env = ReminderTestEnv()

    /** Moves the clock to the alarm's instant and lets it go off. */
    private fun fireOnlyAlarm() {
        val alarm = env.onlyAlarm
        env.clock.now = java.time.Instant.ofEpochMilli(alarm.triggerAtMs)
        env.fire(alarm)
    }

    // Rescheduling

    @Test
    fun `the boot broadcast rebuilds the alarms`() = runTest {
        env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.wipeAlarms()

        env.broadcast(Intent(Intent.ACTION_BOOT_COMPLETED))

        assertEquals(env.at(TODAY, LocalTime.of(14, 0)).toEpochMilli(), env.onlyAlarm.triggerAtMs)
    }

    @Test
    fun `an app update rebuilds the alarms`() = runTest {
        env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.wipeAlarms()

        env.broadcast(Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        assertEquals(1, env.alarms.size)
    }

    @Test
    fun `a clock change rebuilds the alarms`() = runTest {
        env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.wipeAlarms()

        env.broadcast(Intent(Intent.ACTION_TIME_CHANGED))

        assertEquals(1, env.alarms.size)
    }

    @Test
    fun `after a time-zone change the alarm is at the new correct instant`() = runTest {
        env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        val berlin = env.onlyAlarm.triggerAtMs

        env.clock.zoneId = ZoneId.of("America/New_York")
        env.broadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))

        val newYork = TODAY.atTime(14, 0).atZone(ZoneId.of("America/New_York")).toInstant().toEpochMilli()
        assertEquals(newYork, env.onlyAlarm.triggerAtMs)
        assertEquals(Duration.ofHours(6).toMillis(), newYork - berlin)
    }

    // Firing

    @Test
    fun `the alarm shows the reminder notification`() = runTest {
        val work = env.lists.create("Work")
        val id = env.tasks.add(NewTask("Call the supplier", listId = work, day = TODAY, reminderTime = LocalTime.of(14, 55)))

        fireOnlyAlarm()

        val notification = env.notificationFor(id)!!
        assertEquals("Call the supplier", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("14:55 · Work", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(Notification.CATEGORY_REMINDER, notification.category)
        assertEquals(ReminderNotifier.CHANNEL_ID, notification.channelId)
        assertEquals(R.drawable.ic_notification, notification.smallIcon.resId)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertEquals(listOf("Done", "Snooze 1 hour"), notification.actions.map { it.title.toString() })

        val content = shadowOf(notification.contentIntent)
        assertTrue(content.isActivity)
        assertTrue(content.isImmutable)
        assertEquals(TODAY.toEpochDay(), content.savedIntent.getLongExtra(MainActivity.EXTRA_OPEN_DAY, -1))
        notification.actions.forEach { assertTrue(shadowOf(it.actionIntent).isImmutable) }

        val channel = env.notificationManager.getNotificationChannel(ReminderNotifier.CHANNEL_ID)
        assertEquals("Reminders", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `the notification of a task in no list shows only the time`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", listId = null, day = TODAY, reminderTime = LocalTime.of(9, 30)))

        fireOnlyAlarm()

        assertEquals("09:30", env.notificationFor(id)!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun `reminders fire for every list, and each opens its own task`() = runTest {
        val lists = listOf(TaskList.HOME_ID, env.lists.create("Work"), env.lists.create("Garden"), null)
        val ids = lists.map { env.tasks.add(NewTask("In list $it", listId = it, day = TODAY, reminderTime = LocalTime.of(9, 30))) }

        env.clock.advance(Duration.ofMinutes(90))
        env.alarms.toList().forEach(env::fire)

        for (id in ids) {
            val tap = shadowOf(env.notificationFor(id)!!.contentIntent).savedIntent
            assertEquals(id, ReminderIntents.openedTaskId(tap))
        }
        assertNull("the summary is about no single task", ReminderIntents.openedTaskId(shadowOf(summary()!!.contentIntent).savedIntent))
    }

    @Test
    fun `an alarm for a task finished in the meantime shows nothing`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.tasks.complete(id)
        env.clock.now = env.at(TODAY, LocalTime.of(14, 0))

        env.fireStale(id)

        assertTrue(env.notifications.isEmpty())
    }

    @Test
    fun `an alarm for a task deleted in the meantime shows nothing`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.tasks.delete(id)
        env.clock.now = env.at(TODAY, LocalTime.of(14, 0))

        env.fireStale(id)

        assertTrue(env.notifications.isEmpty())
    }

    @Test
    fun `an alarm for a reminder changed in the meantime shows nothing and keeps the new alarm`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.tasks.update(env.task(id)!!.copy(reminderTime = LocalTime.of(17, 0)))
        env.clock.now = env.at(TODAY, LocalTime.of(14, 0))

        env.fireStale(id)

        assertTrue(env.notifications.isEmpty())
        assertEquals(env.at(TODAY, LocalTime.of(17, 0)).toEpochMilli(), env.onlyAlarm.triggerAtMs)
    }

    @Test
    fun `an alarm whose reminder was removed in the meantime shows nothing`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.tasks.update(env.task(id)!!.copy(reminderTime = null))
        env.clock.now = env.at(TODAY, LocalTime.of(14, 0))

        env.fireStale(id)

        assertTrue(env.notifications.isEmpty())
    }

    @Test
    fun `an alarm fires its reminder only once`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        fireOnlyAlarm()
        env.notificationManager.cancelAll()

        env.fireStale(id)

        assertTrue(env.notifications.isEmpty())
    }

    // Notification actions

    @Test
    fun `Done finishes the task and removes the notification`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        fireOnlyAlarm()

        env.notificationFor(id)!!.actions[0].actionIntent.send()
        env.idle()

        assertTrue(env.task(id)!!.isDone)
        assertNull(env.notificationFor(id))
        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `Done on a recurring task creates the next occurrence with its alarm`() = runTest {
        val id = env.tasks.add(NewTask("Water the plants", day = TODAY, reminderTime = LocalTime.of(9, 0)))
        env.tasks.update(env.task(id)!!.copy(repeatRule = RepeatRule.Daily))
        fireOnlyAlarm()

        env.notificationFor(id)!!.actions[0].actionIntent.send()
        env.idle()

        val next = env.tasks.openTasksWithReminder().single()
        assertEquals("Water the plants", next.title)
        assertEquals(TODAY.plusDays(1), next.day)
        assertEquals(env.at(TODAY.plusDays(1), LocalTime.of(9, 0)).toEpochMilli(), env.onlyAlarm.triggerAtMs)
        assertNull(env.notificationFor(id))
    }

    @Test
    fun `Snooze removes the notification and sets an alarm one hour ahead`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        fireOnlyAlarm()
        val firedAt = env.clock.now

        env.notificationFor(id)!!.actions[1].actionIntent.send()
        env.idle()

        assertNull(env.notificationFor(id))
        assertEquals(firedAt.plus(Duration.ofHours(1)).toEpochMilli(), env.onlyAlarm.triggerAtMs)
        assertTrue(!env.task(id)!!.isDone)
    }

    @Test
    fun `a snooze survives a restart and shows the reminder again an hour later`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        fireOnlyAlarm()
        env.notificationFor(id)!!.actions[1].actionIntent.send()
        env.idle()
        val snoozedUntil = env.onlyAlarm.triggerAtMs

        env.wipeAlarms()
        env.broadcast(Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(snoozedUntil, env.onlyAlarm.triggerAtMs)

        fireOnlyAlarm()
        assertNotNull(env.notificationFor(id))
        assertTrue(env.alarms.isEmpty())
    }

    /** What can be undone, for a task with a reminder. */
    private val changes = listOf<suspend (Long) -> Unit>(
        { env.undo.complete(it) },
        { env.undo.move(it, TODAY.plusDays(1), TODAY) },
        { env.undo.delete(it) },
    )

    @Test
    fun `a reminder that comes due before a finish, a move or a delete is undone shows after the undo`() = runTest {
        for (change in changes) {
            val time = env.clock.now.atZone(env.clock.zone).toLocalTime().plusMinutes(1)
            val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = time))
            env.clock.advance(Duration.ofSeconds(58))
            change(id)
            env.clock.advance(Duration.ofSeconds(4))
            env.undo.undo()
            env.idle()

            env.fire(env.onlyAlarm)
            assertNotNull(env.notificationFor(id))
            assertTrue("it shows once", env.alarms.isEmpty())
            env.tasks.delete(id)
        }
    }

    @Test
    fun `a reminder changed to a time that has passed does not show at its old time when a move is undone`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.undo.move(id, TODAY.plusDays(1), TODAY)
        env.tasks.update(env.task(id)!!.copy(reminderTime = LocalTime.of(7, 0)))
        env.undo.undo()
        env.idle()

        assertEquals(TODAY, env.task(id)!!.day)
        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `undoing a finish, a move or a delete brings the snooze back`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(9, 0)))
        env.clock.advance(Duration.ofHours(1))
        env.fire(env.onlyAlarm)
        env.notificationFor(id)!!.actions[1].actionIntent.send() // Snooze
        env.idle()
        val snoozed = env.onlyAlarm.triggerAtMs
        val task = env.task(id)
        env.clock.advance(Duration.ofMinutes(10))

        for (change in changes) {
            change(id)
            assertTrue("the snooze is dropped", env.alarms.none { it.triggerAtMs == snoozed })
            env.undo.undo()
            env.idle()
            assertEquals(task, env.task(id))
            assertEquals(snoozed, env.onlyAlarm.triggerAtMs)
        }
        env.clock.advance(Duration.ofMinutes(50))
        env.fire(env.onlyAlarm)
        assertNotNull(env.notificationFor(id))
    }

    @Test
    fun `finishing a snoozed task in the app drops the snooze`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        fireOnlyAlarm()
        env.notificationFor(id)!!.actions[1].actionIntent.send()
        env.idle()

        env.tasks.complete(id)
        env.reminders.rescheduleAll()

        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `finishing a task in the app withdraws its notification`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        fireOnlyAlarm()

        env.tasks.complete(id)

        assertNull(env.notificationFor(id))
    }

    // Grouping: the app's own group and summary

    private fun summary(): Notification? =
        shadowOf(env.notificationManager).getNotification(ReminderNotifier.SUMMARY_TAG, ReminderNotifier.NOTIFICATION_ID)

    /** Several reminders at the same minute, all fired. */
    private suspend fun fireSeveral(count: Int): List<Long> {
        val ids = (1..count).map { env.tasks.add(NewTask("Task $it", day = TODAY, reminderTime = LocalTime.of(14, 0))) }
        env.clock.now = env.at(TODAY, LocalTime.of(14, 0))
        env.alarms.toList().forEach { env.fire(it) }
        return ids
    }

    @Test
    fun `every reminder is in the app's own group, and the summary is the app's, silent, opening Today`() = runTest {
        val ids = fireSeveral(5)

        ids.forEach { id ->
            val child = env.notificationFor(id)!!
            assertEquals(ReminderNotifier.GROUP_KEY, child.group)
            assertEquals(Notification.GROUP_ALERT_CHILDREN, child.groupAlertBehavior)
            assertTrue("a tap still opens the task's day", shadowOf(child.contentIntent).savedIntent.hasExtra(MainActivity.EXTRA_OPEN_DAY))
            assertNotNull("a swipe is heard", child.deleteIntent)
        }
        val summary = summary()!!
        assertEquals(ReminderNotifier.GROUP_KEY, summary.group)
        assertTrue(summary.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertEquals("a tap on the summary never dismisses the reminders", 0, summary.flags and Notification.FLAG_AUTO_CANCEL)
        assertEquals(Notification.GROUP_ALERT_CHILDREN, summary.groupAlertBehavior)
        val open = shadowOf(summary.contentIntent).savedIntent
        assertTrue(open.getBooleanExtra(MainActivity.EXTRA_OPEN_TODAY, false))
        assertTrue(!open.hasExtra(MainActivity.EXTRA_OPEN_DAY))
        assertEquals(6, env.notifications.size)
    }

    @Test
    fun `the summary stays while a reminder is left and goes with the last one`() = runTest {
        val (first, second, third) = fireSeveral(3)

        env.notificationFor(first)!!.actions[0].actionIntent.send() // Done
        env.idle()
        assertNotNull(summary())
        env.notificationFor(second)!!.actions[1].actionIntent.send() // Snooze
        env.idle()
        assertNotNull(summary())
        assertNotNull("the others are untouched", env.notificationFor(third))

        env.tasks.complete(third) // finished in the app
        assertNull(env.notificationFor(third))
        assertNull("no empty summary is left", summary())
        assertTrue(env.notifications.isEmpty())
    }

    @Test
    fun `a swiped-away last reminder takes the summary with it`() = runTest {
        val (first, second) = fireSeveral(2)
        val deletes = listOf(first, second).map { env.notificationFor(it)!!.deleteIntent }

        env.notificationManager.cancel(ReminderNotifier.tag(first), ReminderNotifier.NOTIFICATION_ID) // the system removes it
        deletes[0].send()
        env.idle()
        assertNotNull("one is still showing", summary())

        env.notificationManager.cancel(ReminderNotifier.tag(second), ReminderNotifier.NOTIFICATION_ID)
        deletes[1].send()
        env.idle()
        assertNull(summary())
    }

    @Test
    fun `a tapped last reminder takes the summary with it`() = runTest {
        val (first, second) = fireSeveral(2)
        val taps = listOf(first, second).map { shadowOf(env.notificationFor(it)!!.contentIntent).savedIntent }

        ReminderNotifier.onReminderOpened(env.context, taps[0])
        assertNull(env.notificationFor(first))
        assertNotNull(env.notificationFor(second))
        assertNotNull(summary())

        ReminderNotifier.onReminderOpened(env.context, taps[1])
        assertNull(summary())
    }

    @Test
    fun `opening the app any other way touches no reminder`() = runTest {
        val (first) = fireSeveral(2)
        ReminderNotifier.onReminderOpened(env.context, Intent(Intent.ACTION_MAIN))
        ReminderNotifier.onReminderOpened(env.context, shadowOf(summary()!!.contentIntent).savedIntent)
        assertNotNull(env.notificationFor(first))
        assertNotNull(summary())
    }

    // Restoring alarms when the process starts

    @Test
    fun `starting the app puts back alarms a force-stop removed`() = runTest {
        env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.tasks.add(NewTask("Later", day = TODAY.plusDays(1), reminderTime = LocalTime.of(9, 0)))
        env.wipeAlarms()

        assertEquals(2, (env.reminders as AlarmReminderScheduler).restoreAlarms())

        assertEquals(
            setOf(env.at(TODAY, LocalTime.of(14, 0)).toEpochMilli(), env.at(TODAY.plusDays(1), LocalTime.of(9, 0)).toEpochMilli()),
            env.alarms.map { it.triggerAtMs }.toSet(),
        )
    }

    @Test
    fun `restoring keeps a snooze`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        fireOnlyAlarm()
        env.notificationFor(id)!!.actions[1].actionIntent.send()
        env.idle()
        val snoozedUntil = env.onlyAlarm.triggerAtMs
        env.wipeAlarms()

        (env.reminders as AlarmReminderScheduler).restoreAlarms()

        assertEquals(snoozedUntil, env.onlyAlarm.triggerAtMs)
    }

    @Test
    fun `a reminder already shown by its alarm is not shown again by the restore`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        fireOnlyAlarm()
        env.notificationManager.cancelAll()

        (env.reminders as AlarmReminderScheduler).restoreAlarms()

        assertNull(env.notificationFor(id))
    }

    @Test
    fun `a reminder missed while the app was stopped is shown once, by whichever comes first`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.wipeAlarms() // force-stopped before 14:00
        env.clock.now = env.at(TODAY, LocalTime.of(14, 5))

        (env.reminders as AlarmReminderScheduler).restoreAlarms()
        assertNotNull(env.notificationFor(id))
        env.notificationManager.cancelAll()

        env.broadcast(Intent(Intent.ACTION_BOOT_COMPLETED)) // Android 15+ also sends this after a force-stop
        env.fireStale(id)
        assertNull("not a second time", env.notificationFor(id))
    }
}
