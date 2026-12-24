package app.todoloo.data

import androidx.room.withTransaction
import app.todoloo.domain.Completion
import app.todoloo.domain.DayRules
import app.todoloo.domain.HandOrder
import app.todoloo.domain.NewTask
import app.todoloo.domain.OpenDay
import app.todoloo.domain.Recurrence
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.StepPlace
import app.todoloo.domain.Task
import app.todoloo.domain.TaskDetail
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRepository
import app.todoloo.domain.TaskRow
import app.todoloo.domain.reordered
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * [TaskRepository] on the Room database.
 *
 * SQL narrows what is read; the day screens then apply [DayRules.showsOn] and
 * [DayRules.dayOrder] themselves, so the database and the pure rules cannot disagree.
 * The scheduler is told about every change only after the transaction has committed.
 */
class RoomTaskRepository(
    private val db: TodolooDatabase,
    private val clock: Clock,
    private val scheduler: ReminderScheduler,
) : TaskRepository {

    private val tasks = db.tasks()
    private val steps = db.steps()
    private val lists = db.lists()

    /**
     * The task that was deleted last, for [restore]. It gets a new position with all the others,
     * and new tasks go after it, so that it still has its place. Only used in transactions.
     */
    @Volatile
    private var lastDeleted: Task? = null

    /** "Now" at the precision the database stores, so what is written is what is read back. */
    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    override fun observeOpenForDay(day: LocalDate, today: LocalDate): Flow<List<TaskRow>> {
        val rows = if (day == today) tasks.observeOpenUpTo(today.toEpochDay()) else tasks.observeOpenOn(day.toEpochDay())
        return rows.map { entities ->
            entities.map { it.toDomain() }
                .filter { DayRules.showsOn(it.task, day, today) }
                .sortedWith(compareBy(DayRules.dayOrder) { it.task })
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    override fun observeDoneForDay(day: LocalDate, today: LocalDate): Flow<List<TaskRow>> {
        val rows = if (day == today) {
            val zone = clock.zone
            val from = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val until = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            tasks.observeFinishedBetween(from, until)
        } else {
            tasks.observeFinishedOn(day.toEpochDay())
        }
        return rows.toRows()
    }

    override fun observeList(listId: Long): Flow<List<TaskRow>> =
        tasks.observeList(listId).toRows()

    override fun observeAll(): Flow<List<TaskRow>> =
        tasks.observeAll().toRows()

    /** Off the main thread: there can be many tasks, each with its steps. */
    private fun Flow<List<TaskRowEntity>>.toRows(): Flow<List<TaskRow>> =
        map { entities -> entities.map { it.toDomain() } }.distinctUntilChanged().flowOn(Dispatchers.Default)

    override fun observeOpenCount(): Flow<Int> = tasks.observeOpenCount().distinctUntilChanged()

    override fun observeOpenDays(): Flow<Set<OpenDay>> =
        tasks.observeOpenDays().map { rows -> rows.mapTo(HashSet()) { it.toDomain() } }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    override fun observeTask(taskId: Long): Flow<TaskDetail?> =
        tasks.observeWithSteps(taskId).map { it?.toDomain() }.distinctUntilChanged()

    override suspend fun getTask(taskId: Long): Task? = tasks.get(taskId)?.toDomain()

    override suspend fun openTasksWithReminder(): List<Task> = tasks.openWithReminder().map { it.toDomain() }

    override suspend fun add(draft: NewTask): Long {
        val created = db.withTransaction {
            val task = Task(
                title = draft.title,
                listId = existingListOrHome(draft.listId),
                day = draft.day,
                reminderTime = draft.reminderTime,
                position = spacingOutIfFull { HandOrder.after(tasks.lastPosition(), lastDeleted?.position) },
                createdAt = now(),
            ).normalised()
            task.copy(id = tasks.insert(TaskEntity.from(task)))
        }
        scheduler.sync(created)
        return created.id
    }

    override suspend fun update(task: Task) {
        val saved = db.withTransaction {
            val stored = getPlaced(task.id) ?: return@withTransaction null
            val next = task.copy(
                listId = existingListOrHome(task.listId),
                position = stored.position,
                createdAt = Instant.ofEpochMilli(stored.createdAt),
                completedAt = stored.completedAt?.let(Instant::ofEpochMilli),
            ).normalised()
            tasks.update(TaskEntity.from(next))
            next
        }
        saved?.let(scheduler::sync)
    }

    override suspend fun reorder(taskId: Long, toId: Long) {
        if (taskId == toId) return
        db.withTransaction {
            if (getPlaced(taskId) == null || getPlaced(toId) == null) return@withTransaction
            val position = spacingOutIfFull {
                val task = tasks.get(taskId)!!.toDomain()
                val to = tasks.get(toId)!!.toDomain()
                val place = to.position!!
                // Next to one of several open tasks at the same position there is no room either.
                val others = tasks.openCountAt(place) - (if (task.position == place && !task.isDone) 1 else 0)
                when {
                    others > 1 -> null
                    DayRules.dayOrder.compare(task, to) < 0 -> HandOrder.between(place, tasks.positionAfter(place))
                    else -> HandOrder.between(tasks.positionBefore(place), place)
                }
            }
            tasks.setPositions(listOf(TaskPosition(taskId, position)))
        }
    }

    /** The stored task, after all tasks were given a position if it had none. */
    private suspend fun getPlaced(taskId: Long): TaskEntity? {
        val stored = tasks.get(taskId)
        if (stored == null || stored.position != null) return stored
        spaceOut()
        return tasks.get(taskId)
    }

    /** What [find] finds, if need be after making room between all tasks. */
    private suspend fun spacingOutIfFull(find: suspend () -> Int?): Int =
        find() ?: run {
            spaceOut()
            checkNotNull(find()) { "There is no room between spaced out tasks" }
        }

    private suspend fun spaceOut() {
        val stored = tasks.all().map { it.toDomain() }
        // An import can have brought it back.
        val deleted = lastDeleted?.takeIf { task -> stored.none { it.id == task.id } }
        val positions = HandOrder.spacedOut(stored + listOfNotNull(deleted))
        tasks.setPositions(stored.map { TaskPosition(it.id, positions.getValue(it.id)) })
        lastDeleted = deleted?.copy(position = positions[deleted.id])
    }

    override suspend fun complete(taskId: Long): Completion? {
        val now = now()
        val today = LocalDate.now(clock)
        val result = db.withTransaction {
            val task = tasks.get(taskId)?.toDomain()
            if (task == null || task.isDone) return@withTransaction null
            tasks.setCompletedAt(taskId, now.toEpochMilli())
            val finished = task.copy(completedAt = now)

            val next = nextOccurrence(task, today, now)
            Completion(taskId, next?.id) to listOfNotNull(finished, next)
        } ?: return null
        val (completion, touched) = result
        touched.forEach(scheduler::sync)
        return completion
    }

    /**
     * Creates the occurrence that follows [task] with its steps reset, or returns null when
     * the task does not repeat (any more) or the occurrence already exists. Runs inside [complete]'s
     * transaction.
     */
    private suspend fun nextOccurrence(task: Task, today: LocalDate, now: Instant): Task? {
        val rule = task.repeatRule ?: return null
        val nextDay = Recurrence.nextDay(task, today) ?: return null
        if (tasks.openOccurrenceExists(task.title, task.listId, rule.encode(), nextDay.toEpochDay())) return null

        val draft = task.copy(
            id = 0, day = nextDay, position = getPlaced(task.id)?.position, createdAt = now, completedAt = null,
        )
        val created = draft.copy(id = tasks.insert(TaskEntity.from(draft)))
        copySteps(fromTaskId = task.id, toTaskId = created.id)
        return created
    }

    /** Copies all steps, set to not done, keeping which step is under which. */
    private suspend fun copySteps(fromTaskId: Long, toTaskId: Long) {
        val (top, nested) = steps.forTask(fromTaskId).partition { it.parentId == null }
        val copyIds = steps.insertAll(top.map { it.copy(id = 0, taskId = toTaskId, done = false) })
        val copyOf = top.map { it.id }.zip(copyIds).toMap()
        steps.insertAll(
            nested.map { it.copy(id = 0, taskId = toTaskId, done = false, parentId = copyOf.getValue(it.parentId!!)) },
        )
    }

    override suspend fun undoComplete(completion: Completion) {
        val reopened = db.withTransaction {
            // Without the finished task, the next occurrence is all that is left of the repeat.
            val finished = tasks.get(completion.taskId) ?: return@withTransaction null
            completion.nextTaskId?.let { tasks.delete(it) }
            tasks.setCompletedAt(completion.taskId, null)
            finished.copy(completedAt = null).toDomain()
        } ?: return
        completion.nextTaskId?.let(scheduler::cancel)
        scheduler.sync(reopened)
    }

    override suspend fun reopen(taskId: Long) {
        val reopened = db.withTransaction {
            tasks.setCompletedAt(taskId, null)
            tasks.get(taskId)?.toDomain()
        }
        reopened?.let(scheduler::sync)
    }

    override suspend fun delete(taskId: Long): TaskDetail? {
        val deleted = db.withTransaction {
            val task = tasks.get(taskId) ?: return@withTransaction null
            val detail = TaskDetail(task.toDomain(), steps.forTask(taskId).map { it.toDomain() })
            tasks.delete(taskId)
            lastDeleted = detail.task
            detail
        }
        scheduler.cancel(taskId)
        return deleted
    }

    override suspend fun restore(deleted: TaskDetail) {
        val restored = db.withTransaction {
            if (tasks.get(deleted.task.id) != null) return@withTransaction null
            val place = (lastDeleted?.takeIf { it.id == deleted.task.id } ?: deleted.task).position
            lastDeleted = null
            val task = deleted.task.copy(listId = existingListOrHome(deleted.task.listId), position = place)
            tasks.insert(TaskEntity.from(task))
            // A step can only be stored after the one it is under.
            steps.insertAll(deleted.steps.sortedBy { it.parentId != null }.map(StepEntity::from))
            task
        }
        restored?.let(scheduler::sync)
    }

    override suspend fun clearDone(listId: Long) {
        val removed = db.withTransaction {
            tasks.finishedIdsInList(listId).also { if (it.isNotEmpty()) tasks.deleteAll(it) }
        }
        removed.forEach(scheduler::cancel)
    }

    override suspend fun addStep(taskId: Long, title: String, place: StepPlace): Long {
        val clean = title.trim()
        require(clean.isNotEmpty()) { "A step needs a title" }
        return db.withTransaction {
            require(tasks.get(taskId) != null) { "There is no task $taskId" }
            val others = steps.forTask(taskId).map { it.toDomain() }
            val (parentId, beforeId) = place.within(others)
            val position = others.firstOrNull { it.id == beforeId }?.position
                ?.also { steps.moveDownFrom(taskId, it) }
                ?: ((others.maxOfOrNull { it.position } ?: -1) + 1)
            steps.insert(StepEntity(taskId = taskId, title = clean, done = false, position = position, parentId = parentId))
        }
    }

    override suspend fun renameStep(stepId: Long, title: String) {
        val clean = title.trim()
        require(clean.isNotEmpty()) { "A step needs a title" }
        steps.rename(stepId, clean)
    }

    override suspend fun setStepDone(stepId: Long, done: Boolean) {
        if (done) steps.tick(stepId) else steps.untick(stepId)
    }

    override suspend fun reorderStep(stepId: Long, toId: Long) = db.withTransaction {
        val all = steps.taskOf(stepId)?.let { steps.forTask(it) }.orEmpty().map { it.toDomain() }
        for ((id, position) in all.reordered(stepId, toId)) steps.setPosition(id, position)
    }

    override suspend fun deleteStep(stepId: Long) {
        steps.delete(stepId)
    }

    /** No list stays no list; a list that does not exist becomes Home, so a task never points at nothing. */
    private suspend fun existingListOrHome(listId: Long?): Long? =
        if (listId == null || lists.exists(listId)) listId else TaskList.HOME_ID
}
