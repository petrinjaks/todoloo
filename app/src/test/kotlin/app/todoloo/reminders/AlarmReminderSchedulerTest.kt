package app.todoloo.reminders

import android.app.AlarmManager
import app.todoloo.domain.NewTask
import app.todoloo.reminders.ReminderTestEnv.Companion.TODAY
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Duration
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
class AlarmReminderSchedulerTest {

    private val env = ReminderTestEnv()

    @After
    fun allowExactAlarmsAgain() = ShadowAlarmManager.setCanScheduleExactAlarms(true)

    @Test
    fun `a future reminder sets one exact alarm that fires in Doze at the right instant`() = runTest {
        env.tasks.add(NewTask("Call the supplier", day = TODAY, reminderTime = LocalTime.of(14, 0)))

        val alarm = env.onlyAlarm
        assertEquals(env.at(TODAY, LocalTime.of(14, 0)).toEpochMilli(), alarm.triggerAtMs)
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertEquals(ShadowAlarmManager.WINDOW_EXACT, alarm.windowLengthMs)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test
    fun `a reminder whose time has passed sets no alarm`() = runTest {
        env.tasks.add(NewTask("Morning call", day = TODAY, reminderTime = LocalTime.of(7, 0)))

        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `a task without a day or time sets no alarm`() = runTest {
        env.tasks.add(NewTask("No time", day = TODAY))
        env.tasks.add(NewTask("No day"))

        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `a carried-over task gets no alarm`() = runTest {
        env.tasks.add(NewTask("Yesterday's", day = TODAY.minusDays(1), reminderTime = LocalTime.of(20, 0)))

        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `changing the time moves the alarm`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))

        env.tasks.update(env.task(id)!!.copy(reminderTime = LocalTime.of(16, 30)))

        assertEquals(env.at(TODAY, LocalTime.of(16, 30)).toEpochMilli(), env.onlyAlarm.triggerAtMs)
    }

    @Test
    fun `moving the task to another day moves the alarm`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))

        env.tasks.update(env.task(id)!!.copy(day = TODAY.plusDays(1)))

        assertEquals(env.at(TODAY.plusDays(1), LocalTime.of(14, 0)).toEpochMilli(), env.onlyAlarm.triggerAtMs)
    }

    @Test
    fun `clearing the time removes the alarm`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))

        env.tasks.update(env.task(id)!!.copy(reminderTime = null))

        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `finishing the task removes the alarm`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))

        env.tasks.complete(id)

        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `deleting the task removes the alarm`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))

        env.tasks.delete(id)

        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `syncing twice leaves one alarm`() = runTest {
        val id = env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))

        env.reminders.sync(env.task(id)!!)
        env.reminders.sync(env.task(id)!!)

        assertEquals(1, env.alarms.size)
    }

    @Test
    fun `each task has its own alarm, and removing one leaves the other`() = runTest {
        val first = env.tasks.add(NewTask("First", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.tasks.add(NewTask("Second", day = TODAY, reminderTime = LocalTime.of(15, 0)))
        assertEquals(2, env.alarms.size)

        env.tasks.delete(first)

        assertEquals(env.at(TODAY, LocalTime.of(15, 0)).toEpochMilli(), env.onlyAlarm.triggerAtMs)
    }

    @Test
    fun `without exact-alarm access it falls back to an inexact alarm that still fires in Doze`() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        env.tasks.add(NewTask("Dentist", day = TODAY, reminderTime = LocalTime.of(14, 0)))

        val alarm = env.onlyAlarm
        assertEquals(env.at(TODAY, LocalTime.of(14, 0)).toEpochMilli(), alarm.triggerAtMs)
        assertNotEquals(ShadowAlarmManager.WINDOW_EXACT, alarm.windowLengthMs)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test
    fun `rescheduleAll after a restart sets exactly the alarms that should exist`() = runTest {
        env.tasks.add(NewTask("Later today", day = TODAY, reminderTime = LocalTime.of(14, 0)))
        env.tasks.add(NewTask("Tomorrow", day = TODAY.plusDays(1), reminderTime = LocalTime.of(7, 0)))
        env.tasks.add(NewTask("Passed", day = TODAY, reminderTime = LocalTime.of(6, 0)))
        env.tasks.add(NewTask("Carried over", day = TODAY.minusDays(2), reminderTime = LocalTime.of(9, 0)))
        env.tasks.add(NewTask("No time", day = TODAY))
        val finished = env.tasks.add(NewTask("Finished", day = TODAY, reminderTime = LocalTime.of(18, 0)))
        env.tasks.complete(finished)
        val expected = env.alarms.map { it.triggerAtMs }.sorted()
        env.wipeAlarms()

        env.reminders.rescheduleAll()

        assertEquals(
            listOf(env.at(TODAY, LocalTime.of(14, 0)), env.at(TODAY.plusDays(1), LocalTime.of(7, 0)))
                .map { it.toEpochMilli() },
            env.alarms.map { it.triggerAtMs }.sorted(),
        )
        assertEquals(expected, env.alarms.map { it.triggerAtMs }.sorted())
    }

    @Test
    fun `a reminder that came due while the phone was off is shown once when it starts`() = runTest {
        val id = env.tasks.add(NewTask("Call the supplier", day = TODAY, reminderTime = LocalTime.of(9, 0)))
        env.wipeAlarms()
        env.clock.advance(Duration.ofHours(2))

        env.reminders.rescheduleAll()
        assertNotNull(env.notificationFor(id))
        assertTrue(env.alarms.isEmpty())

        env.notificationManager.cancelAll()
        env.reminders.rescheduleAll()
        assertTrue(env.notifications.isEmpty())
    }

    @Test
    fun `a reminder missed while off on an earlier day is not shown`() = runTest {
        val id = env.tasks.add(NewTask("Call the supplier", day = TODAY, reminderTime = LocalTime.of(20, 0)))
        env.wipeAlarms()
        env.clock.advance(Duration.ofDays(1))

        env.reminders.rescheduleAll()

        assertNull(env.notificationFor(id))
        assertTrue(env.alarms.isEmpty())
    }

    @Test
    fun `a reminder set after its time had passed is never shown late`() = runTest {
        val id = env.tasks.add(NewTask("Morning call", day = TODAY, reminderTime = LocalTime.of(7, 0)))

        env.reminders.rescheduleAll()

        assertNull(env.notificationFor(id))
        assertTrue(env.alarms.isEmpty())
    }
}
