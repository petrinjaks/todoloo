package app.todoloo

import android.content.Context
import app.todoloo.data.DataModule
import app.todoloo.domain.BackupService
import app.todoloo.domain.CleanUp
import app.todoloo.domain.FinishSound
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ReminderHealth
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskRepository
import app.todoloo.domain.TodaySource
import app.todoloo.reminders.RemindersModule
import app.todoloo.system.LiveSystemClock
import app.todoloo.system.SoundPoolFinishSound
import app.todoloo.system.SystemTodaySource
import app.todoloo.ui.common.TaskUndo
import java.time.Clock

/** Chooses the implementations behind [AppContainer]: the database and real alarms. */
fun createAppContainer(context: Context): AppContainer = RealAppContainer(context.applicationContext)

/**
 * The container of the running app.
 *
 * The data layer and the reminders need each other: repositories tell the scheduler about
 * every change, and the scheduler reads tasks back when it rebuilds its alarms. So the
 * scheduler is built first and is handed providers, which it only calls later.
 *
 * Nothing here touches the disk. The database opens on its first query, off the main
 * thread, so creating the container does not delay the first frame.
 */
private class RealAppContainer(appContext: Context) : AppContainer {
    override val clock: Clock = LiveSystemClock
    override val today: TodaySource = SystemTodaySource(appContext, clock)

    private val remindersModule = RemindersModule(
        context = appContext,
        clock = clock,
        tasks = { tasks },
        lists = { lists },
    )
    override val reminders: ReminderScheduler = remindersModule.scheduler
    override val reminderHealth: ReminderHealth = remindersModule.health

    private val data = DataModule(appContext, clock, reminders)
    override val tasks: TaskRepository = data.tasks
    override val lists: ListRepository = data.lists
    override val settings: SettingsRepository = data.settings
    override val backup: BackupService = data.backup
    override val cleanUp: CleanUp = data.cleanUp
    override val finishSound: FinishSound = SoundPoolFinishSound(appContext, settings)
    override val undo = TaskUndo(tasks, reminders)
}
