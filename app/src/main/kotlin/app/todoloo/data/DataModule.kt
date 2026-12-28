package app.todoloo.data

import android.content.Context
import app.todoloo.domain.BackupService
import app.todoloo.domain.CleanUp
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskRepository
import java.time.Clock

/**
 * The data layer in one object, for the app's wiring:
 * ```
 * val data = DataModule(context, clock, scheduler)
 * // tasks = data.tasks, lists = data.lists, settings = data.settings, backup = data.backup,
 * // cleanUp = data.cleanUp
 * ```
 * Building it does not touch the disk: Room opens [database] on the first query, which
 * repositories always run off the main thread, so app start is not delayed.
 *
 * [scheduler] is told about every task change; see [TaskRepository].
 */
class DataModule(
    val database: TodolooDatabase,
    clock: Clock,
    scheduler: ReminderScheduler,
) {
    /** The database file [TodolooDatabase.FILE_NAME] in the app's private storage. */
    constructor(context: Context, clock: Clock, scheduler: ReminderScheduler) :
        this(TodolooDatabase.onDisk(context), clock, scheduler)

    val tasks: TaskRepository = RoomTaskRepository(database, clock, scheduler)
    val lists: ListRepository = RoomListRepository(database)
    val settings: SettingsRepository = RoomSettingsRepository(database)
    val backup: BackupService = JsonBackupService(database, scheduler)
    val cleanUp: CleanUp = RoomCleanUp(database, clock)

    companion object {
        /** The same data layer on a database that lives only in memory. For tests. Close [database] afterwards. */
        fun inMemory(context: Context, clock: Clock, scheduler: ReminderScheduler): DataModule =
            DataModule(TodolooDatabase.inMemory(context), clock, scheduler)
    }
}
