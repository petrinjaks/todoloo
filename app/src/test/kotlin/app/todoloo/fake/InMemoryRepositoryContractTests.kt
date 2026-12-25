package app.todoloo.fake

import app.todoloo.domain.CleanUpContract
import app.todoloo.domain.ListRepositoryContract
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.Repositories
import app.todoloo.domain.SettingsRepositoryContract
import app.todoloo.domain.TaskRepositoryContract
import java.time.Clock

/* The repository contracts, run against the in-memory fakes the screens are built on. */

private fun inMemory(clock: Clock, scheduler: ReminderScheduler): Repositories {
    val store = InMemoryStore()
    return Repositories(
        tasks = InMemoryTaskRepository(store, clock, scheduler),
        lists = InMemoryListRepository(store),
        settings = InMemorySettingsRepository(store),
        cleanUp = InMemoryCleanUp(store, clock),
    )
}

class InMemoryTaskRepositoryContractTest : TaskRepositoryContract() {
    override fun open(clock: Clock, scheduler: ReminderScheduler) = inMemory(clock, scheduler)
}

class InMemoryListRepositoryContractTest : ListRepositoryContract() {
    override fun open(clock: Clock, scheduler: ReminderScheduler) = inMemory(clock, scheduler)
}

class InMemoryCleanUpContractTest : CleanUpContract() {
    override fun open(clock: Clock, scheduler: ReminderScheduler) = inMemory(clock, scheduler)
}

class InMemorySettingsRepositoryContractTest : SettingsRepositoryContract() {
    override fun open(clock: Clock, scheduler: ReminderScheduler) = inMemory(clock, scheduler)
}
