package app.todoloo.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import app.todoloo.domain.FinishedTask
import app.todoloo.domain.OpenDay
import app.todoloo.domain.RepeatLimit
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

/** One row of the `lists` table. Home is the row with [TaskList.HOME_ID]. */
@Entity(tableName = "lists")
data class ListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    /** [TaskList.colour] */
    val colour: Int,
) {
    fun toDomain(): TaskList = TaskList(id = id, name = name, position = position, colour = colour)

    companion object {
        fun from(list: TaskList): ListEntity =
            ListEntity(id = list.id, name = list.name, position = list.position, colour = list.colour)
    }
}

/**
 * One row of the `tasks` table. A task belongs to a list or to none; a list cannot be
 * deleted while tasks point at it, which is why [app.todoloo.domain.ListRepository.delete]
 * moves them to Home first.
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
    /** Null when the task is in no list. */
    val listId: Long?,
    /** Epoch day, or null when the task has no day. */
    val day: Long?,
    /** Second of the day, or null for no reminder. */
    val reminderSecond: Int?,
    /** [RepeatRule.encode] text, or null for "never". */
    val repeatRule: String?,
    /** [RepeatLimit.firstDay] as an epoch day; null, with [repeatDays], when there is no limit. */
    val repeatFirstDay: Long?,
    /** [RepeatLimit.days] */
    val repeatDays: Int?,
    /** [Task.position] */
    val position: Int?,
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
        repeatLimit = if (repeatFirstDay != null && repeatDays != null) {
            RepeatLimit(LocalDate.ofEpochDay(repeatFirstDay), repeatDays)
        } else {
            null
        },
        position = position,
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
            repeatFirstDay = task.repeatLimit?.firstDay?.toEpochDay(),
            repeatDays = task.repeatLimit?.days,
            position = task.position,
            createdAt = task.createdAt.toEpochMilli(),
            completedAt = task.completedAt?.toEpochMilli(),
        )
    }
}

/** When a finished task was finished. */
data class FinishedTaskEntity(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "completedAt") val completedAt: Long,
) {
    fun toDomain(): FinishedTask = FinishedTask(id, Instant.ofEpochMilli(completedAt))
}

/** Changes only the position of a task. */
data class TaskPosition(val id: Long, val position: Int)

/** One row of the `steps` table. Deleting a task deletes its steps, and deleting a step deletes the steps under it. */
@Entity(
    tableName = "steps",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = StepEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("taskId"), Index("parentId")],
)
data class StepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val title: String,
    val done: Boolean,
    val position: Int,
    /** [Step.parentId] */
    val parentId: Long?,
) {
    fun toDomain(): Step =
        Step(id = id, taskId = taskId, title = title, done = done, position = position, parentId = parentId)

    companion object {
        fun from(step: Step): StepEntity = StepEntity(
            id = step.id,
            taskId = step.taskId,
            title = step.title,
            done = step.done,
            position = step.position,
            parentId = step.parentId,
        )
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

    /** [app.todoloo.domain.DeleteFinishedAfter.code] text. */
    const val DELETE_FINISHED_AFTER = "delete_finished_after"

    /**
     * "true" once the owner has chosen [DELETE_FINISHED_AFTER] on this phone. Not part of a backup,
     * and an import removes it with all other settings; see [app.todoloo.domain.CleanUp].
     */
    const val DELETE_FINISHED_AFTER_CHOSEN = "delete_finished_after_chosen"

    /** "true" or "false". */
    const val FINISH_SOUND = "finish_sound"
}

/** A task joined with what its row shows: the list's name, and the steps while it is unfinished. */
data class TaskRowEntity(
    @Embedded val task: TaskEntity,
    @ColumnInfo(name = "listName") val listName: String?,
    /** The task's id, or null when it is finished: the steps of finished tasks are not read. */
    @ColumnInfo(name = "openId") val openId: Long?,
    @Relation(parentColumn = "openId", entityColumn = "taskId") val steps: List<StepEntity>,
) {
    fun toDomain(): TaskRow = TaskRow(task = task.toDomain(), listName = listName, steps = steps.toDomain())
}

/** A task with all of its steps. */
data class TaskWithStepsEntity(
    @Embedded val task: TaskEntity,
    @Relation(parentColumn = "id", entityColumn = "taskId") val steps: List<StepEntity>,
) {
    fun toDomain(): TaskDetail = TaskDetail(task = task.toDomain(), steps = steps.toDomain())
}

/** Steps in position order. */
private fun List<StepEntity>.toDomain(): List<Step> =
    if (isEmpty()) emptyList() else sortedWith(compareBy<StepEntity> { it.position }.thenBy { it.id }).map { it.toDomain() }

/** A day (as its epoch day) and a list that has unfinished tasks on it. */
data class OpenDayEntity(
    @ColumnInfo(name = "day") val day: Long,
    @ColumnInfo(name = "listId") val listId: Long?,
) {
    fun toDomain(): OpenDay = OpenDay(LocalDate.ofEpochDay(day), listId)
}

/** A list with its number of unfinished tasks. */
data class ListCountEntity(
    @Embedded val list: ListEntity,
    @ColumnInfo(name = "openCount") val openCount: Int,
)
