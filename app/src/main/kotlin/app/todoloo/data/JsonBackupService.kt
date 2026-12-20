package app.todoloo.data

import androidx.room.withTransaction
import app.todoloo.domain.BackupException
import app.todoloo.domain.BackupService
import app.todoloo.domain.BackupSummary
import app.todoloo.domain.ReminderScheduler
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException

/**
 * [BackupService] writing one pretty-printed JSON file with kotlinx.serialization.
 *
 * ## File format, schema version 1
 * ```json
 * {
 *   "format": "todoloo-backup",
 *   "schemaVersion": 1,
 *   "presetTimes": ["07:00", "14:55", "19:00"],
 *   "lists": [
 *     { "id": 1, "name": "Inbox", "position": 0, "isInbox": true }
 *   ],
 *   "tasks": [
 *     {
 *       "id": 10, "title": "Water the plants", "notes": "", "listId": 1,
 *       "day": "2026-12-19", "reminderTime": "14:55", "repeatRule": "WEEKLY:6",
 *       "createdAt": "2026-12-17T09:00:00Z", "completedAt": null
 *     }
 *   ],
 *   "steps": [
 *     { "id": 100, "taskId": 10, "title": "Fill the can", "done": false, "position": 0 }
 *   ]
 * }
 * ```
 * - `format` is always [FORMAT_MARKER]; it is how a Todoloo backup is recognised.
 * - `schemaVersion` is an integer. This app writes [SCHEMA_VERSION] and reads every version
 *   up to it; a later version must keep reading older files.
 * - Days are ISO dates, times are `HH:mm` (`HH:mm:ss` if they carry seconds), instants are
 *   ISO-8601 in UTC, and `repeatRule` is [RepeatRule.encode] text. `day`, `reminderTime`,
 *   `repeatRule` and `completedAt` are null when absent.
 * - Ids are kept as they are, so the steps and tasks keep pointing at the right parents.
 * - Fields this version does not know are ignored, so a newer minor format can add some.
 *
 * Import checks the whole file before it writes anything, then replaces all lists, tasks,
 * steps and settings in one transaction, then asks the scheduler to rebuild every alarm.
 */
