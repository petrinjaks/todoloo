package app.todoloo.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import app.todoloo.domain.TaskList
import kotlinx.coroutines.flow.Flow

/**
 * What every task-row query selects: the task, its list's name, and the id by which
 * [TaskRowEntity] gets its steps, which is null for a finished task. Read in one transaction
 * with the steps, so the two never disagree.
 */
private const val ROW_SELECT = """
    SELECT t.*, l.name AS listName, CASE WHEN t.completedAt IS NULL THEN t.id END AS openId
    FROM tasks t LEFT JOIN lists l ON l.id = t.listId
"""

@Dao
interface TaskDao {

    /** Unfinished tasks assigned to [today] or earlier. Ordering is applied by the caller. */
    @Transaction
    @Query("$ROW_SELECT WHERE t.completedAt IS NULL AND t.day IS NOT NULL AND t.day <= :today")
    fun observeOpenUpTo(today: Long): Flow<List<TaskRowEntity>>

    /** Unfinished tasks assigned to exactly [day]. Ordering is applied by the caller. */
    @Transaction
    @Query("$ROW_SELECT WHERE t.completedAt IS NULL AND t.day = :day")
    fun observeOpenOn(day: Long): Flow<List<TaskRowEntity>>

    /** Tasks finished in the half-open interval [[from], [until]), most recent first. */
    @Transaction
    @Query("$ROW_SELECT WHERE t.completedAt >= :from AND t.completedAt < :until ORDER BY t.completedAt DESC, t.id DESC")
    fun observeFinishedBetween(from: Long, until: Long): Flow<List<TaskRowEntity>>

    /** Finished tasks assigned to [day], most recently finished first. */
    @Transaction
    @Query("$ROW_SELECT WHERE t.completedAt IS NOT NULL AND t.day = :day ORDER BY t.completedAt DESC, t.id DESC")
    fun observeFinishedOn(day: Long): Flow<List<TaskRowEntity>>

    @Transaction
    @Query("$ROW_SELECT WHERE t.listId = :listId")
    fun observeList(listId: Long): Flow<List<TaskRowEntity>>

    @Transaction
    @Query(ROW_SELECT)
    fun observeAll(): Flow<List<TaskRowEntity>>

    @Query("SELECT COUNT(*) FROM tasks WHERE completedAt IS NULL")
    fun observeOpenCount(): Flow<Int>

    @Query("SELECT DISTINCT day, listId FROM tasks WHERE completedAt IS NULL AND day IS NOT NULL")
    fun observeOpenDays(): Flow<List<OpenDayEntity>>

    /** The task and its steps, read together so the two never disagree. */
    @Transaction
    @Query("SELECT * FROM tasks WHERE id = :taskId")
    fun observeWithSteps(taskId: Long): Flow<TaskWithStepsEntity?>

    @Query("SELECT * FROM tasks WHERE id = :taskId")
    suspend fun get(taskId: Long): TaskEntity?

    @Query("SELECT * FROM tasks")
    suspend fun all(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE completedAt IS NULL AND day IS NOT NULL AND reminderSecond IS NOT NULL")
    suspend fun openWithReminder(): List<TaskEntity>

    @Query("SELECT id FROM tasks WHERE listId = :listId AND completedAt IS NOT NULL")
    suspend fun finishedIdsInList(listId: Long): List<Long>

    /** Whether an unfinished task with exactly these values exists. Used to avoid duplicate occurrences. */
    @Query(
        """SELECT EXISTS(SELECT 1 FROM tasks WHERE completedAt IS NULL AND title = :title
            AND listId IS :listId AND repeatRule = :repeatRule AND day = :day)""",
    )
    suspend fun openOccurrenceExists(title: String, listId: Long?, repeatRule: String, day: Long): Boolean

    @Insert
    suspend fun insert(task: TaskEntity): Long

    @Insert
    suspend fun insertAll(tasks: List<TaskEntity>)

    @Update
    suspend fun update(task: TaskEntity)

    @Query("UPDATE tasks SET completedAt = :completedAt WHERE id = :taskId")
    suspend fun setCompletedAt(taskId: Long, completedAt: Long?)

    /** The highest position, or null when no task has one. */
    @Query("SELECT MAX(position) FROM tasks")
    suspend fun lastPosition(): Int?

    @Query("SELECT MAX(position) FROM tasks WHERE position < :position")
    suspend fun positionBefore(position: Int): Int?

    @Query("SELECT MIN(position) FROM tasks WHERE position > :position")
    suspend fun positionAfter(position: Int): Int?

    @Query("SELECT COUNT(*) FROM tasks WHERE completedAt IS NULL AND position = :position")
    suspend fun openCountAt(position: Int): Int

    @Update(entity = TaskEntity::class)
    suspend fun setPositions(positions: List<TaskPosition>)

    @Query("UPDATE tasks SET listId = :toListId WHERE listId = :fromListId")
    suspend fun moveAll(fromListId: Long, toListId: Long)

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun delete(taskId: Long)

    @Query("DELETE FROM tasks WHERE id IN (:taskIds)")
    suspend fun deleteAll(taskIds: List<Long>)

    /** How many tasks with a day were finished at [cutOff] or earlier. */
    @Query("SELECT COUNT(*) FROM tasks WHERE completedAt IS NOT NULL AND completedAt <= :cutOff AND day IS NOT NULL")
    suspend fun countFinishedUpTo(cutOff: Long): Int

    /** The tasks that [countFinishedUpTo] counts. */
    @Query("SELECT id, completedAt FROM tasks WHERE completedAt IS NOT NULL AND completedAt <= :cutOff AND day IS NOT NULL")
    suspend fun finishedUpTo(cutOff: Long): List<FinishedTaskEntity>

    /** Deletes the tasks that [countFinishedUpTo] counts, and returns how many there were. */
    @Query("DELETE FROM tasks WHERE completedAt IS NOT NULL AND completedAt <= :cutOff AND day IS NOT NULL")
    suspend fun deleteFinishedUpTo(cutOff: Long): Int

    @Query("DELETE FROM tasks")
    suspend fun deleteEverything()
}

@Dao
interface StepDao {

