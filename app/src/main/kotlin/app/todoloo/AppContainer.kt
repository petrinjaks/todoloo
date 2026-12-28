package app.todoloo

import androidx.compose.runtime.staticCompositionLocalOf
import app.todoloo.domain.BackupService
import app.todoloo.domain.CleanUp
import app.todoloo.domain.FinishSound
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ReminderHealth
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskRepository
import app.todoloo.domain.TodaySource
import app.todoloo.ui.common.TaskUndo
import java.time.Clock

/**
 * Everything the screens and receivers depend on, built once per process in
 * [TodolooApp]. There is no dependency-injection framework: this interface is the whole
 * wiring, and [createAppContainer] in AppWiring.kt is the one place that chooses the
 * implementations.
 */
interface AppContainer {
    /** The single source of "now". Its zone follows the phone's time zone. */
    val clock: Clock
    val today: TodaySource
    val tasks: TaskRepository
    val lists: ListRepository
    val settings: SettingsRepository
    val backup: BackupService
    val cleanUp: CleanUp
    val reminders: ReminderScheduler
    val reminderHealth: ReminderHealth
    val finishSound: FinishSound

    /** Finishing, moving and deleting tasks so that it can be undone from any screen. */
    val undo: TaskUndo
}

/** The container for the composition. Provided by MainActivity, and by previews with fakes. */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> {
    error("No AppContainer provided")
}
