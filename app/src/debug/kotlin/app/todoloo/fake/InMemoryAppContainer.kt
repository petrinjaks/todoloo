package app.todoloo.fake

import app.todoloo.AppContainer
import app.todoloo.domain.BackupService
import app.todoloo.domain.CleanUp
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ReminderHealth
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskRepository
import app.todoloo.domain.TodaySource
import app.todoloo.ui.common.TaskUndo
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * An [AppContainer] with no database and no alarms. Used by previews and tests, and by
 * the app itself until the real implementations exist.
 */
class InMemoryAppContainer(
    override val clock: Clock,
    override val today: TodaySource,
    seed: MemoryState = MemoryState(),
) : AppContainer {
    val store = InMemoryStore(seed)
    override val reminders: ReminderScheduler = RecordingReminderScheduler()
    override val reminderHealth: ReminderHealth = FixedReminderHealth()
    override val tasks: TaskRepository = InMemoryTaskRepository(store, clock, reminders)
    override val lists: ListRepository = InMemoryListRepository(store)
    override val settings: SettingsRepository = InMemorySettingsRepository(store)
    override val backup: BackupService = UnavailableBackupService()
    override val cleanUp: CleanUp = InMemoryCleanUp(store, clock)
    override val finishSound = CountingFinishSound()
    override val undo = TaskUndo(tasks, reminders)

    companion object {
        /**
         * A container frozen at [day], 10:00, filled with [SampleData]. This is what
         * previews should use, so that rendered screens do not change from day to day.
         */
        fun preview(
            day: LocalDate = SampleData.REFERENCE_DAY,
            zone: ZoneId = ZoneId.of("UTC"),
        ): InMemoryAppContainer {
            val instant: Instant = day.atTime(10, 0).atZone(zone).toInstant()
            return InMemoryAppContainer(
                clock = Clock.fixed(instant, zone),
                today = FixedTodaySource(day),
                seed = SampleData.seed(day, zone),
            )
        }
    }
}