    @Query("SELECT * FROM steps WHERE taskId = :taskId ORDER BY position, id")
    suspend fun forTask(taskId: Long): List<StepEntity>

    @Query("SELECT taskId FROM steps WHERE id = :stepId")
    suspend fun taskOf(stepId: Long): Long?

    @Query("SELECT * FROM steps")
    suspend fun all(): List<StepEntity>

    @Insert
    suspend fun insert(step: StepEntity): Long

    @Insert
    suspend fun insertAll(steps: List<StepEntity>): List<Long>

    /** Makes room for a step at [position]. */
    @Query("UPDATE steps SET position = position + 1 WHERE taskId = :taskId AND position >= :position")
    suspend fun moveDownFrom(taskId: Long, position: Int)

    @Query("UPDATE steps SET position = :position WHERE id = :stepId")
    suspend fun setPosition(stepId: Long, position: Int)

    @Query("UPDATE steps SET title = :title WHERE id = :stepId")
    suspend fun rename(stepId: Long, title: String)

    /** Ticks the step and the steps under it. */
    @Query("UPDATE steps SET done = 1 WHERE id = :stepId OR parentId = :stepId")
    suspend fun tick(stepId: Long)

    @Query("UPDATE steps SET done = 0 WHERE id = :stepId")
    suspend fun untick(stepId: Long)

    @Query("DELETE FROM steps WHERE id = :stepId")
    suspend fun delete(stepId: Long)

    @Query("DELETE FROM steps")
    suspend fun deleteEverything()
}

@Dao
interface ListDao {

    /** Home first, then by position. */
    @Query(
        """SELECT l.*, (SELECT COUNT(*) FROM tasks t WHERE t.listId = l.id AND t.completedAt IS NULL) AS openCount
            FROM lists l ORDER BY l.id = ${TaskList.HOME_ID} DESC, l.position, l.id""",
    )
    fun observeWithCounts(): Flow<List<ListCountEntity>>

    /** Home first, then by position. */
    @Query("SELECT * FROM lists ORDER BY id = ${TaskList.HOME_ID} DESC, position, id")
    fun observeAll(): Flow<List<ListEntity>>

    /** Home first, then by position. */
    @Query("SELECT * FROM lists ORDER BY id = ${TaskList.HOME_ID} DESC, position, id")
    suspend fun all(): List<ListEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM lists WHERE id = :listId)")
    suspend fun exists(listId: Long): Boolean

    @Query("SELECT colour FROM lists")
    suspend fun colours(): List<Int>

    @Query("SELECT MAX(position) FROM lists")
    suspend fun maxPosition(): Int?

    @Insert
    suspend fun insert(list: ListEntity): Long

    @Insert
    suspend fun insertAll(lists: List<ListEntity>)

    @Query("UPDATE lists SET name = :name WHERE id = :listId")
    suspend fun rename(listId: Long, name: String)

    @Query("UPDATE lists SET colour = :colour WHERE id = :listId")
    suspend fun setColour(listId: Long, colour: Int)

    @Query("DELETE FROM lists WHERE id = :listId")
    suspend fun delete(listId: Long)

    @Query("DELETE FROM lists")
    suspend fun deleteEverything()
}

@Dao
interface SettingDao {

    @Query("SELECT * FROM settings")
    fun observeAll(): Flow<List<SettingEntity>>

    @Query("SELECT * FROM settings")
    suspend fun all(): List<SettingEntity>

    @Upsert
    suspend fun put(setting: SettingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAll(settings: List<SettingEntity>)

    @Query("DELETE FROM settings")
    suspend fun deleteEverything()
}
