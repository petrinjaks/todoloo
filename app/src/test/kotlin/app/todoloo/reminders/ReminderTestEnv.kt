package app.todoloo.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.todoloo.AppContainer
import app.todoloo.TodolooApp
import app.todoloo.domain.BackupService
import app.todoloo.domain.CleanUp
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ReminderHealth
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.Task
import app.todoloo.domain.TaskRepository
import app.todoloo.domain.TodaySource
import app.todoloo.fake.CountingFinishSound
import app.todoloo.fake.FixedTodaySource
import app.todoloo.fake.InMemoryCleanUp
import app.todoloo.fake.InMemoryListRepository
import app.todoloo.fake.InMemorySettingsRepository
import app.todoloo.fake.InMemoryStore
import app.todoloo.fake.InMemoryTaskRepository
import app.todoloo.fake.UnavailableBackupService
import app.todoloo.ui.common.TaskUndo
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A clock the test moves by hand, in time and in zone. */
class SteppableClock(var now: Instant, var zoneId: ZoneId) : Clock() {
    override fun getZone(): ZoneId = zoneId
    override fun withZone(zone: ZoneId): Clock = SteppableClock(now, zone)
    override fun instant(): Instant = now

    fun advance(by: Duration) {
        now = now.plus(by)
    }
}

/**
 * The real reminder code over in-memory repositories, installed as the running app's
 * container so the receivers reach it through `context.appContainer`. Starts on
 * [TODAY] at 08:00 in [ZONE], with an empty store (only Home).
 */
class ReminderTestEnv : AppContainer {

    val context: Context = ApplicationProvider.getApplicationContext()
    override val clock = SteppableClock(TODAY.atTime(8, 0).atZone(ZONE).toInstant(), ZONE)
    override val today: TodaySource = FixedTodaySource(TODAY)
    private val store = InMemoryStore()

    private val module = RemindersModule(context, clock, { tasks }, { lists })
    override val reminders: ReminderScheduler = module.scheduler
    override val reminderHealth: ReminderHealth = module.health
    override val tasks: TaskRepository = InMemoryTaskRepository(store, clock, reminders)
    override val lists: ListRepository = InMemoryListRepository(store)
    override val settings: SettingsRepository = InMemorySettingsRepository(store)
    override val backup: BackupService = UnavailableBackupService()
    override val cleanUp: CleanUp = InMemoryCleanUp(store, clock)
    override val finishSound = CountingFinishSound()
    override val undo = TaskUndo(tasks, reminders)

    val alarmManager: AlarmManager = context.getSystemService(AlarmManager::class.java)
    val notificationManager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    init {
        // TodolooApp builds its own container in onCreate and offers no setter; tests swap it in.
        TodolooApp::class.java.getDeclaredField("container").apply {
            isAccessible = true
            set(context as TodolooApp, this@ReminderTestEnv)
        }
        shadowOf(context as TodolooApp).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // As on Android 13+, where the app holds USE_EXACT_ALARM. The shadow's flag is static, so set it explicitly.
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    val alarms: List<ShadowAlarmManager.ScheduledAlarm>
        get() = shadowOf(alarmManager).scheduledAlarms

    /** The one alarm that is set; fails when there is not exactly one. */
    val onlyAlarm: ShadowAlarmManager.ScheduledAlarm
        get() = alarms.single()

    val notifications: List<Notification>
        get() = shadowOf(notificationManager).allNotifications

    fun notificationFor(taskId: Long): Notification? =
        shadowOf(notificationManager).getNotification(ReminderNotifier.tag(taskId), ReminderNotifier.NOTIFICATION_ID)

    /** The instant of [time] on [day] in the clock's current zone. */
    fun at(day: LocalDate, time: LocalTime): Instant = day.atTime(time).atZone(clock.zone).toInstant()

    suspend fun task(id: Long): Task? = tasks.getTask(id)

    /** What a restart does to alarms: they are all gone. */
    fun wipeAlarms() {
        alarms.forEach { alarmManager.cancel(it.operation!!) }
        check(alarms.isEmpty())
    }

    /** Delivers [alarm] as the system would when it goes off. */
    fun fire(alarm: ShadowAlarmManager.ScheduledAlarm) {
        alarm.operation!!.send()
        idle()
    }

    /** Delivers the alarm intent of [taskId] directly, as a late alarm would arrive. */
    fun fireStale(taskId: Long) {
        context.sendBroadcast(
            Intent(context, ReminderAlarmReceiver::class.java)
                .setAction(ReminderIntents.ACTION_FIRE)
                .putExtra(ReminderIntents.EXTRA_TASK_ID, taskId),
        )
        idle()
    }

    fun broadcast(intent: Intent) {
        context.sendBroadcast(intent)
        idle()
    }

    fun idle() = shadowOf(Looper.getMainLooper()).idle()

    companion object {
        /** A Monday. */
        val TODAY: LocalDate = LocalDate.of(2026, 12, 21)
        val ZONE: ZoneId = ZoneId.of("Europe/Berlin")
    }
}
