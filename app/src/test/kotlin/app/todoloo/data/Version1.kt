package app.todoloo.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** A task as version 1 of the app stored it. */
data class TaskV1(
    val id: Long,
    val title: String,
    val listId: Long,
    val day: LocalDate? = null,
    val time: LocalTime? = null,
    val repeatRule: String? = null,
    val createdAt: Instant,
    val completedAt: Instant? = null,
    val notes: String = "",
)

/** A step as version 1 of the app stored it. */
data class StepV1(val id: Long, val taskId: Long, val title: String, val done: Boolean, val position: Int)

/** What version 1 of the app held, as its database file and as its backup file. */
data class ContentsV1(
    /** Id to name, in position order; the Inbox, list 1, comes first. */
    val lists: List<Pair<Long, String>>,
    val tasks: List<TaskV1>,
    val steps: List<StepV1>,
    val presetTimes: List<LocalTime>,
) {
    /** Writes the database file the app opens, with the tables exactly as the version 1 schema has them. */
    fun writeDatabase(context: Context) {
        val schema = Json.parseToJsonElement(File("schemas/${TodolooDatabase::class.java.name}/1.json").readText())
            .jsonObject.getValue("database").jsonObject
        val file = context.getDatabasePath(TodolooDatabase.FILE_NAME)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val table = entity.getValue("tableName").jsonPrimitive.content
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                for (sql in (listOf(entity) + indices).map { it.getValue("createSql").jsonPrimitive.content }) {
                    db.execSQL(sql.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.version = 1

            lists.forEachIndexed { position, (id, name) ->
                db.execSQL("INSERT INTO lists VALUES (?, ?, ?, ?)", arrayOf<Any>(id, name, position, if (id == 1L) 1 else 0))
            }
            for (t in tasks) {
                db.execSQL(
                    "INSERT INTO tasks (id, title, notes, listId, day, reminderSecond, repeatRule, createdAt, completedAt) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>(
                        t.id, t.title, t.notes, t.listId, t.day?.toEpochDay(), t.time?.toSecondOfDay(), t.repeatRule,
                        t.createdAt.toEpochMilli(), t.completedAt?.toEpochMilli(),
                    ),
                )
            }
            for (s in steps) {
                db.execSQL(
                    "INSERT INTO steps (id, taskId, title, done, position) VALUES (?, ?, ?, ?, ?)",
                    arrayOf<Any>(s.id, s.taskId, s.title, if (s.done) 1 else 0, s.position),
                )
            }
            presetTimes.forEachIndexed { i, time ->
                db.execSQL("INSERT INTO settings VALUES (?, ?)", arrayOf<Any>("preset_time_$i", time.toString()))
            }
        }
    }

    /** The text of the backup file version 1 of the app writes for these contents. */
    fun backupText(): String = buildJsonObject {
        put("format", "todoloo-backup")
        put("schemaVersion", 1)
        put("presetTimes", buildJsonArray { presetTimes.forEach { add(JsonPrimitive(it.toString())) } })
        put(
            "lists",
            buildJsonArray {
                lists.forEachIndexed { position, (id, name) ->
                    add(objectOf("id" to id, "name" to name, "position" to position, "isInbox" to (id == 1L)))
                }
            },
        )
        put(
            "tasks",
            buildJsonArray {
                for (t in tasks) {
                    add(
                        objectOf(
                            "id" to t.id, "title" to t.title, "notes" to t.notes, "listId" to t.listId, "day" to t.day,
                            "reminderTime" to t.time, "repeatRule" to t.repeatRule, "createdAt" to t.createdAt,
                            "completedAt" to t.completedAt,
                        ),
                    )
                }
            },
        )
        put(
            "steps",
            buildJsonArray {
                for (s in steps) {
                    add(
                        objectOf(
                            "id" to s.id, "taskId" to s.taskId, "title" to s.title, "done" to s.done,
                            "position" to s.position,
                        ),
                    )
                }
            },
        )
    }.toString()

    private fun objectOf(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(
        fields.associate { (name, value) ->
            name to when (value) {
                null -> JsonNull
                is Number -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                else -> JsonPrimitive(value.toString())
            }
        },
    )

    companion object {
        private val day: LocalDate = LocalDate.of(2026, 12, 19)
        private val start: Instant = Instant.parse("2026-12-10T08:00:00.123Z")

        /**
         * Tasks in every state, with their list ids spread over the Inbox (1), 2, 3 and 5.
         * [lists] names those lists, so that a test decides whether there is a Home.
         */
        fun sample(vararg lists: Pair<Long, String>): ContentsV1 {
            fun at(minute: Long) = start.plusSeconds(60 * minute)
            return ContentsV1(
                lists = lists.toList(),
                tasks = listOf(
                    TaskV1(10, "Inbox, no day", 1, createdAt = at(9)),
                    TaskV1(11, "Inbox, reminder", 1, day.plusDays(1), LocalTime.of(14, 55), createdAt = at(8), notes = "Line one\n“Two”"),
                    TaskV1(12, "Inbox, finished", 1, day, createdAt = at(7), completedAt = at(500)),
                    TaskV1(20, "Second list, weekly", 2, day, LocalTime.of(8, 5, 30), "WEEKLY:6", at(6)),
                    TaskV1(21, "Second list, finished with a reminder", 2, day, LocalTime.of(7, 0), "DAILY", at(5), at(600)),
                    TaskV1(30, "Third list, carried over", 3, day.minusDays(3), LocalTime.of(7, 0), "EVERY:3", at(4)),
                    TaskV1(31, "Third list, no day", 3, createdAt = at(3)),
                    TaskV1(50, "Last list, monthly", 5, day.plusDays(30), repeatRule = "MONTHLY:31", createdAt = at(2)),
                ),
                steps = listOf(
                    StepV1(100, 11, "First", done = true, position = 0),
                    StepV1(101, 11, "Second", done = false, position = 1),
                    StepV1(102, 12, "On a finished task", done = true, position = 0),
                    StepV1(110, 30, "In the third list", done = false, position = 0),
                ),
                presetTimes = listOf(LocalTime.of(6, 30), LocalTime.of(14, 55), LocalTime.of(21, 0)),
            )
        }
    }
}

/** Everything the app stores, read straight from the tables. */
data class Snapshot(
    val lists: List<TaskList>,
    val tasks: List<Task>,
    val steps: List<Step>,
    val presets: List<LocalTime>,
    val deleteFinishedAfter: DeleteFinishedAfter,
    val finishSound: Boolean,
)

suspend fun DataModule.snapshot() = Snapshot(
    lists = database.lists().all().map { it.toDomain() },
    tasks = database.tasks().all().map { it.toDomain() }.sortedBy { it.id },
    steps = database.steps().all().map { it.toDomain() }.sortedBy { it.id },
    presets = settings.observePresetTimes().first(),
    deleteFinishedAfter = settings.observeDeleteFinishedAfter().first(),
    finishSound = settings.observeFinishSound().first(),
)
