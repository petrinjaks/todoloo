package app.todoloo.fake

import app.todoloo.domain.BackupException
import app.todoloo.domain.BackupService
import app.todoloo.domain.BackupSummary
import app.todoloo.domain.CleanUp
import app.todoloo.domain.CleanUpQuestion
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.FinishSound
import app.todoloo.domain.FinishedTask
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ListSummary
import app.todoloo.domain.ReminderHealth
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.ReminderStatus
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import app.todoloo.domain.TodaySource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** [ListRepository] over an [InMemoryStore]. */
class InMemoryListRepository(private val store: InMemoryStore) : ListRepository {

    private fun MemoryState.ordered(): List<TaskList> =
        lists.sortedWith(compareByDescending<TaskList> { it.isHome }.thenBy { it.position }.thenBy { it.id })

    override fun observeLists(): Flow<List<ListSummary>> =
        store.state.map { s ->
            s.ordered().map { list ->
                ListSummary(list, s.tasks.count { it.listId == list.id && !it.isDone })
            }
        }.distinctUntilChanged()

    override fun observeListsOnly(): Flow<List<TaskList>> = store.state.map { it.ordered() }.distinctUntilChanged()

    override suspend fun getLists(): List<TaskList> = store.state.value.ordered()

    override suspend fun create(name: String): Long {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "A list needs a name" }
        return store.mutate { s ->
            val position = (s.lists.maxOfOrNull { it.position } ?: 0) + 1
            val list = TaskList(nextId(), clean, position, TaskList.nextColour(s.lists.map { it.colour }))
            s.copy(lists = s.lists + list) to list.id
        }
    }

    override suspend fun rename(listId: Long, name: String) {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "A list needs a name" }
        store.mutate { s ->
            s.copy(lists = s.lists.map { if (it.id == listId) it.copy(name = clean) else it }) to Unit
        }
    }

    override suspend fun setColour(listId: Long, colour: Int) {
        require(colour in 0 until TaskList.COLOUR_COUNT) { "There is no list colour $colour" }
        store.mutate { s ->
            s.copy(lists = s.lists.map { if (it.id == listId) it.copy(colour = colour) else it }) to Unit
        }
    }

    override suspend fun delete(listId: Long) {
        require(listId != TaskList.HOME_ID) { "Home cannot be deleted" }
        store.mutate { s ->
            s.copy(
                lists = s.lists.filter { it.id != listId },
                tasks = s.tasks.map { if (it.listId == listId) it.copy(listId = TaskList.HOME_ID) else it },
            ) to Unit
        }
    }
}

/** [SettingsRepository] over an [InMemoryStore]. */
class InMemorySettingsRepository(private val store: InMemoryStore) : SettingsRepository {

    override fun observePresetTimes(): Flow<List<LocalTime>> =
        store.state.map { it.presetTimes }.distinctUntilChanged()

    override suspend fun setPresetTime(index: Int, time: LocalTime) {
        require(index in 0..2) { "There are three preset times" }
        store.mutate { s ->
            s.copy(presetTimes = s.presetTimes.toMutableList().also { it[index] = time }) to Unit
        }
    }

    override fun observeDeleteFinishedAfter(): Flow<DeleteFinishedAfter> =
        store.state.map { it.deleteFinishedAfter }.distinctUntilChanged()

    override suspend fun setDeleteFinishedAfter(value: DeleteFinishedAfter) =
        store.mutate { s -> s.copy(deleteFinishedAfter = value, deleteFinishedAfterChosen = true) to Unit }

    override fun observeFinishSound(): Flow<Boolean> = store.state.map { it.finishSound }.distinctUntilChanged()

    override suspend fun setFinishSound(on: Boolean) = store.mutate { s -> s.copy(finishSound = on) to Unit }
}

/** [CleanUp] over an [InMemoryStore]. */
class InMemoryCleanUp(private val store: InMemoryStore, private val clock: Clock) : CleanUp {

    private fun MemoryState.due(after: DeleteFinishedAfter, at: Instant): List<Task> {
        val cutOff = after.cutOff(at.atZone(clock.zone))?.toInstant() ?: return emptyList()
        return tasks.filter { task -> task.day != null && task.completedAt?.isAfter(cutOff) == false }
    }

    private fun MemoryState.question(at: Instant): CleanUpQuestion? {
        if (deleteFinishedAfterChosen || due(deleteFinishedAfter, at).isEmpty()) return null
        return CleanUpQuestion(
            after = deleteFinishedAfter,
            due = DeleteFinishedAfter.entries.associateWith { choice ->
                due(choice, at).map { FinishedTask(it.id, it.completedAt!!) }.toSet()
            },
            at = at,
        )
    }

    private fun MemoryState.without(tasks: List<Task>): MemoryState {
        val ids = tasks.map { it.id }.toSet()
        return copy(tasks = this.tasks.filter { it.id !in ids }, steps = steps.filter { it.taskId !in ids })
    }

    override suspend fun question(): CleanUpQuestion? = store.state.value.question(clock.instant())

    override suspend fun answer(question: CleanUpQuestion, after: DeleteFinishedAfter): Boolean = store.mutate { s ->
        if (s.question(question.at) == question) {
            s.without(s.due(after, question.at)).copy(deleteFinishedAfter = after, deleteFinishedAfterChosen = true) to true
        } else {
            s to false
        }
    }

    override suspend fun run(): Int = store.mutate { s ->
        val due = if (s.deleteFinishedAfterChosen) s.due(s.deleteFinishedAfter, clock.instant()) else emptyList()
        s.without(due) to due.size
    }
}

/** There is nothing to back up in memory. */
class UnavailableBackupService : BackupService {
    override suspend fun exportTo(output: OutputStream): BackupSummary =
        throw BackupException("Backup is not available without the database.")

    override suspend fun importFrom(input: InputStream): BackupSummary =
        throw BackupException("Backup is not available without the database.")

    override suspend fun inspect(input: InputStream): BackupSummary =
        throw BackupException("Backup is not available without the database.")
}

/** A [ReminderScheduler] that sets no alarms and remembers what it was asked to do. */
class RecordingReminderScheduler : ReminderScheduler {
    val synced = mutableListOf<Task>()
    val cancelled = mutableListOf<Long>()
    var rescheduleAllCalls = 0
        private set

    override fun sync(task: Task) {
        synced += task
    }

    override fun cancel(taskId: Long) {
        cancelled += taskId
    }

    override fun ringsAt(taskId: Long): Instant? = null

    override fun snooze(task: Task, until: Instant) = Unit

    override suspend fun rescheduleAll() {
        rescheduleAllCalls++
    }
}

/** A [FinishSound] that is never heard and counts how often it was to be. */
class CountingFinishSound : FinishSound {
    var played = 0
        private set

    override fun prepare() = Unit

    override fun play() {
        played++
    }
}

class FixedReminderHealth(
    var current: ReminderStatus = ReminderStatus(
        notificationsAllowed = true,
        exactAlarmsAllowed = true,
        batteryUnrestricted = true,
    ),
) : ReminderHealth {
    override fun status(): ReminderStatus = current
}

/** A [TodaySource] that only changes when told to. For previews and tests. */
class FixedTodaySource(day: LocalDate) : TodaySource {
    private val state = MutableStateFlow(day)
    override val today: StateFlow<LocalDate> = state

    override fun refresh() = Unit

    fun set(day: LocalDate) {
        state.value = day
    }
}