class JsonBackupService(
    private val db: TodolooDatabase,
    private val scheduler: ReminderScheduler,
) : BackupService {

    override suspend fun exportTo(output: OutputStream): BackupSummary {
        val file = db.withTransaction {
            BackupFile(
                format = FORMAT_MARKER,
                schemaVersion = SCHEMA_VERSION,
                presetTimes = RoomSettingsRepository.presetTimesFrom(
                    db.settings().all().associate { it.key to it.value },
                ).map { it.toString() },
                lists = db.lists().all().map { BackupList.from(it.toDomain()) },
                tasks = db.tasks().all().sortedBy { it.id }.map { BackupTask.from(it.toDomain()) },
                steps = db.steps().all().sortedWith(compareBy({ it.taskId }, { it.position }, { it.id }))
                    .map { BackupStep.from(it.toDomain()) },
            )
        }
        withContext(Dispatchers.IO) {
            output.write(json.encodeToString(BackupFile.serializer(), file).toByteArray(Charsets.UTF_8))
            output.flush()
        }
        return BackupSummary(
            lists = file.lists.size,
            tasks = file.tasks.size,
            steps = file.steps.size,
            reminders = file.tasks.count { it.completedAt == null && it.day != null && it.reminderTime != null },
        )
    }

    override suspend fun inspect(input: InputStream): BackupSummary = read(input).summary()

    override suspend fun importFrom(input: InputStream): BackupSummary {
        val contents = read(input)

        val dropped = db.withTransaction {
            val before = db.tasks().openWithReminder().map { it.id }
            db.steps().deleteEverything()
            db.tasks().deleteEverything()
            db.lists().deleteEverything()
            db.settings().deleteEverything()
            db.lists().insertAll(contents.lists.map(ListEntity::from))
            db.tasks().insertAll(contents.tasks.map(TaskEntity::from))
            db.steps().insertAll(contents.steps.map(StepEntity::from))
            db.settings().putAll(
                contents.presetTimes.mapIndexed { index, time -> SettingEntity(SettingKeys.presetTime(index), time.toString()) },
            )
            before
        }
        // Alarms and notifications of the tasks that were replaced go first; then every
        // reminder in the imported data is set again.
        dropped.forEach(scheduler::cancel)
        scheduler.rescheduleAll()
        return contents.summary()
    }

    /** Everything an import writes, already checked. */
    private class Contents(
        val lists: List<TaskList>,
        val tasks: List<Task>,
        val steps: List<Step>,
        val presetTimes: List<LocalTime>,
    ) {
        fun summary() = BackupSummary(
            lists = lists.size,
            tasks = tasks.size,
            steps = steps.size,
            reminders = tasks.count { !it.isDone && it.day != null && it.reminderTime != null },
        )
    }

    /** Reads all of [input] and checks it completely. Changes nothing. */
    private suspend fun read(input: InputStream): Contents {
        val text = withContext(Dispatchers.IO) {
            try {
                input.readBytes().toString(Charsets.UTF_8)
            } catch (e: java.io.IOException) {
                throw BackupException("The file could not be read.", e)
            }
        }
        return parse(text)
    }

    /** Reads and checks [text] completely. Throws [BackupException] at the first problem. */
    private fun parse(text: String): Contents {
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            // A file cut short still starts like a backup; anything else is not one.
            throw BackupException(if (BACKUP_START.containsMatchIn(text)) DAMAGED_FILE else NOT_A_BACKUP, e)
        } as? JsonObject ?: throw BackupException(NOT_A_BACKUP)

        if ((root["format"] as? JsonPrimitive)?.takeIf { it.isString }?.content != FORMAT_MARKER) {
            throw BackupException(NOT_A_BACKUP)
        }
        val version = (root["schemaVersion"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: throw damaged("it has no readable schema version")
        if (version > SCHEMA_VERSION) {
            throw BackupException(
                "This backup was made by a newer version of Todoloo. Update the app, then import it again.",
            )
        }
        if (version < 1) throw damaged("it has no readable schema version")

        val file = try {
            json.decodeFromJsonElement(BackupFile.serializer(), root)
        } catch (e: SerializationException) {
            throw BackupException("This backup is damaged: some of its contents are missing or of the wrong kind.", e)
        } catch (e: IllegalArgumentException) {
            throw BackupException("This backup is damaged: some of its contents are missing or of the wrong kind.", e)
        }
        return check(file)
    }

    private fun check(file: BackupFile): Contents {
        val lists = file.lists.map { it.toDomain() }
        if (lists.map { it.id }.toSet().size != lists.size) throw damaged("two lists have the same id")
        val inbox = lists.singleOrNull { it.isInbox }
        if (inbox == null || inbox.id != TaskList.INBOX_ID) throw damaged("it has no Inbox")
        val listIds = lists.map { it.id }.toSet()

        val tasks = file.tasks.map { it.toDomain() }
        if (tasks.map { it.id }.toSet().size != tasks.size) throw damaged("two tasks have the same id")
        if (tasks.any { it.listId !in listIds }) throw damaged("a task belongs to a list that is not in the file")
        val taskIds = tasks.map { it.id }.toSet()

        val steps = file.steps.map { it.toDomain() }
        if (steps.map { it.id }.toSet().size != steps.size) throw damaged("two steps have the same id")
        if (steps.any { it.taskId !in taskIds }) throw damaged("a step belongs to a task that is not in the file")

        if (file.presetTimes.size != 3) throw damaged("it does not have three preset reminder times")
        val presets = file.presetTimes.map { parseTime(it) }

        return Contents(lists, tasks, steps, presets)
    }

    @Serializable
    private data class BackupFile(
        val format: String,
        val schemaVersion: Int,
        val presetTimes: List<String>,
        val lists: List<BackupList>,
        val tasks: List<BackupTask>,
        val steps: List<BackupStep>,
    )

    @Serializable
    private data class BackupList(
        val id: Long,
        val name: String,
        val position: Int,
        val isInbox: Boolean,
    ) {
        fun toDomain(): TaskList {
            if (id <= 0) throw damaged("a list has an invalid id")
            val clean = name.trim()
            if (clean.isEmpty()) throw damaged("a list has no name")
            return TaskList(id = id, name = clean, position = position, isInbox = isInbox)
        }

        companion object {
            fun from(list: TaskList) = BackupList(list.id, list.name, list.position, list.isInbox)
        }
    }

    @Serializable
    private data class BackupTask(
        val id: Long,
        val title: String,
        val notes: String = "",
        val listId: Long,
        val day: String? = null,
        val reminderTime: String? = null,
        val repeatRule: String? = null,
        val createdAt: String,
        val completedAt: String? = null,
    ) {
        fun toDomain(): Task {
            if (id <= 0) throw damaged("a task has an invalid id")
            if (title.isBlank()) throw damaged("a task has no title")
            val rule = repeatRule?.let { RepeatRule.decode(it) ?: throw damaged("a task has a repeat rule that cannot be read") }
            return Task(
                id = id,
                title = title,
                notes = notes,
                listId = listId,
                day = day?.let(::parseDay),
                reminderTime = reminderTime?.let(::parseTime),
                repeatRule = rule,
                createdAt = parseInstant(createdAt),
                completedAt = completedAt?.let(::parseInstant),
            ).normalised()
        }

        companion object {
            fun from(task: Task) = BackupTask(
                id = task.id,
                title = task.title,
                notes = task.notes,
                listId = task.listId,
                day = task.day?.toString(),
                reminderTime = task.reminderTime?.toString(),
                repeatRule = task.repeatRule?.encode(),
                createdAt = task.createdAt.toString(),
                completedAt = task.completedAt?.toString(),
            )
        }
    }

    @Serializable
    private data class BackupStep(
        val id: Long,
        val taskId: Long,
        val title: String,
        val done: Boolean = false,
        val position: Int,
    ) {
        fun toDomain(): Step {
            if (id <= 0) throw damaged("a step has an invalid id")
            val clean = title.trim()
            if (clean.isEmpty()) throw damaged("a step has no title")
            return Step(id = id, taskId = taskId, title = clean, done = done, position = position)
        }

        companion object {
            fun from(step: Step) = BackupStep(step.id, step.taskId, step.title, step.done, step.position)
        }
    }

    companion object {
        /** The value of the top-level `format` field of every Todoloo backup. */
        const val FORMAT_MARKER = "todoloo-backup"

        /** The newest file format this version of the app writes and reads. */
        const val SCHEMA_VERSION = 1

        private const val NOT_A_BACKUP = "This file is not a Todoloo backup."
        private const val DAMAGED_FILE = "This backup file is damaged and cannot be read."

        /** What marks text as a Todoloo backup even when it is cut short: its `format` field. */
        private val BACKUP_START = Regex(""""format"\s*:\s*"$FORMAT_MARKER"""")

        private val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private fun damaged(reason: String) = BackupException("This backup is damaged: $reason.")

        private fun parseDay(text: String): LocalDate = try {
            LocalDate.parse(text)
        } catch (e: DateTimeParseException) {
            throw BackupException("This backup is damaged: \"$text\" is not a date.", e)
        }

        private fun parseTime(text: String): LocalTime = try {
            LocalTime.parse(text)
        } catch (e: DateTimeParseException) {
            throw BackupException("This backup is damaged: \"$text\" is not a time of day.", e)
        }

        private fun parseInstant(text: String): Instant = try {
            Instant.parse(text)
        } catch (e: DateTimeParseException) {
            throw BackupException("This backup is damaged: \"$text\" is not a date and time.", e)
        }
    }
}
