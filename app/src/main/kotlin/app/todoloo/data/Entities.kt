package app.todoloo.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.domain.TaskDetail
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/*
 * Storage formats, chosen so that SQL can compare and sort the values directly:
 * - LocalDate as its epoch day (days since 1970-01-01),
 * - LocalTime as its second of the day,
 * - Instant as epoch milliseconds,
 * - RepeatRule as RepeatRule.encode() text.
 * The rows are plain columns and the mapping to the domain classes is written out below,
 * so the database holds no type converters.
 */

/** One row of the `lists` table. The Inbox is the row with [TaskList.INBOX_ID]. */
@Entity(tableName = "lists")
data class ListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    val isInbox: Boolean,
) {
    fun toDomain(): TaskList = TaskList(id = id, name = name, position = position, isInbox = isInbox)

    companion object {
        fun from(list: TaskList): ListEntity =
            ListEntity(id = list.id, name = list.name, position = list.position, isInbox = list.isInbox)
    }
}

/**
 * One row of the `tasks` table. A task belongs to a list; the list cannot be deleted while
 * tasks point at it, which is why [app.todoloo.domain.ListRepository.delete] moves them to
 * the Inbox first.
 */
@Entity(
    tableName = "tasks",
    foreignKeys = [
        ForeignKey(
            entity = ListEntity::class,
            parentColumns = ["id"],
            childColumns = ["listId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("listId"), Index("day"), Index("completedAt")],
)
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String,
    val listId: Long,
    /** Epoch day, or null when the task has no day. */
    val day: Long?,
    /** Second of the day, or null for no reminder. */
    val reminderSecond: Int?,
    /** [RepeatRule.encode] text, or null for "never". */
    val repeatRule: String?,
    /** Epoch milliseconds. */
    val createdAt: Long,
    /** Epoch milliseconds, or null while the task is unfinished. */
    val completedAt: Long?,
) {
    fun toDomain(): Task = Task(
        id = id,
        title = title,
        notes = notes,
        listId = listId,
        day = day?.let(LocalDate::ofEpochDay),
        reminderTime = reminderSecond?.let { LocalTime.ofSecondOfDay(it.toLong()) },
        repeatRule = RepeatRule.decode(repeatRule),
        createdAt = Instant.ofEpochMilli(createdAt),
        completedAt = completedAt?.let(Instant::ofEpochMilli),
    )

    companion object {
        fun from(task: Task): TaskEntity = TaskEntity(
            id = task.id,
            title = task.title,
            notes = task.notes,
            listId = task.listId,
            day = task.day?.toEpochDay(),
            reminderSecond = task.reminderTime?.toSecondOfDay(),
            repeatRule = task.repeatRule?.encode(),
            createdAt = task.createdAt.toEpochMilli(),
            completedAt = task.completedAt?.toEpochMilli(),
        )
    }
}

/** One row of the `steps` table. Deleting a task deletes its steps. */
@Entity(
    tableName = "steps",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("taskId")],
)
data class StepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val title: String,
    val done: Boolean,
    val position: Int,
) {
    fun toDomain(): Step = Step(id = id, taskId = taskId, title = title, done = done, position = position)

    companion object {
        fun from(step: Step): StepEntity =
            StepEntity(id = step.id, taskId = step.taskId, title = step.title, done = step.done, position = step.position)
    }
}

/** One row of the `settings` table: a named value stored as text. See [SettingKeys]. */
@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)

/** The keys used in the `settings` table. */
object SettingKeys {
    /** The preset reminder time at [index] (0, 1 or 2), stored as [LocalTime.toString] text. */
    fun presetTime(index: Int): String = "preset_time_$index"
}

/** A task joined with what its row shows: the list's name and the step counts. */
data class TaskRowEntity(
    @Embedded val task: TaskEntity,
    @ColumnInfo(name = "listName") val listName: String?,
    @ColumnInfo(name = "listIsInbox") val listIsInbox: Boolean?,
    @ColumnInfo(name = "stepsDone") val stepsDone: Int,
    @ColumnInfo(name = "stepsTotal") val stepsTotal: Int,
) {
    fun toDomain(): TaskRow = TaskRow(
        task = task.toDomain(),
        listName = listName ?: TaskList.INBOX_NAME,
        listIsInbox = listIsInbox ?: true,
        stepsDone = stepsDone,
        stepsTotal = stepsTotal,
    )
}

/** A task with all of its steps. */
data class TaskWithStepsEntity(
    @Embedded val task: TaskEntity,
    @Relation(parentColumn = "id", entityColumn = "taskId") val steps: List<StepEntity>,
) {
    /** Steps in position order, as [TaskDetail] promises. */
    fun toDomain(): TaskDetail = TaskDetail(
        task = task.toDomain(),
        steps = steps.sortedWith(compareBy<StepEntity> { it.position }.thenBy { it.id }).map { it.toDomain() },
    )
}

/** A list with its number of unfinished tasks. */
data class ListCountEntity(
    @Embedded val list: ListEntity,
    @ColumnInfo(name = "openCount") val openCount: Int,
)
