package app.todoloo.fake

import app.todoloo.domain.Completion
import app.todoloo.domain.DayRules
import app.todoloo.domain.HandOrder
import app.todoloo.domain.NewTask
import app.todoloo.domain.OpenDay
import app.todoloo.domain.Recurrence
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.Step
import app.todoloo.domain.StepPlace
import app.todoloo.domain.Task
import app.todoloo.domain.TaskDetail
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRepository
import app.todoloo.domain.TaskRow
import app.todoloo.domain.reordered
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate

/** [TaskRepository] over an [InMemoryStore]. Follows the same contract as the real one. */
class InMemoryTaskRepository(
    private val store: InMemoryStore,
    private val clock: Clock,
    private val scheduler: ReminderScheduler,
) : TaskRepository {

    /** The task that was deleted last, with the place it has among the others now. Only used while the store changes. */
    private var lastDeleted: Task? = null

    private fun MemoryState.row(task: Task): TaskRow = TaskRow(
        task = task,
        listName = lists.firstOrNull { it.id == task.listId }?.name,
        steps = if (task.isDone) emptyList() else steps.filter { it.taskId == task.id }.sortedBy { it.position },
    )

    private fun MemoryState.existingListOrHome(listId: Long?): Long? =
        if (listId == null || lists.any { it.id == listId }) listId else TaskList.HOME_ID

    override fun observeOpenForDay(day: LocalDate, today: LocalDate): Flow<List<TaskRow>> =
        store.state.map { s ->
            s.tasks.filter { DayRules.showsOn(it, day, today) }
                .sortedWith(DayRules.dayOrder)
                .map { s.row(it) }
        }.distinctUntilChanged()

    override fun observeDoneForDay(day: LocalDate, today: LocalDate): Flow<List<TaskRow>> =
        store.state.map { s ->
            s.tasks.filter { task ->
                val finishedAt = task.completedAt ?: return@filter false
                if (day == today) {
                    finishedAt.atZone(clock.zone).toLocalDate() == today
                } else {
                    task.day == day
                }
            }
                .sortedWith(compareByDescending<Task> { it.completedAt }.thenByDescending { it.id })
                .map { s.row(it) }
        }.distinctUntilChanged()

    override fun observeList(listId: Long): Flow<List<TaskRow>> =
        store.state.map { s -> s.tasks.filter { it.listId == listId }.map { s.row(it) } }
            .distinctUntilChanged()

    override fun observeAll(): Flow<List<TaskRow>> =
        store.state.map { s -> s.tasks.map { s.row(it) } }.distinctUntilChanged()

    override fun observeOpenCount(): Flow<Int> =
        store.state.map { s -> s.tasks.count { !it.isDone } }.distinctUntilChanged()

    override fun observeOpenDays(): Flow<Set<OpenDay>> =
        store.state.map { s ->
            s.tasks.filter { !it.isDone }.mapNotNull { task -> task.day?.let { OpenDay(it, task.listId) } }.toSet()
        }.distinctUntilChanged()

    override fun observeTask(taskId: Long): Flow<TaskDetail?> =
        store.state.map { s ->
            s.tasks.firstOrNull { it.id == taskId }?.let { task ->
                TaskDetail(task, s.steps.filter { it.taskId == taskId }.sortedBy { it.position })
            }
        }.distinctUntilChanged()

    override suspend fun getTask(taskId: Long): Task? =
        store.state.value.tasks.firstOrNull { it.id == taskId }

    override suspend fun openTasksWithReminder(): List<Task> =
        store.state.value.tasks.filter { !it.isDone && it.day != null && it.reminderTime != null }

    override suspend fun add(draft: NewTask): Long {
        val task = store.mutate { state ->
            fun MemoryState.lastPosition() = HandOrder.after(tasks.mapNotNull { it.position }.maxOrNull(), lastDeleted?.position)
            val s = if (state.lastPosition() == null) state.spacedOut() else state
            val listId = s.existingListOrHome(draft.listId)
            val created = Task(
                id = nextId(),
                title = draft.title,
                listId = listId,
                day = draft.day,
                reminderTime = draft.reminderTime,
                position = s.lastPosition(),
                createdAt = clock.instant(),
            ).normalised()
            s.copy(tasks = s.tasks + created) to created
        }
        scheduler.sync(task)
        return task.id
    }

    override suspend fun update(task: Task) {
        val saved = store.mutate { state ->
            val s = state.placed(task.id)
            val stored = s.tasks.firstOrNull { it.id == task.id } ?: return@mutate s to null
            val next = task.copy(
                listId = s.existingListOrHome(task.listId),
                position = stored.position,
                createdAt = stored.createdAt,
                completedAt = stored.completedAt,
            ).normalised()
            s.copy(tasks = s.tasks.map { if (it.id == next.id) next else it }) to next
        }
        saved?.let(scheduler::sync)
    }

    override suspend fun reorder(taskId: Long, toId: Long) {
        if (taskId == toId) return
        store.mutate { state ->
            if (setOf(taskId, toId).any { id -> state.tasks.none { it.id == id } }) return@mutate state to Unit
            val placed = state.placed(taskId).placed(toId)
            val s = if (placed.positionAt(taskId, toId) == null) placed.spacedOut() else placed
            val position = checkNotNull(s.positionAt(taskId, toId))
            s.copy(tasks = s.tasks.map { if (it.id == taskId) it.copy(position = position) else it }) to Unit
        }
    }

    /** The position that takes the task to where [toId] is, or null when there is no room. */
    private fun MemoryState.positionAt(taskId: Long, toId: Long): Int? {
        val task = tasks.first { it.id == taskId }
        val to = tasks.first { it.id == toId }
        val place = to.position!!
        if (tasks.count { it.id != taskId && !it.isDone && it.position == place } > 1) return null
        val others = tasks.mapNotNull { it.position }
        return if (DayRules.dayOrder.compare(task, to) < 0) {
            HandOrder.between(place, others.filter { it > place }.minOrNull())
        } else {
            HandOrder.between(others.filter { it < place }.maxOrNull(), place)
        }
    }

    /** With a position for every task, if the task [taskId] has none. */
    private fun MemoryState.placed(taskId: Long): MemoryState =
        if (tasks.any { it.id == taskId && it.position == null }) spacedOut() else this

    private fun MemoryState.spacedOut(): MemoryState {
        val deleted = lastDeleted?.takeIf { task -> tasks.none { it.id == task.id } }
        val positions = HandOrder.spacedOut(tasks + listOfNotNull(deleted))
        lastDeleted = deleted?.copy(position = positions[deleted.id])
        return copy(tasks = tasks.map { it.copy(position = positions.getValue(it.id)) })
    }

    override suspend fun complete(taskId: Long): Completion? {
        val now = clock.instant()
        val today = LocalDate.now(clock)
        val (completion, touched) = store.mutate { state ->
            // The next occurrence takes the place of the finished one.
            val s = if (state.tasks.any { it.id == taskId && it.repeatRule != null }) state.placed(taskId) else state
            val task = s.tasks.firstOrNull { it.id == taskId && !it.isDone }
                ?: return@mutate state to (null to emptyList<Task>())
            val finished = task.copy(completedAt = now)
            var tasks = s.tasks.map { if (it.id == taskId) finished else it }
            var steps = s.steps
            var next: Task? = null

            val nextDay = Recurrence.nextDay(task, today)
            if (nextDay != null) {
                val alreadyThere = tasks.any {
                    !it.isDone && it.title == task.title && it.listId == task.listId &&
                        it.repeatRule == task.repeatRule && it.day == nextDay
                }
                if (!alreadyThere) {
                    val created = task.copy(id = nextId(), day = nextDay, createdAt = now, completedAt = null)
                    next = created
                    tasks = tasks + created
                    val originals = s.steps.filter { it.taskId == taskId }
                    val copyOf = originals.associate { it.id to nextId() }
                    steps = steps + originals.map {
                        it.copy(id = copyOf.getValue(it.id), taskId = created.id, done = false, parentId = it.parentId?.let(copyOf::getValue))
                    }
                }
            }
            s.copy(tasks = tasks, steps = steps) to (Completion(taskId, next?.id) to listOfNotNull(finished, next))
        }
        touched.forEach(scheduler::sync)
        return completion
    }

    override suspend fun undoComplete(completion: Completion) {
        val reopened = store.mutate { s ->
            if (s.tasks.none { it.id == completion.taskId }) return@mutate s to null
            val nextId = completion.nextTaskId
            val tasks = s.tasks
                .filter { it.id != nextId }
                .map { if (it.id == completion.taskId) it.copy(completedAt = null) else it }
            val steps = s.steps.filter { it.taskId != nextId }
            s.copy(tasks = tasks, steps = steps) to tasks.first { it.id == completion.taskId }
        } ?: return
        completion.nextTaskId?.let(scheduler::cancel)
        scheduler.sync(reopened)
    }

    override suspend fun reopen(taskId: Long) {
        val reopened = store.mutate { s ->
            val tasks = s.tasks.map { if (it.id == taskId) it.copy(completedAt = null) else it }
            s.copy(tasks = tasks) to tasks.firstOrNull { it.id == taskId }
        }
        reopened?.let(scheduler::sync)
    }

    override suspend fun delete(taskId: Long): TaskDetail? {
        val deleted = store.mutate { s ->
            val task = s.tasks.firstOrNull { it.id == taskId } ?: return@mutate s to null
            lastDeleted = task
            val (own, others) = s.steps.partition { it.taskId == taskId }
            s.copy(tasks = s.tasks - task, steps = others) to TaskDetail(task, own.sortedBy { it.position })
        }
        scheduler.cancel(taskId)
        return deleted
    }

    override suspend fun restore(deleted: TaskDetail) {
        val restored = store.mutate { s ->
            if (s.tasks.any { it.id == deleted.task.id }) return@mutate s to null
            val place = (lastDeleted?.takeIf { it.id == deleted.task.id } ?: deleted.task).position
            lastDeleted = null
            val task = deleted.task.copy(listId = s.existingListOrHome(deleted.task.listId), position = place)
            s.copy(tasks = s.tasks + task, steps = s.steps + deleted.steps) to task
        }
        restored?.let(scheduler::sync)
    }

    override suspend fun clearDone(listId: Long) {
        val removed = store.mutate { s ->
            val removed = s.tasks.filter { it.listId == listId && it.isDone }.map { it.id }.toSet()
            s.copy(
                tasks = s.tasks.filter { it.id !in removed },
                steps = s.steps.filter { it.taskId !in removed },
            ) to removed
        }
        removed.forEach(scheduler::cancel)
    }

    override suspend fun addStep(taskId: Long, title: String, place: StepPlace): Long {
        val clean = title.trim()
        require(clean.isNotEmpty()) { "A step needs a title" }
        return store.mutate { s ->
            require(s.tasks.any { it.id == taskId }) { "There is no task $taskId" }
            val others = s.steps.filter { it.taskId == taskId }
            val (parentId, beforeId) = place.within(others)
            val before = others.firstOrNull { it.id == beforeId }
            val position = before?.position ?: ((others.maxOfOrNull { it.position } ?: -1) + 1)
            val step = Step(id = nextId(), taskId = taskId, title = clean, position = position, parentId = parentId)
            val moved = if (before == null) {
                s.steps
            } else {
                s.steps.map { if (it.taskId == taskId && it.position >= position) it.copy(position = it.position + 1) else it }
            }
            s.copy(steps = moved + step) to step.id
        }
    }

    override suspend fun renameStep(stepId: Long, title: String) {
        val clean = title.trim()
        require(clean.isNotEmpty()) { "A step needs a title" }
        store.mutate { s -> s.copy(steps = s.steps.map { if (it.id == stepId) it.copy(title = clean) else it }) to Unit }
    }

    override suspend fun setStepDone(stepId: Long, done: Boolean) {
        store.mutate { s ->
            s.copy(steps = s.steps.map { if (it.id == stepId || (done && it.parentId == stepId)) it.copy(done = done) else it }) to Unit
        }
    }

    override suspend fun reorderStep(stepId: Long, toId: Long) {
        store.mutate { s ->
            val taskId = s.steps.firstOrNull { it.id == stepId }?.taskId
            val positions = s.steps.filter { it.taskId == taskId }.sortedBy { it.position }.reordered(stepId, toId)
            s.copy(steps = s.steps.map { step -> positions[step.id]?.let { step.copy(position = it) } ?: step }) to Unit
        }
    }

    override suspend fun deleteStep(stepId: Long) {
        store.mutate { s -> s.copy(steps = s.steps.filter { it.id != stepId && it.parentId != stepId }) to Unit }
    }
}
