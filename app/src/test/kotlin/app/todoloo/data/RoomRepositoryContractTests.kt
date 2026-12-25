package app.todoloo.data

import androidx.test.core.app.ApplicationProvider
import app.todoloo.domain.CleanUpContract
import app.todoloo.domain.ListRepositoryContract
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.Repositories
import app.todoloo.domain.SettingsRepositoryContract
import app.todoloo.domain.TaskRepositoryContract
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock

/* The repository contracts, run against Room on an in-memory database. */

private fun room(clock: Clock, scheduler: ReminderScheduler): Repositories {
    val data = DataModule.inMemory(ApplicationProvider.getApplicationContext(), clock, scheduler)
    return Repositories(
        tasks = data.tasks,
        lists = data.lists,
        settings = data.settings,
        cleanUp = data.cleanUp,
        close = { data.database.close() },
    )
}

@RunWith(RobolectricTestRunner::class)
class RoomTaskRepositoryContractTest : TaskRepositoryContract() {
    override fun open(clock: Clock, scheduler: ReminderScheduler) = room(clock, scheduler)
}

@RunWith(RobolectricTestRunner::class)
class RoomListRepositoryContractTest : ListRepositoryContract() {
    override fun open(clock: Clock, scheduler: ReminderScheduler) = room(clock, scheduler)
}

@RunWith(RobolectricTestRunner::class)
class RoomCleanUpContractTest : CleanUpContract() {
    override fun open(clock: Clock, scheduler: ReminderScheduler) = room(clock, scheduler)
}

@RunWith(RobolectricTestRunner::class)
class RoomSettingsRepositoryContractTest : SettingsRepositoryContract() {
    override fun open(clock: Clock, scheduler: ReminderScheduler) = room(clock, scheduler)
}
